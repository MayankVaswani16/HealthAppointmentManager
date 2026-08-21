import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { FileText } from "lucide-react";
import { api, errorMessage } from "../../lib/api";
import { dateTime, humanise } from "../../lib/format";
import { Alert, Button, Card, EmptyState, Spinner, StatusBadge } from "../../components/ui";

interface AppointmentSummary {
  id: string;
  doctorName: string;
  specialisation: string;
  startsAt: string;
  endsAt: string;
  status: "HELD" | "CONFIRMED" | "COMPLETED" | "CANCELLED" | "NO_SHOW";
  cancellationReason: string | null;
  reasonForVisit: string | null;
}

interface Page<T> {
  content: T[];
  totalElements: number;
}

export function MyAppointments() {
  const queryClient = useQueryClient();
  const [params, setParams] = useSearchParams();
  const justBooked = params.get("booked") === "1";

  const appointments = useQuery({
    queryKey: ["my-appointments"],
    queryFn: async () => (await api.get<Page<AppointmentSummary>>("/appointments/mine", { params: { size: 50 } })).data,
  });

  const cancel = useMutation({
    mutationFn: async (id: string) => api.post(`/appointments/${id}/cancel`, { note: "Cancelled by patient" }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["my-appointments"] }),
  });

  if (appointments.isLoading) return <Spinner label="Loading your appointments" />;

  const items = appointments.data?.content ?? [];
  const upcoming = items.filter((a) => a.status === "CONFIRMED" || a.status === "HELD");
  const past = items.filter((a) => a.status !== "CONFIRMED" && a.status !== "HELD");

  return (
    <div className="space-y-5">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-semibold text-ink-900">My appointments</h1>
          <p className="mt-1 text-sm text-ink-500">Upcoming visits and your past visit summaries.</p>
        </div>
        <Link to="/doctors">
          <Button>Book another</Button>
        </Link>
      </div>

      {justBooked && (
        <Alert tone="success" title="Appointment confirmed">
          A confirmation email is on its way, and your doctor will see your symptom summary before the visit.{" "}
          <button className="underline" onClick={() => setParams({})}>
            Dismiss
          </button>
        </Alert>
      )}

      {cancel.isError && <Alert tone="error">{errorMessage(cancel.error, "Could not cancel")}</Alert>}

      <section className="space-y-3">
        <h2 className="text-sm font-semibold text-ink-700">Upcoming</h2>
        {upcoming.length === 0 ? (
          <Card>
            <EmptyState title="Nothing booked yet">
              <Link to="/doctors" className="text-brand-600 underline">
                Find a doctor
              </Link>{" "}
              to book your first appointment.
            </EmptyState>
          </Card>
        ) : (
          upcoming.map((appointment) => (
            <Card key={appointment.id} className="flex flex-wrap items-center justify-between gap-3 p-5">
              <div>
                <div className="flex items-center gap-2">
                  <h3 className="font-semibold text-ink-900">{appointment.doctorName}</h3>
                  <StatusBadge status={appointment.status} />
                </div>
                <p className="mt-0.5 text-sm text-brand-600">{appointment.specialisation}</p>
                <p className="mt-1 text-sm text-ink-600">{dateTime(appointment.startsAt)}</p>
                {appointment.reasonForVisit && (
                  <p className="mt-1 text-sm text-ink-500">{appointment.reasonForVisit}</p>
                )}
              </div>
              <Button
                variant="secondary"
                loading={cancel.isPending && cancel.variables === appointment.id}
                onClick={() => cancel.mutate(appointment.id)}
              >
                Cancel
              </Button>
            </Card>
          ))
        )}
      </section>

      {past.length > 0 && (
        <section className="space-y-3">
          <h2 className="text-sm font-semibold text-ink-700">Past</h2>
          {past.map((appointment) => (
            <Card key={appointment.id} className="flex flex-wrap items-center justify-between gap-3 p-5">
              <div>
                <div className="flex items-center gap-2">
                  <h3 className="font-medium text-ink-800">{appointment.doctorName}</h3>
                  <StatusBadge status={appointment.status} />
                </div>
                <p className="mt-1 text-sm text-ink-500">{dateTime(appointment.startsAt)}</p>
                {appointment.cancellationReason && (
                  <p className="mt-1 text-sm text-ink-500">
                    {humanise(appointment.cancellationReason)}
                  </p>
                )}
              </div>
              {appointment.status === "COMPLETED" && (
                <Link to={`/appointments/${appointment.id}/summary`}>
                  <Button variant="secondary" icon={<FileText className="h-4 w-4" />}>
                    Visit summary
                  </Button>
                </Link>
              )}
            </Card>
          ))}
        </section>
      )}
    </div>
  );
}
