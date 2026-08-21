import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { ChevronLeft, ChevronRight, Sparkles } from "lucide-react";
import { api, errorMessage } from "../../lib/api";
import { addDays, isoDate, timeOnly } from "../../lib/format";
import { Alert, Button, Card, EmptyState, Spinner, StatusBadge, UrgencyBadge } from "../../components/ui";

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

/** Highest urgency first, so a HIGH patient is never buried below routine visits. */
const URGENCY_RANK: Record<string, number> = { HIGH: 0, MEDIUM: 1, LOW: 2 };

export function DoctorSchedule() {
  const [date, setDate] = useState(() => new Date());
  const day = isoDate(date);

  const schedule = useQuery({
    queryKey: ["doctor-schedule", day],
    queryFn: async () =>
      (await api.get<ScheduleEntry[]>("/doctor-portal/schedule", { params: { date: day } })).data,
  });

  const entries = schedule.data ?? [];
  const highCount = entries.filter((e) => e.urgencyLevel === "HIGH").length;

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold text-ink-900">My schedule</h1>
          <p className="mt-1 text-sm text-ink-500">
            {entries.length} appointment{entries.length === 1 ? "" : "s"}
            {highCount > 0 && (
              <span className="ml-1 font-medium text-red-700">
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
            className="rounded-lg border border-ink-300 bg-white px-3 py-2 text-sm"
          />
          <Button variant="secondary" onClick={() => setDate(addDays(date, 1))}>
            <ChevronRight className="h-4 w-4" />
          </Button>
          <Button variant="ghost" onClick={() => setDate(new Date())}>
            Today
          </Button>
        </div>
      </div>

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
                      <span className="inline-flex items-center gap-1 rounded-full border border-amber-200 bg-amber-50 px-2 py-0.5 text-xs text-amber-900">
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
    </div>
  );
}
