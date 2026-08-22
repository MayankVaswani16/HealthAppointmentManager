import { useQuery } from "@tanstack/react-query";
import { Link, useParams } from "react-router-dom";
import { Pill } from "lucide-react";
import { api, errorMessage } from "../../lib/api";
import { dateOnly, dateTime } from "../../lib/format";
import { Alert, Button, Card, CardHeader, Spinner } from "../../components/ui";

interface PrescriptionView {
  id: string;
  medicationName: string;
  dosage: string;
  frequencyPlainEnglish: string;
  durationDays: number;
  instructions: string | null;
}

interface PatientVisitSummary {
  appointmentId: string;
  doctorName: string;
  specialisation: string;
  appointmentAt: string;
  diagnosis: string | null;
  followUpDate: string | null;
  summaryAvailable: boolean;
  isFallback: boolean;
  summaryText: string | null;
  medicationSchedule: string | null;
  followUpSteps: string[];
  prescriptions: PrescriptionView[];
}

export function VisitSummary() {
  const { appointmentId } = useParams<{ appointmentId: string }>();

  const summary = useQuery({
    queryKey: ["visit-summary", appointmentId],
    queryFn: async () =>
      (await api.get<PatientVisitSummary>(`/appointments/${appointmentId}/summary`)).data,
  });

  if (summary.isLoading) return <Spinner label="Loading your visit summary" />;
  if (summary.isError) {
    return (
      <div className="space-y-4">
        <Alert tone="error">{errorMessage(summary.error, "Could not load this summary")}</Alert>
        <Link to="/appointments">
          <Button variant="secondary">Back to appointments</Button>
        </Link>
      </div>
    );
  }

  const data = summary.data!;

  return (
    <div className="mx-auto max-w-3xl space-y-4">
      <div className="flex items-start justify-between gap-4">
        <div>
          <h1 className="text-xl font-semibold text-ink-900">Your visit summary</h1>
          <p className="mt-1 text-sm text-ink-500">
            {data.doctorName} &middot; {data.specialisation} &middot; {dateTime(data.appointmentAt)}
          </p>
        </div>
        <Link to="/appointments">
          <Button variant="ghost">Back</Button>
        </Link>
      </div>

      {/*
        When the model was unavailable this shows the doctor's own clinical
        notes. Saying so plainly is important: the patient is about to read
        something written for a clinician, and should know that is why.
      */}
      {data.isFallback && (
        <Alert tone="warning" title="Automatic summary was not available">
          Below are your doctor&apos;s own notes exactly as written. They use clinical language.
          Contact the clinic if anything is unclear.
        </Alert>
      )}

      {data.diagnosis && (
        <Card className="p-5">
          <p className="text-xs font-medium uppercase tracking-wide text-ink-500">Diagnosis</p>
          <p className="mt-1 text-base font-medium text-ink-900">{data.diagnosis}</p>
        </Card>
      )}

      <Card className="ai-panel">
        <CardHeader title="What happened at your visit" />
        <div className="px-5 py-4">
          <p className="whitespace-pre-line text-sm leading-relaxed text-ink-700">
            {data.summaryText}
          </p>
        </div>
      </Card>

      {data.prescriptions.length > 0 && (
        <Card>
          <CardHeader title="Your medication" subtitle="Reminders will be emailed to you at each dose time" />
          <div className="divide-y divide-ink-200">
            {data.prescriptions.map((rx) => (
              <div key={rx.id} className="flex gap-3 px-5 py-4">
                <div className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-brand-50">
                  <Pill className="h-4 w-4 text-brand-600" />
                </div>
                <div>
                  <p className="font-medium text-ink-900">
                    {rx.medicationName} <span className="text-ink-500">{rx.dosage}</span>
                  </p>
                  <p className="mt-0.5 text-sm text-ink-600">
                    Take {rx.frequencyPlainEnglish}, for {rx.durationDays} day
                    {rx.durationDays === 1 ? "" : "s"}.
                  </p>
                  {rx.instructions && <p className="mt-1 text-sm text-ink-500">{rx.instructions}</p>}
                </div>
              </div>
            ))}
          </div>
        </Card>
      )}

      {data.followUpSteps.length > 0 && (
        <Card>
          <CardHeader title="What to do next" />
          <ul className="space-y-2 px-5 py-4">
            {data.followUpSteps.map((step, index) => (
              <li key={index} className="flex gap-3 text-sm text-ink-700">
                <span className="mt-0.5 flex h-5 w-5 shrink-0 items-center justify-center rounded-full bg-brand-100 text-xs font-semibold text-brand-700">
                  {index + 1}
                </span>
                {step}
              </li>
            ))}
          </ul>
        </Card>
      )}

      {data.followUpDate && (
        <Alert tone="info" title="Follow-up appointment">
          Your doctor asked to see you again on {dateOnly(`${data.followUpDate}T00:00:00Z`)}.{" "}
          <Link to="/doctors" className="underline">
            Book it now
          </Link>
        </Alert>
      )}

      <p className="pb-4 text-center text-xs text-ink-400">
        This summary is for your reference and does not replace medical advice.
      </p>
    </div>
  );
}
