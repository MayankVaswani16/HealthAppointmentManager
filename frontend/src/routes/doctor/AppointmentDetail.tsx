import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useParams } from "react-router-dom";
import { Plus, RefreshCw, Sparkles, Trash2 } from "lucide-react";
import { api, errorMessage } from "../../lib/api";
import { dateTime, humanise } from "../../lib/format";
import {
  Alert,
  Button,
  Card,
  CardHeader,
  Field,
  Input,
  Select,
  Spinner,
  Textarea,
  UrgencyBadge,
} from "../../components/ui";

interface PreVisitBriefing {
  appointmentId: string;
  startsAt: string;
  patientName: string;
  reasonForVisit: string | null;
  reportedSymptoms: string | null;
  durationDays: number | null;
  reportedSeverity: string | null;
  existingConditions: string | null;
  currentMedications: string | null;
  allergies: string | null;
  aiSummaryAvailable: boolean;
  aiSummaryIsFallback: boolean;
  aiUnavailableReason: string | null;
  urgencyLevel: "LOW" | "MEDIUM" | "HIGH" | null;
  chiefComplaint: string | null;
  suggestedQuestions: string[];
  modelUsed: string | null;
  promptVersion: string | null;
  summaryGeneratedAt: string | null;
}

interface ConsultationView {
  id: string;
  clinicalNotes: string;
  diagnosis: string | null;
  followUpDate: string | null;
  prescriptions: { id: string; medicationName: string; dosage: string; frequencyPlainEnglish: string; durationDays: number }[];
  remindersScheduled: number;
  summaryGenerated: boolean;
  summaryIsFallback: boolean;
}

interface PrescriptionDraft {
  medicationName: string;
  dosage: string;
  frequency: string;
  durationDays: string;
  instructions: string;
}

const FREQUENCIES = [
  "ONCE_DAILY",
  "TWICE_DAILY",
  "THRICE_DAILY",
  "FOUR_TIMES_DAILY",
  "EVERY_6_HOURS",
  "EVERY_8_HOURS",
  "AS_NEEDED",
];

const EMPTY_DRAFT: PrescriptionDraft = {
  medicationName: "",
  dosage: "",
  frequency: "TWICE_DAILY",
  durationDays: "5",
  instructions: "",
};

/**
 * The doctor's working screen for one appointment: the pre-visit briefing on
 * the left, and either the consultation form or the recorded notes on the right.
 */
export function DoctorAppointmentDetail() {
  const { appointmentId } = useParams<{ appointmentId: string }>();
  const queryClient = useQueryClient();

  const [notes, setNotes] = useState("");
  const [diagnosis, setDiagnosis] = useState("");
  const [followUpDate, setFollowUpDate] = useState("");
  const [drafts, setDrafts] = useState<PrescriptionDraft[]>([]);
  const [error, setError] = useState<string | null>(null);

  const briefing = useQuery({
    queryKey: ["pre-visit", appointmentId],
    queryFn: async () =>
      (await api.get<PreVisitBriefing>(`/doctor-portal/appointments/${appointmentId}/pre-visit`)).data,
  });

  // 404 here simply means "not written up yet", which is the normal state
  // before the visit - so it must not surface as an error.
  const consultation = useQuery({
    queryKey: ["consultation", appointmentId],
    queryFn: async () => {
      try {
        return (
          await api.get<ConsultationView>(`/doctor-portal/appointments/${appointmentId}/consultation`)
        ).data;
      } catch {
        return null;
      }
    },
  });

  const regenerate = useMutation({
    mutationFn: async () =>
      api.post(`/doctor-portal/appointments/${appointmentId}/pre-visit/regenerate`),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["pre-visit", appointmentId] }),
  });

  const record = useMutation({
    mutationFn: async () =>
      (
        await api.post<ConsultationView>(
          `/doctor-portal/appointments/${appointmentId}/consultation`,
          {
            clinicalNotes: notes,
            diagnosis: diagnosis || undefined,
            followUpDate: followUpDate || undefined,
            prescriptions: drafts
              .filter((d) => d.medicationName.trim() && d.dosage.trim())
              .map((d) => ({
                medicationName: d.medicationName,
                dosage: d.dosage,
                frequency: d.frequency,
                durationDays: Number(d.durationDays) || 1,
                instructions: d.instructions || undefined,
              })),
          },
        )
      ).data,
    onSuccess: () => {
      setError(null);
      queryClient.invalidateQueries({ queryKey: ["consultation", appointmentId] });
      queryClient.invalidateQueries({ queryKey: ["doctor-schedule"] });
    },
    onError: (err) => setError(errorMessage(err, "Could not save the consultation")),
  });

  if (briefing.isLoading) return <Spinner label="Loading briefing" />;
  if (briefing.isError) {
    return <Alert tone="error">{errorMessage(briefing.error, "Could not load this appointment")}</Alert>;
  }

  const brief = briefing.data!;
  const recorded = consultation.data;

  return (
    <div className="space-y-5">
      <div className="flex items-start justify-between gap-4">
        <div>
          <h1 className="text-xl font-semibold text-ink-900">{brief.patientName}</h1>
          <p className="mt-1 text-sm text-ink-500">{dateTime(brief.startsAt)}</p>
        </div>
        <Link to="/doctor/schedule">
          <Button variant="ghost">Back to schedule</Button>
        </Link>
      </div>

      <div className="grid gap-5 lg:grid-cols-2">
        {/* ------------------------------------------------ pre-visit */}
        <div className="space-y-4">
          <Card className="ai-panel">
            <CardHeader
              title="AI pre-visit summary"
              subtitle={
                brief.modelUsed
                  ? `${brief.modelUsed} - prompt ${brief.promptVersion}`
                  : "Generated before the visit from the patient's symptom form"
              }
              action={<UrgencyBadge level={brief.urgencyLevel} />}
            />
            <div className="space-y-3 p-5">
              {brief.aiSummaryIsFallback ? (
                <Alert tone="warning" title="Summary could not be generated">
                  <p>{brief.aiUnavailableReason}</p>
                  <p className="mt-1">
                    The patient&apos;s own words are shown below and are unaffected.
                  </p>
                  <Button
                    variant="secondary"
                    className="mt-2"
                    loading={regenerate.isPending}
                    icon={<RefreshCw className="h-3.5 w-3.5" />}
                    onClick={() => regenerate.mutate()}
                  >
                    Try again
                  </Button>
                </Alert>
              ) : (
                <>
                  <div>
                    <p className="text-xs font-medium uppercase tracking-wide text-ink-500">
                      Chief complaint
                    </p>
                    <p className="mt-1 text-sm leading-relaxed text-ink-800">{brief.chiefComplaint}</p>
                  </div>
                  {brief.suggestedQuestions.length > 0 && (
                    <div>
                      <p className="flex items-center gap-1.5 text-xs font-medium uppercase tracking-wide text-ink-500">
                        <Sparkles className="h-3 w-3" />
                        Suggested questions
                      </p>
                      <ul className="mt-1.5 space-y-1.5">
                        {brief.suggestedQuestions.map((question, index) => (
                          <li key={index} className="flex gap-2 text-sm text-ink-700">
                            <span className="text-ink-400">{index + 1}.</span>
                            {question}
                          </li>
                        ))}
                      </ul>
                    </div>
                  )}
                </>
              )}
            </div>
          </Card>

          <Card>
            <CardHeader title="Reported by the patient" subtitle="Their own words, never altered" />
            <div className="space-y-3 p-5">
              <p className="whitespace-pre-line text-sm leading-relaxed text-ink-800">
                {brief.reportedSymptoms ?? "No symptom form was submitted."}
              </p>
              <dl className="grid grid-cols-2 gap-3 border-t border-ink-200 pt-3 text-sm">
                <Detail label="Duration" value={brief.durationDays ? `${brief.durationDays} days` : null} />
                <Detail label="Severity" value={humanise(brief.reportedSeverity)} />
                <Detail label="Conditions" value={brief.existingConditions} />
                <Detail label="Medications" value={brief.currentMedications} />
                <Detail label="Allergies" value={brief.allergies} />
              </dl>
            </div>
          </Card>
        </div>

        {/* ------------------------------------------------ consultation */}
        <div>
          {recorded ? (
            <Card>
              <CardHeader
                title="Consultation recorded"
                subtitle={`${recorded.remindersScheduled} medication reminder${recorded.remindersScheduled === 1 ? "" : "s"} scheduled`}
              />
              <div className="space-y-3 p-5">
                {recorded.diagnosis && (
                  <div>
                    <p className="text-xs font-medium uppercase tracking-wide text-ink-500">Diagnosis</p>
                    <p className="mt-0.5 text-sm font-medium text-ink-900">{recorded.diagnosis}</p>
                  </div>
                )}
                <div>
                  <p className="text-xs font-medium uppercase tracking-wide text-ink-500">Notes</p>
                  <p className="mt-0.5 whitespace-pre-line text-sm text-ink-700">{recorded.clinicalNotes}</p>
                </div>
                {recorded.prescriptions.length > 0 && (
                  <div>
                    <p className="text-xs font-medium uppercase tracking-wide text-ink-500">Prescribed</p>
                    <ul className="mt-1 space-y-1 text-sm text-ink-700">
                      {recorded.prescriptions.map((rx) => (
                        <li key={rx.id}>
                          {rx.medicationName} {rx.dosage} - {rx.frequencyPlainEnglish}, {rx.durationDays} days
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
                <Alert tone={recorded.summaryIsFallback ? "warning" : "success"}>
                  {recorded.summaryIsFallback
                    ? "The patient summary could not be generated; they received your notes as written."
                    : "A patient-friendly summary has been generated and emailed."}
                </Alert>
              </div>
            </Card>
          ) : (
            <Card>
              <CardHeader title="Record the consultation" subtitle="Saving closes the appointment" />
              <div className="space-y-4 p-5">
                <Field label="Clinical notes" required hint="Written for you, not the patient">
                  <Textarea value={notes} onChange={(e) => setNotes(e.target.value)} rows={6} required />
                </Field>
                <div className="grid gap-4 sm:grid-cols-2">
                  <Field label="Diagnosis">
                    <Input value={diagnosis} onChange={(e) => setDiagnosis(e.target.value)} />
                  </Field>
                  <Field label="Follow-up date">
                    <Input type="date" value={followUpDate} onChange={(e) => setFollowUpDate(e.target.value)} />
                  </Field>
                </div>

                <div>
                  <div className="mb-2 flex items-center justify-between">
                    <span className="text-sm font-medium text-ink-700">Prescriptions</span>
                    <Button
                      variant="ghost"
                      icon={<Plus className="h-3.5 w-3.5" />}
                      onClick={() => setDrafts([...drafts, { ...EMPTY_DRAFT }])}
                    >
                      Add
                    </Button>
                  </div>
                  {drafts.length === 0 && (
                    <p className="text-sm text-ink-500">No medication prescribed.</p>
                  )}
                  <div className="space-y-3">
                    {drafts.map((draft, index) => (
                      <div key={index} className="rounded-lg border border-ink-200 bg-ink-50 p-3">
                        <div className="grid gap-2 sm:grid-cols-2">
                          <Input
                            placeholder="Medication"
                            value={draft.medicationName}
                            onChange={(e) => update(index, { medicationName: e.target.value })}
                          />
                          <Input
                            placeholder="Dosage, e.g. 500mg"
                            value={draft.dosage}
                            onChange={(e) => update(index, { dosage: e.target.value })}
                          />
                          <Select value={draft.frequency} onChange={(e) => update(index, { frequency: e.target.value })}>
                            {FREQUENCIES.map((f) => (
                              <option key={f} value={f}>
                                {humanise(f)}
                              </option>
                            ))}
                          </Select>
                          <Input
                            type="number"
                            min={1}
                            placeholder="Days"
                            value={draft.durationDays}
                            onChange={(e) => update(index, { durationDays: e.target.value })}
                          />
                        </div>
                        <div className="mt-2 flex gap-2">
                          <Input
                            placeholder="Instructions (optional)"
                            value={draft.instructions}
                            onChange={(e) => update(index, { instructions: e.target.value })}
                          />
                          <Button
                            variant="ghost"
                            onClick={() => setDrafts(drafts.filter((_, i) => i !== index))}
                            aria-label="Remove"
                          >
                            <Trash2 className="h-4 w-4" />
                          </Button>
                        </div>
                      </div>
                    ))}
                  </div>
                </div>

                {error && <Alert tone="error">{error}</Alert>}

                <div className="flex justify-end">
                  <Button
                    loading={record.isPending}
                    disabled={notes.trim().length === 0}
                    onClick={() => record.mutate()}
                  >
                    Save and close appointment
                  </Button>
                </div>
              </div>
            </Card>
          )}
        </div>
      </div>
    </div>
  );

  function update(index: number, patch: Partial<PrescriptionDraft>) {
    setDrafts(drafts.map((d, i) => (i === index ? { ...d, ...patch } : d)));
  }
}

function Detail({ label, value }: { label: string; value: string | null | undefined }) {
  return (
    <div>
      <dt className="text-xs text-ink-500">{label}</dt>
      <dd className="text-ink-800">{value && value.length > 0 ? value : "Not provided"}</dd>
    </div>
  );
}
