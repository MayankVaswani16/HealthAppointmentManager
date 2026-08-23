# Healthcare Appointment & Follow-up Manager

### 🔗 Live application — **<https://city-clinic.onrender.com>**

A clinic platform with separate portals for **patients**, **doctors** and **admins**.
Patients book appointments and submit a symptom form; an LLM produces a triage summary
for the doctor before the visit and a plain-language summary for the patient after it.
Email notifications and medication reminders are delivered through a transactional
outbox.

**Sign in with any of these** — password `Passw0rd!23` for all of them:

| Role | Email |
|---|---|
| Admin | `mayankvaswani81+admin@gmail.com` |
| Doctor | `mayankvaswani81+dr.mehta@gmail.com` (Cardiology) |
| Doctor | `mayankvaswani81+dr.rao@gmail.com` (Dermatology) |
| Doctor | `mayankvaswani81+dr.iyer@gmail.com` (General Medicine) |

For the patient view, register through the UI — patient sign-up is open, and the public
endpoint hard-codes the `PATIENT` role so privileged accounts cannot be created from
outside. The sign-in page also lists the seeded logins, read live from
`GET /api/v1/demo-accounts`.

> **First load takes about 50 seconds.** The instance sleeps after 15 minutes of
> inactivity on the free tier and the JVM has to start. Everything after that is fast.

| | |
|---|---|
| Design write-up | [`SYSTEM_DESIGN.md`](SYSTEM_DESIGN.md) |
| API docs | [`/swagger-ui.html`](https://city-clinic.onrender.com/swagger-ui.html) on the live app |
| Health | [`/actuator/health`](https://city-clinic.onrender.com/actuator/health) |

---

## Contents

- [Architecture](#architecture)
- [Deployment](#deployment)
- [Tech stack](#tech-stack)
- [Running it locally](#running-it-locally)
- [Demo accounts](#demo-accounts)
- [Verification scripts](#verification-scripts)
- [API documentation](#api-documentation)
- [Project layout](#project-layout)
- [Implementation status](#implementation-status)
- [Further documentation](#further-documentation)

---

## Architecture

```
  React SPA (Vite)                Spring Boot API                 PostgreSQL
  ┌────────────────┐   /api/v1   ┌──────────────────────┐        ┌──────────┐
  │ patient portal │────────────▶│ controllers          │        │ 15 tables│
  │ doctor portal  │             │ services (tx bounds) │───────▶│ + GiST   │
  │ admin portal   │             │ repositories         │        │ exclusion│
  └────────────────┘             └──────────┬───────────┘        └──────────┘
                                            │
                        ┌───────────────────┼────────────────────┐
                        ▼                   ▼                    ▼
                 notification_outbox   @Scheduled workers    LLM (async,
                 (durable side         (outbox, holds,       after commit,
                  effects)              reminders)           circuit broken)
```

Three ideas carry most of the design:

1. **The database is the authority on double-booking**, not application code. Partial
   unique indexes and GiST exclusion constraints make an overlapping appointment
   impossible to insert.
2. **Nothing external is called inside a business transaction.** Email, calendar and
   LLM work is queued or deferred, so no third-party outage can fail a booking.
3. **Degradation is explicit, never silent.** When the model is unavailable the doctor
   sees the patient's own words with the failure flagged, and urgency is `null` rather
   than guessed.

The reasoning is set out in full in [`SYSTEM_DESIGN.md`](SYSTEM_DESIGN.md).

## Deployment

The deployed application is a **single service**: Spring Boot serves the API and the
built React app from one origin. That means one URL, no CORS, and one hostname for the
Google OAuth callback to match — rather than two deployables whose configuration has to
be kept in agreement.

`Dockerfile` is a three-stage build (Node → Maven → JRE) that a platform executes in its
own cloud; Docker is not needed locally, and `mvn spring-boot:run` plus `npm run dev`
still work exactly as before. `render.yaml` describes the service and its environment;
nothing in the repo is tied to one provider, so any container host will run it.

See [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md).

## Tech stack

| Layer | Choice | Why |
|---|---|---|
| API | Java 21, Spring Boot 3.5 | Declarative transactions and locking, which is what this problem is mostly about |
| Database | PostgreSQL 17 | Exclusion constraints, partial indexes, `SKIP LOCKED`, advisory locks |
| Migrations | Flyway | Versioned SQL; the schema is reviewable as code |
| Auth | Spring Security + JWT | Stateless access tokens, rotating refresh tokens stored as hashes |
| Background work | `@Scheduled` + outbox table | Meets the background-job requirement with no Redis or broker |
| Resilience | Resilience4j | Circuit breaker and retry around the LLM |
| LLM | Any OpenAI-compatible API | Called over plain `RestClient` so prompts and schemas stay readable |
| Email | Spring Mail + Thymeleaf | HTML templates rendered server-side |
| Frontend | React 19, Vite, TypeScript, Tailwind 4, TanStack Query | — |
| Docs | springdoc-openapi | Swagger UI generated from the controllers, so it cannot drift |

## Running it locally

### Prerequisites

- JDK 21 or newer
- Node.js 20 or newer
- A PostgreSQL 15+ database (local, or a free cloud one such as Neon)

### 1. Database

The schema needs two extensions. Run once against your database:

```sql
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS btree_gist;
```

> `btree_gist` is required — the exclusion constraints that prevent double-booking
> cannot be created without it.

For a local PostgreSQL install, `scripts/setup-db.sql` creates the role, both
databases and the extensions in one step.

### 2. Backend configuration

```bash
cp .env.example backend/.env
```

Then edit `backend/.env`. Minimum required:

```
CLINIC_DB_URL=jdbc:postgresql://localhost:5432/clinic
CLINIC_DB_USERNAME=clinic
CLINIC_DB_PASSWORD=your-password
CLINIC_JWT_SECRET=any-random-string-of-at-least-32-characters
CLINIC_SEED_ENABLED=true
```

> **Every variable is prefixed `CLINIC_`** on purpose. Generic names like `DB_PASSWORD`
> collide with OS environment variables from other projects, and real environment
> variables silently outrank the `.env` file.

Optional — without a key the app still runs and degrades visibly:

```
CLINIC_OPENAI_API_KEY=...
CLINIC_LLM_BASE_URL=https://api.openai.com/v1
CLINIC_LLM_MODEL=gpt-4o-mini
```

Any OpenAI-compatible endpoint works. Verified against Google Gemini via its
compatibility layer (`https://generativelanguage.googleapis.com/v1beta/openai`).

Email is also optional — a failed send is retried by the outbox and can never fail a
booking. To deliver for real, point it at any SMTP relay. Verified against Brevo:

```
CLINIC_MAIL_HOST=smtp-relay.brevo.com
CLINIC_MAIL_PORT=587
CLINIC_MAIL_USERNAME=<the ...@smtp-brevo.com login from SMTP & API -> SMTP>
CLINIC_MAIL_PASSWORD=<the generated SMTP key, not the account password>
CLINIC_MAIL_SMTP_AUTH=true
CLINIC_MAIL_SMTP_STARTTLS=true
CLINIC_MAIL_FROM=<an address verified under Senders>
CLINIC_SEED_EMAIL_BASE=<the same address, so seeded accounts are deliverable>
```

`CLINIC_MAIL_FROM` must be a sender the provider has verified, or every send is
rejected. Setting `CLINIC_SEED_EMAIL_BASE` matters just as much once a real relay is in
play: the default `@clinic.local` addresses hard-bounce, and bounce rate is what gets a
free sending account suspended. The verification scripts derive their throwaway
recipients from the same base for that reason.

Leaving all of it unset points the app at `localhost:1025`, which suits a local mail
catcher.

### 3. Run

```bash
cd backend && ./mvnw spring-boot:run
```

Flyway applies the schema on first boot, and Hibernate validates that every entity
mapping matches it — a mismatch fails startup rather than surfacing later.

```bash
cd frontend && npm install && npm run dev
```

- App: http://localhost:5173
- API: http://localhost:8080
- Swagger UI: http://localhost:8080/swagger-ui.html

The Vite dev server proxies `/api` to the backend, so CORS is not involved in
development.

## Demo accounts

Seeded when `CLINIC_SEED_ENABLED=true`. Password for all of them: `Passw0rd!23`

| Role | Local part | |
|---|---|---|
| Admin | `admin` | |
| Doctor | `dr.mehta` | Cardiology, 30-min slots |
| Doctor | `dr.rao` | Dermatology, 20-min slots |
| Doctor | `dr.iyer` | General Medicine, 15-min slots |

The full addresses depend on `CLINIC_SEED_EMAIL_BASE`:

- **Blank** (default) — `admin@clinic.local`, `dr.mehta@clinic.local`, and so on. Fine
  against a local mail catcher, but no real relay will deliver to that domain.
- **Set to an address you own** — the seeder plus-addresses off it, giving
  `you+admin@gmail.com`, `you+dr.mehta@gmail.com`. Every demo account then lands in one
  real inbox while remaining a distinct login.

The sign-in page reads the seeded logins from `GET /api/v1/demo-accounts` rather than
hard-coding them, so the buttons stay correct whichever base is configured. That route
only exists when seeding is on, so it 404s in production and the panel hides itself.

Register a patient account through the UI — patient registration is open, and the
public endpoint hard-codes the `PATIENT` role so privileged accounts cannot be created
from outside.

The seeder is idempotent and disabled by default; it must never run in production,
where it would create accounts with a published password.

## Verification scripts

Re-runnable against a running instance. These are the evidence behind the design
claims, not one-off demos.

```bash
bash scripts/concurrency-test.sh 50      # 50 simultaneous bookings for one slot
bash scripts/e2e-booking-test.sh         # full patient booking flow
bash scripts/e2e-consultation-test.sh    # notes, prescriptions, reminders, summary
bash scripts/llm-degradation-test.sh     # behaviour when the model is unavailable
```

And a pure-SQL proof of the double-booking guarantee, which runs inside a rolled-back
transaction and leaves nothing behind:

```bash
psql "<connection-string>" -f scripts/verify-constraints.sql
```

Latest results:

```
concurrency-test    50 requests → 1 × 201, 49 × 409, 0 errors
e2e-booking         12/12 passed
e2e-consultation    10/10 passed
llm-degradation     12/12 passed  (run with the LLM key blanked)
verify-constraints   5/5 passed
```

> `llm-degradation-test.sh` asserts the *degraded* path, so it skips itself with an
> explanatory message when the model provider is reachable. Blank
> `CLINIC_OPENAI_API_KEY`, restart, and re-run to exercise it.

## API documentation

Swagger UI at `/swagger-ui.html`, generated from the controllers. Authenticate at
`POST /api/v1/auth/login`, then send `Authorization: Bearer <token>`.

Every failure returns the same shape:

```json
{
  "timestamp": "2026-08-21T09:15:22Z",
  "status": 409,
  "code": "SLOT_ALREADY_TAKEN",
  "message": "That slot was just taken, please pick another",
  "path": "/api/v1/appointments/hold",
  "details": null
}
```

Clients branch on `code`, never on `message`.

## Project layout

```
backend/src/main/java/com/clinic/appointments/
  common/          error model, JWT, shared domain
  config/          typed properties, security, async, OpenAPI, dev seeder
  user/ patient/ doctor/     identity and profiles
  availability/    slot generation (computed, never stored)
  appointment/     booking, holds, cancellation, rescheduling
  symptom/         pre-visit patient input
  llm/             provider client, prompts, summaries, fallbacks
  consultation/    notes, prescriptions, reminders, post-visit summary
  notification/    transactional outbox, email dispatch
  doctorportal/    doctor read-side
  admin/           operational diagnostics

backend/src/main/resources/
  db/migration/    V1 schema, V2 concurrency constraints
  templates/email/ Thymeleaf templates

frontend/src/
  lib/             API client, auth, formatting
  components/      UI primitives and layout
  routes/          patient, doctor and admin screens
```

## Implementation status

**Working and verified**

- Registration, login, refresh-token rotation, role-based access
- Admin doctor management, weekly working hours, leave with cancellation cascade
- Availability computed from working hours minus leave, bookings and notice window
- Booking: hold, confirm with symptom form, reschedule, cancel
- LLM pre-visit triage and post-visit patient summaries, both with verified fallbacks
- Transactional outbox with retry, backoff, dead-lettering and admin visibility
- Email delivery end-to-end through a real SMTP relay (verified against Brevo):
  booking confirmations to both patient and doctor, sent on the first attempt
- Medication reminders expanded from prescription frequency
- Patient, doctor and admin portals
- Google Calendar OAuth 2.0: consent flow, signed `state`, encrypted refresh tokens,
  event create/update/delete driven off the outbox, and a connect/disconnect screen

**Needs your own credentials**

- **Google Calendar** ships disabled (`CLINIC_GOOGLE_CALENDAR_ENABLED=false`) because it
  needs a Google Cloud OAuth client, which cannot be committed. Everything up to the
  token exchange is verified without one — consent URL construction, state signing, the
  refusal of a state token as an access token, tampered state, and declined consent. See
  [`docs/GOOGLE_CALENDAR_SETUP.md`](docs/GOOGLE_CALENDAR_SETUP.md) §5. With the feature
  off, bookings still enqueue calendar operations and the dispatcher completes them
  without calling Google, so no backlog accumulates.

**Not implemented**

- Automated JUnit tests. Verification is via the scripts above, which run against a
  live instance; Testcontainers was dropped because it requires Docker.

## Further documentation

| Document | Contents |
|---|---|
| [`SYSTEM_DESIGN.md`](SYSTEM_DESIGN.md) | The 800-word design write-up |
| [`docs/DB_SCHEMA.md`](docs/DB_SCHEMA.md) | Tables, relationships and constraint rationale |
| [`docs/LLM_PROMPTS.md`](docs/LLM_PROMPTS.md) | Both prompts, schemas and failure handling |
| [`docs/GOOGLE_CALENDAR_SETUP.md`](docs/GOOGLE_CALENDAR_SETUP.md) | OAuth setup steps |
| [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md) | Deploying as a single service |
| [`.env.example`](.env.example) | Every configuration variable |
