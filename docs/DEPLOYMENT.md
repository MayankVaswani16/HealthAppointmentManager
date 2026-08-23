# Deployment

The deployed application is a **single service**. Spring Boot serves both the REST API
and the built React app from one origin, which means one URL, no CORS, and one hostname
for the Google OAuth callback to match.

`Dockerfile` is a three-stage build: Node compiles the frontend, Maven packages the
backend with that build on its classpath, and a JRE image runs the jar. The platform
executes it in their cloud — Docker is never installed or run locally, and development
is unchanged (`mvn spring-boot:run` plus `npm run dev`).

The instructions below use **Koyeb**. Nothing in the repo is specific to it: the
`Dockerfile` is standard and `PORT` is read from the environment, so Fly.io, Railway,
Cloud Run or any container host works from the same files.

---

## 1. Prerequisites

- The Neon database, already provisioned
- A Brevo SMTP key and a verified sender
- A Gemini (or other OpenAI-compatible) API key
- The repo pushed to GitHub

## 2. Create the service

1. Sign in at <https://app.koyeb.com> with GitHub.
2. **Create Web Service → GitHub**, select the repository and the `main` branch.
3. Set the builder to **Dockerfile**. Koyeb detects the `Dockerfile` at the repo root;
   leave the path as the default.
4. Set the exposed **port to 8080**, matching `EXPOSE` in the Dockerfile. Koyeb injects
   a `PORT` variable and `application.yml` reads `${PORT:8080}`, so the two agree either
   way — but naming it explicitly avoids a health check against the wrong port.
5. Set the **health check path** to `/actuator/health`.
6. Add the environment variables below.
7. Deploy. The first build takes 5–10 minutes: npm install, Maven dependency resolution
   and two compilations. Later builds reuse cached layers.

## 3. Environment variables

Copy the values from `backend/.env`. Nothing is read from that file in a deployed build
— it is in both `.gitignore` and `.dockerignore`, and the platform supplies the
environment instead.

| Variable | Value |
|---|---|
| `CLINIC_DB_URL` | `jdbc:postgresql://<neon-host>/neondb?sslmode=require` |
| `CLINIC_DB_USERNAME` | `neondb_owner` |
| `CLINIC_DB_PASSWORD` | your Neon password |
| `CLINIC_JWT_SECRET` | any random string of 32+ characters |
| `CLINIC_ENCRYPTION_KEY` | `openssl rand -base64 32` — a **new** one, not the dev default |
| `CLINIC_APP_BASE_URL` | `https://<your-app>.koyeb.app` |
| `CLINIC_FRONTEND_URL` | the same URL — the app is single-origin |
| `CLINIC_CORS_ORIGINS` | the same URL |
| `CLINIC_OPENAI_API_KEY` | your Gemini key |
| `CLINIC_LLM_BASE_URL` | `https://generativelanguage.googleapis.com/v1beta/openai` |
| `CLINIC_LLM_MODEL` | the model id you tested with |
| `CLINIC_MAIL_HOST` | `smtp-relay.brevo.com` |
| `CLINIC_MAIL_PORT` | `587` |
| `CLINIC_MAIL_SMTP_AUTH` | `true` |
| `CLINIC_MAIL_SMTP_STARTTLS` | `true` |
| `CLINIC_MAIL_USERNAME` | the `…@smtp-brevo.com` login |
| `CLINIC_MAIL_PASSWORD` | the Brevo SMTP key |
| `CLINIC_MAIL_FROM` | your verified sender address |
| `CLINIC_MAIL_FROM_NAME` | `City Clinic` |
| `CLINIC_SEED_ENABLED` | `true` |
| `CLINIC_SEED_EMAIL_BASE` | the same address as `CLINIC_MAIL_FROM` |
| `CLINIC_TIMEZONE` | `Asia/Kolkata` |
| `CLINIC_GOOGLE_CALENDAR_ENABLED` | `false` until step 4 |

Mark every credential as a **secret** rather than a plain variable, so it is not
readable from the service's configuration page afterwards.

`CLINIC_SEED_ENABLED=true` is deliberate here: this is a portfolio deployment an
evaluator needs to sign into. It would be `false` for a real clinic, where seeded
accounts sharing a published password would be a serious problem.

## 4. Google Calendar on the deployed host

Calendar ships disabled, because the OAuth client only trusts callback URLs registered
in advance. Once the app has a URL:

1. Google Cloud Console → **Credentials** → your OAuth client.
2. **Add** a second authorised redirect URI — do not replace the localhost one, or local
   development stops working:
   ```
   https://<your-app>.koyeb.app/api/v1/calendar/oauth/callback
   ```
3. Set on the service:
   ```
   CLINIC_GOOGLE_CALENDAR_ENABLED=true
   CLINIC_GOOGLE_CLIENT_ID=<client id>
   CLINIC_GOOGLE_CLIENT_SECRET=<client secret>
   CLINIC_GOOGLE_REDIRECT_URI=https://<your-app>.koyeb.app/api/v1/calendar/oauth/callback
   ```
4. Add any Google account you will demo with under **Audience → Test users**.

`CLINIC_GOOGLE_REDIRECT_URI` must match the registered URI character for character. A
mismatch produces `redirect_uri_mismatch`, the single most common failure here.

Remember the platform limit noted in [`GOOGLE_CALENDAR_SETUP.md`](GOOGLE_CALENDAR_SETUP.md):
while the OAuth app is in *Testing*, Google expires refresh tokens after seven days, so
a connection made today stops working about a week later until reconnected.

## 5. Free-tier behaviour

Free instances are small and may sleep when idle, waking on the next request. The JVM
flags in the Dockerfile are chosen for exactly that shape:

- `MaxRAMPercentage=70` sizes the heap from what the container is actually granted,
  rather than a fixed `-Xmx` that would be wrong on every tier but one
- `UseSerialGC` — a parallel collector's overhead is not worth paying below ~1 vCPU
- `TieredStopAtLevel=1` keeps the JIT at C1: slightly slower steady state, meaningfully
  faster startup, which is what matters when the instance has to wake

If the service is killed on startup, the instance is out of memory. Either move to a
larger one or lower `MaxRAMPercentage`.

Scheduled work — the outbox worker, hold expiry, medication reminders — only runs while
the instance is awake. Fine for a demo; not acceptable for a real clinic, which is the
honest reason to state it rather than leave it implied.

## 6. Verifying a deploy

```bash
curl -s https://<your-app>.koyeb.app/actuator/health
```

Expect `{"status":"UP"}`. Then in a browser:

- `/` — the landing page
- `/login` — sign in with a seeded account; `GET /api/v1/demo-accounts` lists them
- Refresh directly on `/admin/doctors` — it must load rather than 404, which is the
  client-route fallback in `SpaResourceConfig` doing its job
- Book an appointment and confirm the email arrives

The verification scripts also run against a deployed instance:

```bash
BASE=https://<your-app>.koyeb.app bash scripts/e2e-booking-test.sh
```

## 7. Configuration that differs from local

| Variable | Local | Deployed |
|---|---|---|
| `CLINIC_APP_BASE_URL` | `http://localhost:8080` | the deployed URL |
| `CLINIC_FRONTEND_URL` | `http://localhost:5173` | the same deployed URL |
| `CLINIC_GOOGLE_REDIRECT_URI` | localhost callback | deployed callback |
| `CLINIC_ENCRYPTION_KEY` | committed dev default | a freshly generated key |

Everything else is identical.

## Troubleshooting

| Symptom | Cause |
|---|---|
| Build fails resolving Maven dependencies | Usually a transient network fault in the build. Retry |
| Boots then exits immediately | Check `CLINIC_DB_*`. Neon requires `sslmode=require` in the JDBC URL |
| Killed during startup, no stack trace | Out of memory. Use a larger instance or lower `MaxRAMPercentage` |
| `encryption-key must decode to exactly 32 bytes` | `CLINIC_ENCRYPTION_KEY` is not base64 of 32 bytes. Regenerate with `openssl rand -base64 32` |
| Health check never passes | The service port does not match `EXPOSE 8080`, or the path is not `/actuator/health` |
| Every page 404s except `/` | The frontend stage produced no `dist`. Check the npm step in the build log |
| API returns HTML instead of JSON | The SPA fallback caught a path it should not. `SERVER_OWNED` in `SpaResourceConfig` lists the excluded prefixes |
| Emails stop arriving | Brevo suspends accounts on bounce rate. Check its dashboard |

### A note on Render

An earlier version of this document targeted Render. It is a good platform, but every
`*.onrender.com` host resolves into `216.24.57.0/24`, and that range is unreachable from
some networks — including the one this project was developed on, where TCP 443 to those
addresses is dropped while DNS resolves normally. Worth checking before committing to
any host:

```bash
curl -sS -o /dev/null -w "%{http_code}\n" --max-time 10 https://<provider-app-domain>
```
