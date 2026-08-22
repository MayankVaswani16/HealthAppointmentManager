import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { CalendarOff, ChevronLeft, ChevronRight, Sparkles } from "lucide-react";
import { api, errorMessage } from "../../lib/api";
import { addDays, isoDate, timeOnly } from "../../lib/format";
import {
  Alert,
  Button,
  Card,
  EmptyState,
  Field,
  Input,
  Modal,
  Spinner,
  StatusBadge,
  UrgencyBadge,
} from "../../components/ui";

interface ScheduleEntry {
  appointmentId: string;
  startsAt: string;
  endsAt: string;
  status: string;
  patientName: string;
  reasonForVisit: string | null;
  urgencyLevel: "LOW" | "MEDIUM" | "HIGH" | null;
  summaryAvailable: boolean;
  summaryIsFallback: boolean;
}

interface LeaveEntry {
  id: string;
  date: string;
  reason: string | null;
}

interface LeaveResult {
  date: string;
  cancelledAppointments: number;
  notifiedPatients: string[];
}

/** Highest urgency first, so a HIGH patient is never buried below routine visits. */
const URGENCY_RANK: Record<string, number> = { HIGH: 0, MEDIUM: 1, LOW: 2 };

export function DoctorSchedule() {
  const queryClient = useQueryClient();
  const [date, setDate] = useState(() => new Date());
  const day = isoDate(date);

  const [leaveOpen, setLeaveOpen] = useState(false);
  const [leaveReason, setLeaveReason] = useState("");
  const [leaveResult, setLeaveResult] = useState<LeaveResult | null>(null);

  const schedule = useQuery({
    queryKey: ["doctor-schedule", day],
    queryFn: async () =>
      (await api.get<ScheduleEntry[]>("/doctor-portal/schedule", { params: { date: day } })).data,
  });

  // Leave for a wide window in one call, so paging through days does not refetch.
  const leave = useQuery({
    queryKey: ["doctor-leave"],
    queryFn: async () =>
      (
        await api.get<LeaveEntry[]>("/doctor-portal/leave", {
          params: { from: isoDate(addDays(new Date(), -30)), to: isoDate(addDays(new Date(), 180)) },
        })
      ).data,
  });

  // Only fetched while the dialog is open: it exists to put a number in the
  // confirmation, not to decorate the page.
  const impact = useQuery({
    queryKey: ["leave-impact", day],
    enabled: leaveOpen,
    queryFn: async () =>
      (await api.get<{ appointmentsToCancel: number }>("/doctor-portal/leave/impact", {
        params: { date: day },
      })).data,
  });

  const markLeave = useMutation({
    mutationFn: async () =>
      (
        await api.post<LeaveResult>("/doctor-portal/leave", {
          date: day,
          reason: leaveReason.trim() || null,
        })
      ).data,
    onSuccess: (data) => {
      setLeaveOpen(false);
      setLeaveReason("");
      setLeaveResult(data);
      queryClient.invalidateQueries({ queryKey: ["doctor-schedule"] });
      queryClient.invalidateQueries({ queryKey: ["doctor-leave"] });
    },
  });

  const entries = schedule.data ?? [];
  const highCount = entries.filter((e) => e.urgencyLevel === "HIGH").length;
  const onLeave = leave.data?.find((l) => l.date === day);
  const isPast = day < isoDate(new Date());

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold text-ink-900">My schedule</h1>
          <p className="mt-1 text-sm text-ink-500">
            {entries.length} appointment{entries.length === 1 ? "" : "s"}
            {highCount > 0 && (
              <span className="ml-1 font-medium text-red-300">
                &middot; {highCount} flagged high urgency
              </span>
            )}
          </p>
        </div>
        <div className="flex items-center gap-2">
          <Button variant="secondary" onClick={() => setDate(addDays(date, -1))}>
            <ChevronLeft className="h-4 w-4" />
          </Button>
          <input
            type="date"
            value={day}
            onChange={(e) => e.target.value && setDate(new Date(`${e.target.value}T00:00:00`))}
            className="rounded-lg border border-ink-200 bg-ink-100 px-3 py-2 text-sm text-ink-900 [color-scheme:dark]"
          />
          <Button variant="secondary" onClick={() => setDate(addDays(date, 1))}>
            <ChevronRight className="h-4 w-4" />
          </Button>
          <Button variant="ghost" onClick={() => setDate(new Date())}>
            Today
          </Button>
          {!onLeave && !isPast && (
            <Button
              variant="secondary"
              icon={<CalendarOff className="h-4 w-4" />}
              onClick={() => {
                setLeaveResult(null);
                setLeaveOpen(true);
              }}
            >
              Mark on leave
            </Button>
          )}
        </div>
      </div>

      {onLeave && (
        <Alert tone="warning" title="You are on leave this day">
          {onLeave.reason
            ? `Recorded reason: ${onLeave.reason}.`
            : "No reason was recorded."}{" "}
          Patients cannot book this date, and anyone who already had an appointment was
          cancelled and emailed.
        </Alert>
      )}

      {leaveResult && (
        <Alert
          tone={leaveResult.cancelledAppointments > 0 ? "warning" : "success"}
          title={`Leave recorded for ${leaveResult.date}`}
        >
          {leaveResult.cancelledAppointments === 0
            ? "Nothing was booked that day, so no patients needed telling."
            : `${leaveResult.cancelledAppointments} appointment${
                leaveResult.cancelledAppointments === 1 ? " was" : "s were"
              } cancelled. ${
                leaveResult.cancelledAppointments === 1 ? "That patient has" : "Those patients have"
              } been emailed: ${leaveResult.notifiedPatients.join(", ")}`}
        </Alert>
      )}

      {schedule.isError && <Alert tone="error">{errorMessage(schedule.error)}</Alert>}

      {schedule.isLoading ? (
        <Spinner label="Loading your day" />
      ) : entries.length === 0 ? (
        <Card>
          <EmptyState title="Nothing scheduled for this day">
            Try another date, or check that your working hours are configured.
          </EmptyState>
        </Card>
      ) : (
        <div className="space-y-2">
          {[...entries]
            .sort((a, b) => {
              const rankA = URGENCY_RANK[a.urgencyLevel ?? ""] ?? 3;
              const rankB = URGENCY_RANK[b.urgencyLevel ?? ""] ?? 3;
              return rankA !== rankB ? rankA - rankB : a.startsAt.localeCompare(b.startsAt);
            })
            .map((entry) => (
              <Card key={entry.appointmentId} className="flex flex-wrap items-center gap-4 p-4">
                <div className="w-20 shrink-0">
                  <p className="text-sm font-semibold text-ink-900">{timeOnly(entry.startsAt)}</p>
                  <p className="text-xs text-ink-500">to {timeOnly(entry.endsAt)}</p>
                </div>

                <div className="min-w-48 flex-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <h3 className="font-medium text-ink-900">{entry.patientName}</h3>
                    <StatusBadge status={entry.status} />
                    <UrgencyBadge level={entry.urgencyLevel} />
                    {/* A fallback summary is flagged so the doctor knows the
                        urgency was never actually assessed by anything. */}
                    {entry.summaryIsFallback && (
                      <span className="inline-flex items-center gap-1 rounded-full border border-amber-500/25 bg-amber-500/12 px-2 py-0.5 text-xs text-amber-200">
                        <Sparkles className="h-3 w-3" />
                        AI unavailable
                      </span>
                    )}
                  </div>
                  {entry.reasonForVisit && (
                    <p className="mt-1 text-sm text-ink-500">{entry.reasonForVisit}</p>
                  )}
                </div>

                <Link to={`/doctor/appointments/${entry.appointmentId}`}>
                  <Button variant="secondary">Open</Button>
                </Link>
              </Card>
            ))}
        </div>
      )}

      <Modal
        open={leaveOpen}
        title={`Mark yourself on leave for ${day}`}
        onClose={() => setLeaveOpen(false)}
        footer={
          <>
            <Button variant="ghost" onClick={() => setLeaveOpen(false)}>
              Cancel
            </Button>
            <Button
              variant="danger"
              loading={markLeave.isPending}
              onClick={() => markLeave.mutate()}
            >
              {impact.data?.appointmentsToCancel
                ? `Cancel ${impact.data.appointmentsToCancel} and notify`
                : "Confirm leave"}
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          {/* The count is fetched fresh rather than derived from the schedule on
              screen: someone may have booked in the seconds since it loaded, and
              this is the number the doctor is agreeing to. */}
          {impact.isLoading ? (
            <Spinner label="Checking what this affects" />
          ) : impact.data?.appointmentsToCancel ? (
            <Alert tone="warning" title="This cancels booked appointments">
              {impact.data.appointmentsToCancel} patient
              {impact.data.appointmentsToCancel === 1 ? "" : "s"} already booked this day.
              Confirming cancels {impact.data.appointmentsToCancel === 1 ? "that appointment" : "those appointments"} and
              emails {impact.data.appointmentsToCancel === 1 ? "them" : "each of them"} straight
              away. This cannot be undone by removing the leave afterwards.
            </Alert>
          ) : (
            <Alert tone="info">
              Nothing is booked this day, so no patients will be affected. The date will
              simply stop appearing as bookable.
            </Alert>
          )}

          <Field label="Reason" hint="Optional — included in the email to patients">
            <Input
              value={leaveReason}
              onChange={(e) => setLeaveReason(e.target.value)}
              placeholder="Attending a conference"
              maxLength={255}
            />
          </Field>

          {markLeave.isError && <Alert tone="error">{errorMessage(markLeave.error)}</Alert>}
        </div>
      </Modal>
    </div>
  );
}
