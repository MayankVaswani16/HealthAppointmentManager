import { useQuery } from "@tanstack/react-query";
import { Activity, Mail } from "lucide-react";
import { api } from "../../lib/api";
import { Alert, Card, CardHeader, Spinner } from "../../components/ui";

interface LlmProbeResult {
  configured: boolean;
  reachable: boolean;
  model: string;
  baseUrl: string;
  latencyMs: number | null;
  error: string | null;
  circuitBreakerState: string;
  impact: string;
}

interface NotificationHealth {
  checkedAt: string;
  pending: number;
  sent: number;
  dead: number;
  healthy: boolean;
  deadLetterSample: {
    template: string;
    recipient: string;
    attempts: number;
    lastError: string;
    createdAt: string;
  }[];
}

/**
 * Operational visibility.
 *
 * The system is built to degrade quietly when the model or the mail server is
 * unavailable — which is correct, but means those failures are invisible unless
 * something surfaces them. This page is that something.
 */
export function AdminOperations() {
  const llm = useQuery({
    queryKey: ["diagnostics-llm"],
    queryFn: async () => (await api.get<LlmProbeResult>("/admin/diagnostics/llm")).data,
    // A live model call on every focus change would be wasteful and billed.
    refetchOnWindowFocus: false,
  });

  const notifications = useQuery({
    queryKey: ["diagnostics-notifications"],
    queryFn: async () => (await api.get<NotificationHealth>("/admin/diagnostics/notifications")).data,
    refetchInterval: 30_000,
  });

  return (
    <div className="space-y-5">
      <div>
        <h1 className="text-xl font-semibold text-ink-900">Operations</h1>
        <p className="mt-1 text-sm text-ink-500">
          Health of the two dependencies the clinic can run without, but should not have to.
        </p>
      </div>

      <Card>
        <CardHeader
          title="AI summaries"
          subtitle="Live check against the model provider"
          action={
            llm.data && (
              <span
                className={
                  "inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium " +
                  (llm.data.reachable
                    ? "bg-emerald-500/12 text-emerald-300 border border-emerald-500/25"
                    : "bg-amber-500/12 text-amber-200 border border-amber-500/25")
                }
              >
                <Activity className="h-3 w-3" />
                {llm.data.reachable ? "Working" : "Degraded"}
              </span>
            )
          }
        />
        <div className="p-5">
          {llm.isLoading ? (
            <Spinner label="Probing the model" />
          ) : llm.isError ? (
            <Alert tone="error">Could not run the probe.</Alert>
          ) : (
            <div className="space-y-3">
              <dl className="grid gap-3 sm:grid-cols-2">
                <Stat label="Model" value={llm.data!.model} />
                <Stat label="Circuit breaker" value={llm.data!.circuitBreakerState} />
                <Stat
                  label="Round trip"
                  value={llm.data!.latencyMs != null ? `${llm.data!.latencyMs} ms` : "n/a"}
                />
                <Stat label="Endpoint" value={llm.data!.baseUrl} />
              </dl>
              <Alert tone={llm.data!.reachable ? "success" : "warning"}>
                {llm.data!.impact}
                {llm.data!.error && <p className="mt-1 font-mono text-xs">{llm.data!.error}</p>}
              </Alert>
            </div>
          )}
        </div>
      </Card>

      <Card>
        <CardHeader
          title="Notifications"
          subtitle="Every email goes through the outbox, so nothing is lost when SMTP is down"
          action={<Mail className="h-4 w-4 text-ink-400" />}
        />
        <div className="p-5">
          {notifications.isLoading ? (
            <Spinner />
          ) : (
            <div className="space-y-3">
              <dl className="grid grid-cols-3 gap-3">
                <Stat label="Waiting" value={String(notifications.data!.pending)} />
                <Stat label="Delivered" value={String(notifications.data!.sent)} />
                <Stat label="Gave up" value={String(notifications.data!.dead)} />
              </dl>
              {notifications.data!.dead > 0 ? (
                <Alert tone="warning" title="Some notifications exhausted their retries">
                  <ul className="mt-1 space-y-1 text-xs">
                    {notifications.data!.deadLetterSample.slice(0, 5).map((entry, index) => (
                      <li key={index}>
                        <span className="font-medium">{entry.template}</span> to {entry.recipient} —{" "}
                        {entry.attempts} attempts
                      </li>
                    ))}
                  </ul>
                </Alert>
              ) : (
                <Alert tone="success">No failed notifications.</Alert>
              )}
            </div>
          )}
        </div>
      </Card>
    </div>
  );
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-lg bg-ink-50 px-3 py-2">
      <dt className="text-xs text-ink-500">{label}</dt>
      <dd className="mt-0.5 truncate text-sm font-medium text-ink-900" title={value}>
        {value}
      </dd>
    </div>
  );
}
