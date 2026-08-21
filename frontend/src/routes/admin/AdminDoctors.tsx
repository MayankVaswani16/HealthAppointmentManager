import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CalendarX2, Plus } from "lucide-react";
import { api, errorMessage } from "../../lib/api";
import { dateOnly, isoDate } from "../../lib/format";
import { Alert, Button, Card, Field, Input, Modal, Select, Spinner } from "../../components/ui";

interface DoctorSummary {
  id: string;
  fullName: string;
  specialisation: string;
  qualification: string | null;
  consultationFee: number;
  slotDurationMin: number;
  active: boolean;
}

interface LeavePreview {
  date: string;
  appointmentsToCancel: number;
  destructive: boolean;
}

interface LeaveResult {
  leaveId: string;
  date: string;
  cancelledAppointments: number;
  notifiedPatients: string[];
}

const DAYS = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];

export function AdminDoctors() {
  const queryClient = useQueryClient();
  const [creating, setCreating] = useState(false);
  const [leaveFor, setLeaveFor] = useState<DoctorSummary | null>(null);

  const doctors = useQuery({
    queryKey: ["admin-doctors"],
    queryFn: async () =>
      (await api.get<{ content: DoctorSummary[] }>("/doctors", { params: { size: 100 } })).data,
  });

  return (
    <div className="space-y-5">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-semibold text-ink-900">Doctors</h1>
          <p className="mt-1 text-sm text-ink-500">Profiles, schedules and leave.</p>
        </div>
        <Button icon={<Plus className="h-4 w-4" />} onClick={() => setCreating(true)}>
          Add doctor
        </Button>
      </div>

      {doctors.isLoading ? (
        <Spinner />
      ) : (
        <Card className="divide-y divide-ink-200">
          {(doctors.data?.content ?? []).map((doctor) => (
            <div key={doctor.id} className="flex flex-wrap items-center justify-between gap-3 px-5 py-4">
              <div>
                <p className="font-medium text-ink-900">{doctor.fullName}</p>
                <p className="text-sm text-brand-600">{doctor.specialisation}</p>
                <p className="mt-0.5 text-xs text-ink-500">
                  {doctor.slotDurationMin} minute slots
                  {doctor.qualification ? ` · ${doctor.qualification}` : ""}
                </p>
              </div>
              <Button
                variant="secondary"
                icon={<CalendarX2 className="h-4 w-4" />}
                onClick={() => setLeaveFor(doctor)}
              >
                Mark leave
              </Button>
            </div>
          ))}
        </Card>
      )}

      <CreateDoctorModal
        open={creating}
        onClose={() => setCreating(false)}
        onCreated={() => {
          setCreating(false);
          queryClient.invalidateQueries({ queryKey: ["admin-doctors"] });
        }}
      />

      {leaveFor && <LeaveModal doctor={leaveFor} onClose={() => setLeaveFor(null)} />}
    </div>
  );
}

// -------------------------------------------------------------- create

function CreateDoctorModal({
  open,
  onClose,
  onCreated,
}: {
  open: boolean;
  onClose: () => void;
  onCreated: () => void;
}) {
  const [form, setForm] = useState({
    fullName: "",
    email: "",
    password: "",
    specialisation: "",
    qualification: "",
    consultationFee: "500",
    slotDurationMin: "30",
    startTime: "09:00",
    endTime: "17:00",
  });
  const [days, setDays] = useState<string[]>(["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY"]);
  const [error, setError] = useState<string | null>(null);

  const create = useMutation({
    mutationFn: async () =>
      api.post("/admin/doctors", {
        email: form.email,
        password: form.password,
        fullName: form.fullName,
        specialisation: form.specialisation,
        qualification: form.qualification || undefined,
        consultationFee: Number(form.consultationFee) || 0,
        slotDurationMin: Number(form.slotDurationMin) || 30,
        // Creating the doctor and their weekly template together means a new
        // doctor is immediately bookable rather than invisible until someone
        // remembers to add hours.
        workingHours: days.map((dayOfWeek) => ({
          dayOfWeek,
          startTime: `${form.startTime}:00`,
          endTime: `${form.endTime}:00`,
        })),
      }),
    onSuccess: onCreated,
    onError: (err) => setError(errorMessage(err, "Could not create the doctor")),
  });

  return (
    <Modal
      open={open}
      title="Add a doctor"
      onClose={onClose}
      footer={
        <>
          <Button variant="secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button
            loading={create.isPending}
            disabled={!form.fullName || !form.email || form.password.length < 8 || !form.specialisation}
            onClick={() => create.mutate()}
          >
            Create
          </Button>
        </>
      }
    >
      <div className="space-y-3">
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Full name" required>
            <Input value={form.fullName} onChange={(e) => setForm({ ...form, fullName: e.target.value })} />
          </Field>
          <Field label="Specialisation" required>
            <Input
              value={form.specialisation}
              onChange={(e) => setForm({ ...form, specialisation: e.target.value })}
              placeholder="Cardiology"
            />
          </Field>
          <Field label="Email" required>
            <Input type="email" value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} />
          </Field>
          <Field label="Temporary password" required hint="At least 8 characters">
            <Input type="text" value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} />
          </Field>
          <Field label="Qualification">
            <Input value={form.qualification} onChange={(e) => setForm({ ...form, qualification: e.target.value })} />
          </Field>
          <Field label="Consultation fee">
            <Input
              type="number"
              value={form.consultationFee}
              onChange={(e) => setForm({ ...form, consultationFee: e.target.value })}
            />
          </Field>
        </div>

        <div className="rounded-lg border border-ink-200 bg-ink-50 p-3">
          <p className="mb-2 text-sm font-medium text-ink-700">Weekly hours</p>
          <div className="mb-3 flex flex-wrap gap-1.5">
            {DAYS.map((day) => (
              <button
                key={day}
                type="button"
                onClick={() => setDays(days.includes(day) ? days.filter((d) => d !== day) : [...days, day])}
                className={
                  "rounded-md px-2.5 py-1 text-xs font-medium " +
                  (days.includes(day)
                    ? "bg-brand-500 text-white"
                    : "border border-ink-300 bg-white text-ink-600")
                }
              >
                {day.slice(0, 3)}
              </button>
            ))}
          </div>
          <div className="grid grid-cols-3 gap-2">
            <Field label="From">
              <Input type="time" value={form.startTime} onChange={(e) => setForm({ ...form, startTime: e.target.value })} />
            </Field>
            <Field label="To">
              <Input type="time" value={form.endTime} onChange={(e) => setForm({ ...form, endTime: e.target.value })} />
            </Field>
            <Field label="Slot length">
              <Select
                value={form.slotDurationMin}
                onChange={(e) => setForm({ ...form, slotDurationMin: e.target.value })}
              >
                {["15", "20", "30", "45", "60"].map((m) => (
                  <option key={m} value={m}>
                    {m} min
                  </option>
                ))}
              </Select>
            </Field>
          </div>
        </div>

        {error && <Alert tone="error">{error}</Alert>}
      </div>
    </Modal>
  );
}

// -------------------------------------------------------------- leave

/**
 * Marking leave cancels real appointments, so the flow deliberately shows the
 * blast radius before committing. The preview endpoint is non-destructive; only
 * the confirm button cancels anything.
 */
function LeaveModal({ doctor, onClose }: { doctor: DoctorSummary; onClose: () => void }) {
  const queryClient = useQueryClient();
  const [date, setDate] = useState(isoDate(new Date()));
  const [reason, setReason] = useState("");
  const [result, setResult] = useState<LeaveResult | null>(null);

  const preview = useQuery({
    queryKey: ["leave-preview", doctor.id, date],
    queryFn: async () =>
      (await api.get<LeavePreview>(`/admin/doctors/${doctor.id}/leave/preview`, { params: { date } })).data,
    enabled: Boolean(date),
  });

  const markLeave = useMutation({
    mutationFn: async () =>
      (await api.post<LeaveResult>(`/admin/doctors/${doctor.id}/leave`, { date, reason: reason || undefined })).data,
    onSuccess: (data) => {
      setResult(data);
      queryClient.invalidateQueries({ queryKey: ["admin-doctors"] });
    },
  });

  const affected = preview.data?.appointmentsToCancel ?? 0;

  return (
    <Modal
      open
      title={`Mark leave for ${doctor.fullName}`}
      onClose={onClose}
      footer={
        result ? (
          <Button onClick={onClose}>Done</Button>
        ) : (
          <>
            <Button variant="secondary" onClick={onClose}>
              Cancel
            </Button>
            <Button
              variant={affected > 0 ? "danger" : "primary"}
              loading={markLeave.isPending}
              onClick={() => markLeave.mutate()}
            >
              {affected > 0 ? `Cancel ${affected} and mark leave` : "Mark leave"}
            </Button>
          </>
        )
      }
    >
      {result ? (
        <Alert tone="success" title="Leave recorded">
          <p>
            {result.cancelledAppointments === 0
              ? "No appointments were affected."
              : `${result.cancelledAppointments} appointment${result.cancelledAppointments === 1 ? " was" : "s were"} cancelled.`}
          </p>
          {result.notifiedPatients.length > 0 && (
            <p className="mt-1">
              Apology emails queued for: {result.notifiedPatients.join(", ")}
            </p>
          )}
        </Alert>
      ) : (
        <div className="space-y-3">
          <Field label="Date" required>
            <Input type="date" value={date} onChange={(e) => setDate(e.target.value)} />
          </Field>
          <Field label="Reason" hint="Included in the email to affected patients">
            <Input value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Conference" />
          </Field>

          {preview.isLoading ? (
            <p className="text-sm text-ink-500">Checking the schedule...</p>
          ) : affected > 0 ? (
            <Alert tone="warning" title={`This will cancel ${affected} appointment${affected === 1 ? "" : "s"}`}>
              Every affected patient is emailed an apology with a link to rebook. This cannot be undone —
              removing the leave day afterwards does not reinstate their bookings.
            </Alert>
          ) : (
            <Alert tone="info">
              No appointments are booked on {dateOnly(`${date}T00:00:00Z`)}, so nothing will be cancelled.
            </Alert>
          )}

          {markLeave.isError && <Alert tone="error">{errorMessage(markLeave.error)}</Alert>}
        </div>
      )}
    </Modal>
  );
}
