import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useSearchParams } from "react-router-dom";
import { CalendarCheck, ExternalLink } from "lucide-react";
import { api, errorMessage } from "../lib/api";
import { dateTime } from "../lib/format";
import { Alert, Button, Card, CardHeader, Spinner } from "../components/ui";

interface ConnectionStatus {
  connected: boolean;
  featureEnabled: boolean;
  googleAccountEmail: string | null;
  connectedAt: string | null;
  lastSyncAt: string | null;
}

/** Outcomes the OAuth callback redirects back with. */
const OUTCOMES: Record<string, { tone: "success" | "warning" | "error"; message: string }> = {
  connected: { tone: "success", message: "Your Google Calendar is connected." },
  declined: { tone: "warning", message: "You cancelled the Google consent screen. Nothing was changed." },
  invalid: { tone: "error", message: "That connection link was incomplete. Please start again." },
  failed: { tone: "error", message: "Google could not complete the connection. Please try again." },
};

export function CalendarSettings() {
  const queryClient = useQueryClient();
  const [params, setParams] = useSearchParams();
  const outcome = params.get("google");

  const status = useQuery({
    queryKey: ["calendar-status"],
    queryFn: async () => (await api.get<ConnectionStatus>("/calendar/status")).data,
  });

  const connect = useMutation({
    mutationFn: async () =>
      (await api.get<{ authorizationUrl: string }>("/calendar/connect")).data,
    // A full navigation, not a fetch: the consent screen has to render in the
    // browser, and Google refuses to be framed.
    onSuccess: (data) => {
      window.location.href = data.authorizationUrl;
    },
  });

  const disconnect = useMutation({
    mutationFn: async () => api.delete("/calendar/connection"),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["calendar-status"] }),
  });

  if (status.isLoading) return <Spinner label="Checking your calendar connection" />;

  const data = status.data!;

  return (
    <div className="mx-auto max-w-2xl space-y-4">
      <div>
        <h1 className="text-xl font-semibold text-ink-900">Google Calendar</h1>
        <p className="mt-1 text-sm text-ink-500">
          Connect your calendar and appointments will appear in it automatically.
        </p>
      </div>

      {outcome && OUTCOMES[outcome] && (
        <Alert tone={OUTCOMES[outcome].tone}>
          {OUTCOMES[outcome].message}{" "}
          <button className="underline" onClick={() => setParams({})}>
            Dismiss
          </button>
        </Alert>
      )}

      {!data.featureEnabled ? (
        <Alert tone="info" title="Not configured on this server">
          Google Calendar integration is switched off. An administrator needs to set
          <code className="mx-1 font-mono text-xs">CLINIC_GOOGLE_CLIENT_ID</code> and
          <code className="mx-1 font-mono text-xs">CLINIC_GOOGLE_CLIENT_SECRET</code>.
          Everything else works normally without it.
        </Alert>
      ) : data.connected ? (
        <Card>
          <CardHeader
            title="Connected"
            subtitle={data.googleAccountEmail ?? "Google account"}
            action={<CalendarCheck className="h-5 w-5 text-emerald-400" />}
          />
          <div className="space-y-3 p-5">
            <dl className="grid gap-3 sm:grid-cols-2 text-sm">
              <div>
                <dt className="text-xs text-ink-500">Connected</dt>
                <dd className="text-ink-800">
                  {data.connectedAt ? dateTime(data.connectedAt) : "-"}
                </dd>
              </div>
              <div>
                <dt className="text-xs text-ink-500">Last event synced</dt>
                <dd className="text-ink-800">
                  {data.lastSyncAt ? dateTime(data.lastSyncAt) : "No events synced yet"}
                </dd>
              </div>
            </dl>

            <Alert tone="info">
              New bookings create an event, and cancelling or rescheduling updates it.
              Disconnecting stops future syncing but leaves events already in your
              calendar untouched.
            </Alert>

            {disconnect.isError && (
              <Alert tone="error">{errorMessage(disconnect.error)}</Alert>
            )}

            <div className="flex justify-end">
              <Button
                variant="secondary"
                loading={disconnect.isPending}
                onClick={() => disconnect.mutate()}
              >
                Disconnect
              </Button>
            </div>
          </div>
        </Card>
      ) : (
        <Card>
          <CardHeader title="Not connected" />
          <div className="space-y-4 p-5">
            <p className="text-sm text-ink-600">
              Connecting lets the clinic add your appointments to your Google Calendar,
              with a reminder an hour before and an email the day before. We ask only for
              permission to manage events — not to read or change your calendars.
            </p>

            {connect.isError && <Alert tone="error">{errorMessage(connect.error)}</Alert>}

            <Button
              loading={connect.isPending}
              icon={<ExternalLink className="h-4 w-4" />}
              onClick={() => connect.mutate()}
            >
              Connect Google Calendar
            </Button>
          </div>
        </Card>
      )}
    </div>
  );
}
