import { useState, type FormEvent } from "react";
import { Navigate, useLocation, useNavigate } from "react-router-dom";
import { Stethoscope } from "lucide-react";
import { useQuery } from "@tanstack/react-query";
import { Alert, Button, Card, Field, Input } from "../components/ui";
import { homeFor, useAuth } from "../lib/auth";
import { api, errorMessage } from "../lib/api";

interface DemoAccounts {
  accounts: { label: string; email: string }[];
  password: string;
}

/**
 * Seeded logins come from the server rather than a constant here.
 *
 * The seeded addresses depend on the backend's `app.seed.email-base` — pointing demo
 * mail at a real inbox rewrites every one of them — so a hard-coded list would quietly
 * start offering credentials that no longer exist. The endpoint is absent when seeding
 * is off, which is what hides this panel in a real deployment.
 */
function useDemoAccounts() {
  return useQuery({
    queryKey: ["demo-accounts"],
    queryFn: async () => (await api.get<DemoAccounts>("/demo-accounts")).data,
    retry: false,
    staleTime: Infinity,
  });
}

/**
 * Combined sign-in and registration.
 *
 * One screen with a toggle rather than two routes: the fields overlap almost
 * entirely, and a patient who lands on the wrong one should not have to
 * navigate to fix it.
 *
 * Only patients can register here, matching the backend — the public endpoint
 * hard-codes the PATIENT role, so doctor and admin accounts cannot be minted
 * from the outside.
 */
export function AuthPage() {
  const { login, register, user } = useAuth();
  const navigate = useNavigate();
  const location = useLocation() as { state?: { from?: string } };

  const demo = useDemoAccounts();

  const [mode, setMode] = useState<"login" | "register">("login");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [fullName, setFullName] = useState("");
  const [phone, setPhone] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  if (user) {
    return <Navigate to={location.state?.from ?? homeFor(user.role)} replace />;
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    setError(null);
    setBusy(true);
    try {
      const signedIn =
        mode === "login"
          ? await login(email, password)
          : await register({ email, password, fullName, phone: phone || undefined });
      navigate(location.state?.from ?? homeFor(signedIn.role), { replace: true });
    } catch (err) {
      setError(errorMessage(err, "Could not sign you in"));
    } finally {
      setBusy(false);
    }
  }

  function useDemo(demoEmail: string, demoPassword: string) {
    setMode("login");
    setEmail(demoEmail);
    setPassword(demoPassword);
    setError(null);
  }

  return (
    <div className="relative flex min-h-full items-center justify-center px-4 py-10">
      <div aria-hidden className="gradient-field" />
      <div aria-hidden className="gradient-grid" />
      <div className="relative z-10 w-full max-w-md">
        <div className="mb-6 flex flex-col items-center">
          <div className="mb-3 flex h-12 w-12 items-center justify-center rounded-xl bg-brand-500">
            <Stethoscope className="h-6 w-6 text-white" />
          </div>
          <h1 className="text-xl font-semibold text-ink-900">City Clinic</h1>
          <p className="mt-1 text-sm text-ink-500">Appointments and follow-up care</p>
        </div>

        <Card className="p-6">
          <div className="mb-5 flex rounded-lg bg-ink-100 p-1">
            {(["login", "register"] as const).map((value) => (
              <button
                key={value}
                type="button"
                onClick={() => {
                  setMode(value);
                  setError(null);
                }}
                className={
                  "flex-1 rounded-md px-3 py-1.5 text-sm font-medium transition-colors " +
                  (mode === value ? "bg-surface text-brand-600 shadow-sm" : "text-ink-500")
                }
              >
                {value === "login" ? "Sign in" : "Create account"}
              </button>
            ))}
          </div>

          <form onSubmit={handleSubmit} className="space-y-4">
            {mode === "register" && (
              <Field label="Full name" required>
                <Input
                  value={fullName}
                  onChange={(e) => setFullName(e.target.value)}
                  placeholder="Sunita Sharma"
                  required
                  autoComplete="name"
                />
              </Field>
            )}

            <Field label="Email" required>
              <Input
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="you@example.com"
                required
                autoComplete="email"
              />
            </Field>

            <Field
              label="Password"
              required
              hint={mode === "register" ? "At least 8 characters" : undefined}
            >
              <Input
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
                autoComplete={mode === "login" ? "current-password" : "new-password"}
              />
            </Field>

            {mode === "register" && (
              <Field label="Phone" hint="Optional">
                <Input
                  value={phone}
                  onChange={(e) => setPhone(e.target.value)}
                  placeholder="+91 98765 43210"
                  autoComplete="tel"
                />
              </Field>
            )}

            {error && <Alert tone="error">{error}</Alert>}

            <Button type="submit" loading={busy} className="w-full">
              {mode === "login" ? "Sign in" : "Create account"}
            </Button>
          </form>
        </Card>

        {/* Present so a reviewer can get into every portal without seeding data by hand.
            Hidden entirely when the server is not serving seeded accounts. */}
        {demo.data && (
          <Card className="mt-4 p-4">
            <p className="text-xs font-medium text-ink-700">Demo accounts</p>
            <p className="mt-0.5 text-xs text-ink-500">
              Password for all seeded accounts:{" "}
              <code className="font-mono">{demo.data.password}</code>
            </p>
            <div className="mt-3 flex flex-wrap gap-2">
              {demo.data.accounts.map((account) => (
                <button
                  key={account.email}
                  type="button"
                  onClick={() => useDemo(account.email, demo.data.password)}
                  title={account.email}
                  className="rounded-lg border border-ink-200 bg-ink-100 px-3 py-1.5 text-xs font-medium text-ink-700 hover:border-brand-500 hover:text-brand-600"
                >
                  {account.label}
                </button>
              ))}
            </div>
            <p className="mt-3 text-xs text-ink-500">
              For the patient view, create an account above — patient registration is open.
            </p>
          </Card>
        )}
      </div>
    </div>
  );
}
