import { Link } from "react-router-dom";
import {
  Activity,
  BarChart3,
  CalendarSync,
  Lock,
  ShieldCheck,
  Sparkles,
  Stethoscope,
  UserRound,
} from "lucide-react";

/**
 * Public landing page.
 *
 * Rendered outside the app shell — a visitor who is not signed in has no role,
 * so the sidebar has nothing to show them. The three portal cards are the whole
 * point of the page: they replace "sign in and hope you land somewhere useful"
 * with a visible statement of who the system is for.
 */

interface PortalProps {
  icon: typeof UserRound;
  title: string;
  body: string;
  cta: string;
  featured?: boolean;
}

function Portal({ icon: Icon, title, body, cta, featured = false }: PortalProps) {
  return (
    <Link
      to="/login"
      className="group relative flex flex-col items-center overflow-hidden rounded-lg border border-ink-200 bg-surface p-5 text-center transition-colors hover:bg-ink-100"
    >
      {featured && (
        <div className="pointer-events-none absolute inset-0 bg-gradient-to-b from-brand-500/8 to-transparent opacity-0 transition-opacity group-hover:opacity-100" />
      )}
      <div className="relative z-10 mb-4 flex h-12 w-12 items-center justify-center rounded-full bg-ink-200 transition-colors group-hover:bg-brand-500/20">
        <Icon className="h-5 w-5 text-ink-600 transition-colors group-hover:text-brand-600" />
      </div>
      <h3 className="relative z-10 mb-2 text-lg font-medium text-ink-900">{title}</h3>
      <p className="relative z-10 mb-6 text-sm text-ink-500">{body}</p>
      <span
        className={
          "relative z-10 mt-auto w-full rounded-lg py-2 text-xs font-semibold uppercase tracking-wider transition-colors " +
          (featured
            ? "bg-brand-500 text-on-brand group-hover:bg-brand-600"
            : "border border-ink-300 text-ink-700 group-hover:border-brand-500 group-hover:text-brand-600")
        }
      >
        {cta}
      </span>
    </Link>
  );
}

export function Landing() {
  return (
    <div className="relative flex min-h-full flex-col overflow-x-hidden">
      {/*
        Background. A layered field rather than a flat fill: two large radial
        washes for colour, a vertical scrim so text at the top stays legible, and
        a faint grid to give the dark space some structure. All fixed and behind
        everything, so scrolling moves content across a stable backdrop.
      */}
      <div
        aria-hidden
        className="pointer-events-none fixed inset-0 z-0"
        style={{
          background:
            "radial-gradient(120% 90% at 85% -10%, rgba(20,184,166,0.28) 0%, rgba(20,184,166,0.06) 35%, transparent 65%)," +
            "radial-gradient(100% 80% at 5% 110%, rgba(0,162,230,0.22) 0%, rgba(0,162,230,0.05) 40%, transparent 70%)," +
            "linear-gradient(180deg, #0e0e10 0%, #121316 45%, #0c0d0f 100%)",
        }}
      />
      <div
        aria-hidden
        className="pointer-events-none fixed inset-0 z-0 opacity-[0.035]"
        style={{
          backgroundImage:
            "linear-gradient(rgba(255,255,255,0.5) 1px, transparent 1px)," +
            "linear-gradient(90deg, rgba(255,255,255,0.5) 1px, transparent 1px)",
          backgroundSize: "64px 64px",
          maskImage: "radial-gradient(80% 60% at 50% 0%, #000 0%, transparent 80%)",
          WebkitMaskImage: "radial-gradient(80% 60% at 50% 0%, #000 0%, transparent 80%)",
        }}
      />

      {/* Navigation */}
      <nav className="glass-panel fixed top-0 z-50 flex h-16 w-full items-center justify-between border-x-0 border-t-0 px-5 md:px-8">
        <div className="flex items-center gap-2">
          <Activity className="h-5 w-5 text-brand-500" strokeWidth={2.5} />
          <span className="text-xl font-bold tracking-tight text-brand-600">City Clinic</span>
        </div>
        <div className="hidden items-center gap-7 text-xs font-medium uppercase tracking-wider text-ink-600 md:flex">
          <a className="transition-colors hover:text-brand-600" href="#features">
            Features
          </a>
          <a className="transition-colors hover:text-brand-600" href="#portals">
            Portals
          </a>
        </div>
        <div className="flex items-center gap-4">
          <Link
            to="/login"
            className="text-xs font-medium uppercase tracking-wider text-ink-900 transition-colors hover:text-brand-600"
          >
            Sign in
          </Link>
          <Link
            to="/login"
            className="rounded-lg bg-brand-500 px-4 py-2 text-xs font-semibold uppercase tracking-wider text-on-brand transition-colors hover:bg-brand-600"
          >
            Get started
          </Link>
        </div>
      </nav>

      <main className="relative z-10 mx-auto w-full max-w-[1200px] flex-grow px-4 pb-16 pt-32 md:px-6">
        {/* Hero */}
        <section id="portals" className="mb-24 flex flex-col items-center text-center">
          <div className="mb-8 inline-flex items-center gap-2 rounded-full border border-ink-300 bg-ink-100 px-3 py-1">
            <span className="h-2 w-2 animate-pulse rounded-full bg-brand-500" />
            <span className="mono-data text-xs text-ink-600">
              Appointments, triage and reminders in one place
            </span>
          </div>

          <h1 className="mb-6 max-w-4xl text-4xl font-bold leading-[1.1] tracking-[-0.04em] text-ink-900 md:text-6xl">
            Healthcare appointments,{" "}
            <span className="bg-gradient-to-r from-brand-500 via-brand-600 to-sky-400 bg-clip-text text-transparent">
              simplified.
            </span>
          </h1>

          <p className="mb-12 max-w-2xl text-base text-ink-600 md:text-lg">
            A clinically precise scheduling engine for modern medical practices. Conflict-free
            booking, AI pre-visit triage, and reminders that survive an outage.
          </p>

          {/* Portal chooser */}
          <div className="glass-panel mx-auto grid w-full max-w-4xl grid-cols-1 gap-4 rounded-xl p-6 shadow-[0_0_40px_rgba(20,184,166,0.10)] md:grid-cols-3">
            <Portal
              icon={UserRound}
              title="Patient Portal"
              body="Book, reschedule and read your visit summaries."
              cta="Patient login"
            />
            <Portal
              icon={Stethoscope}
              title="Provider Access"
              body="Your day, AI pre-visit briefings and leave management."
              cta="Doctor login"
              featured
            />
            <Portal
              icon={ShieldCheck}
              title="Admin Console"
              body="Doctors, working hours and notification health."
              cta="Admin login"
            />
          </div>
        </section>

        {/* Features */}
        <section id="features" className="mx-auto w-full max-w-5xl py-10">
          <div className="mb-12 text-center">
            <h2 className="mb-4 text-3xl font-semibold tracking-tight text-ink-900">
              Engineered for healthcare
            </h2>
            <p className="mx-auto max-w-xl text-sm text-ink-600">
              The parts that are genuinely hard — concurrency, failure handling and clinical
              safety — are handled in the system rather than left to the clinic.
            </p>
          </div>

          <div className="grid grid-cols-1 gap-4 md:grid-cols-2 lg:grid-cols-3">
            {/* Double-booking */}
            <div className="glass-panel relative flex flex-col overflow-hidden rounded-xl p-6 lg:col-span-2">
              <div className="pointer-events-none absolute -bottom-16 -right-16 h-64 w-64 rounded-full bg-brand-500/5 blur-3xl" />
              <Lock className="mb-4 h-7 w-7 text-brand-500" />
              <h3 className="mb-2 text-lg font-medium text-ink-900">No double bookings, ever</h3>
              <p className="mb-6 max-w-md text-sm text-ink-600">
                Three independent layers: an advisory lock per slot, validation inside that lock,
                and database exclusion constraints that hold even if the application is bypassed.
              </p>
              <div className="mt-auto flex flex-wrap gap-2">
                <span className="mono-data rounded border border-ink-200 bg-ink-200 px-2 py-1 text-xs text-ink-800">
                  50 concurrent → 1 winner
                </span>
                <span className="mono-data rounded border border-ink-200 bg-ink-200 px-2 py-1 text-xs text-ink-800">
                  49 clean 409s
                </span>
              </div>
            </div>

            {/* AI */}
            <div className="ai-panel glass-panel flex flex-col rounded-xl p-6">
              <Sparkles className="mb-4 h-7 w-7 text-sky-300" />
              <h3 className="mb-2 text-lg font-medium text-ink-900">AI pre-visit triage</h3>
              <p className="mb-6 text-sm text-ink-600">
                Structured summaries from the patient&apos;s own symptom form, with a visible
                fallback when the model is unreachable.
              </p>
              <div className="mono-data mt-auto rounded border border-ink-200 bg-ink-50/60 p-3 text-xs text-ink-600">
                <span className="text-brand-600">urgency:</span> MEDIUM
                <br />
                <span className="text-ink-800">&gt; Hx: hypertension, mild.</span>
              </div>
            </div>

            {/* Calendar */}
            <div className="glass-panel flex flex-col rounded-xl p-6">
              <CalendarSync className="mb-4 h-7 w-7 text-ink-800" />
              <h3 className="mb-2 text-lg font-medium text-ink-900">Calendar sync</h3>
              <p className="text-sm text-ink-600">
                Google Calendar over OAuth 2.0. Bookings, cancellations and reschedules flow
                through automatically, for both sides of the appointment.
              </p>
            </div>

            {/* Reliability */}
            <div className="glass-panel flex flex-col rounded-xl p-6 lg:col-span-2">
              <BarChart3 className="mb-4 h-7 w-7 text-brand-500" />
              <h3 className="mb-2 text-lg font-medium text-ink-900">Notifications that survive</h3>
              <p className="mb-6 max-w-md text-sm text-ink-600">
                Email and calendar work is queued in a transactional outbox with retry, backoff
                and dead-lettering. A mail outage delays a reminder; it never fails a booking.
              </p>
              <div className="mt-auto flex h-24 w-full items-end gap-2 border-t border-ink-200 pt-4">
                {[40, 60, 30, 80, 50].map((h, i) => (
                  <div
                    key={h}
                    className={
                      "w-full rounded-t " +
                      (i % 2
                        ? "border-t border-brand-500 bg-brand-500/25"
                        : "bg-ink-200")
                    }
                    style={{ height: `${h}%` }}
                  />
                ))}
              </div>
            </div>
          </div>
        </section>
      </main>

      <footer className="glass-panel mono-data relative z-10 mt-auto flex flex-col items-center justify-between gap-4 border-x-0 border-b-0 px-5 py-6 text-xs text-ink-500 md:flex-row md:px-8">
        <div>City Clinic — appointment and follow-up care system</div>
        <div className="flex gap-6">
          <Link className="transition-colors hover:text-brand-600" to="/login">
            Sign in
          </Link>
          <a className="transition-colors hover:text-brand-600" href="#features">
            Features
          </a>
        </div>
      </footer>
    </div>
  );
}
