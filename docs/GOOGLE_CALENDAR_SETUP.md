# Google Calendar Setup

Each user connects their **own** calendar over OAuth 2.0. There is no service account:
a service account cannot write to a patient's personal calendar, and the brief asks for
OAuth specifically.

The integration is **off by default**. With `CLINIC_GOOGLE_CALENDAR_ENABLED=false` the
application runs completely normally — bookings still enqueue calendar operations, the
dispatcher completes them without calling Google, and the portal shows an honest
"not configured" notice instead of a button that would fail.

---

## 1. Create Google Cloud credentials

1. Go to <https://console.cloud.google.com> and create a project (or select one).
2. **APIs & Services → Library** → search "Google Calendar API" → **Enable**.
3. **APIs & Services → OAuth consent screen**:
   - User type **External** (unless you have a Workspace org).
   - Fill in app name, support email and developer contact.
   - Add the scope `https://www.googleapis.com/auth/calendar.events`.
     This is the narrowest scope that permits creating and deleting events; do **not**
     request full `calendar` access, which also grants calendar management.
   - While the app is in *Testing*, add each account you intend to demo with under
     **Test users** — Google blocks everyone else with `access_denied`.
4. **APIs & Services → Credentials → Create credentials → OAuth client ID**:
   - Application type **Web application**.
   - Authorised redirect URI:
     - Local: `http://localhost:8080/api/v1/calendar/oauth/callback`
     - Deployed: `https://<your-host>/api/v1/calendar/oauth/callback`
   - Copy the **Client ID** and **Client secret**.

## 2. Configure the application

In `backend/.env`:

```
CLINIC_GOOGLE_CALENDAR_ENABLED=true
CLINIC_GOOGLE_CLIENT_ID=xxxxxxxx.apps.googleusercontent.com
CLINIC_GOOGLE_CLIENT_SECRET=GOCSPX-xxxxxxxx
CLINIC_GOOGLE_REDIRECT_URI=http://localhost:8080/api/v1/calendar/oauth/callback
```

The redirect URI must match what is registered in Google Cloud **exactly**, including
scheme, port and trailing path. A mismatch produces `redirect_uri_mismatch`, which is
the single most common setup failure — the error message from `GoogleOAuthService`
names it explicitly for that reason.

You also need `CLINIC_ENCRYPTION_KEY` — a base64-encoded 32-byte AES key used to
encrypt stored refresh tokens at rest:

```bash
openssl rand -base64 32
```

A development default is committed so the app boots without one, but it must be
replaced in any real deployment.

## 3. Connecting an account

1. The user opens **Calendar sync** in their portal and clicks **Connect Google Calendar**.
2. `GET /api/v1/calendar/connect` returns the Google consent URL as JSON. It is *not* a
   302: the caller is an XHR from the SPA, and a redirect would be followed by `fetch`,
   landing the consent page inside an API response rather than in the browser.
3. The URL carries `access_type=offline` and `prompt=consent`. Both are required to
   receive a **refresh** token rather than only a one-hour access token — omit them and
   the integration appears to work until roughly an hour later.
4. `state` is a short-lived signed JWT carrying the user id and `purpose=oauth_state`.
   That is what makes the flow CSRF-resistant without a server-side session.
5. Google redirects back to `GET /api/v1/calendar/oauth/callback`, which is public in
   `SecurityConfig` — the request arrives from Google with no bearer token.
6. The backend verifies the state, exchanges the code, encrypts the refresh token with
   AES-256-GCM and stores it in `calendar_connections`.
7. Access tokens are minted on demand from the refresh token and **never persisted**.

The callback always redirects to the frontend with
`?google=connected|declined|invalid|failed` rather than returning JSON, because a human
is looking at a browser tab.

### Token separation

`JwtService.verify()` rejects any token carrying a `purpose` claim. An OAuth state token
therefore cannot be replayed as an access token, and an access token cannot be passed
off as state. Both directions are covered by the checks in section 5.

## 4. How sync works

Calendar operations never run inside a booking transaction. Booking enqueues a
`CALENDAR`-channel outbox entry — one for the patient, one for the doctor — and
`CalendarDispatcher` performs the call afterwards:

| Event | Outbox entries queued |
|---|---|
| Booking confirmed | `CREATE_EVENT` × 2 (patient, doctor) |
| Appointment cancelled | `DELETE_EVENT` × 2 |
| Appointment rescheduled | `DELETE_EVENT` for the old slot, `CREATE_EVENT` for the new |
| Doctor marked on leave | `DELETE_EVENT` for every affected patient |

A Google outage therefore cannot fail a booking, and failed calls inherit the retry,
backoff and dead-lettering of the outbox rather than needing a delivery path of their
own.

Created event IDs are written back to `appointments.google_event_id_patient` and
`google_event_id_doctor`, which is what makes later update and delete possible. Which
side an entry belongs to is derived by comparing the outbox recipient against the
patient and doctor on the appointment, rather than duplicated into the payload.

### Failure classification

`CalendarSyncService` sorts failures into three outcomes so the outbox knows what to do
with each:

| Outcome | Cause | Behaviour |
|---|---|---|
| **Transient** | 429, 5xx, network error | Thrown — the outbox retries with exponential backoff, then dead-letters |
| **Revoked** | 401/403 after a successful token refresh | The stored connection is deleted and the entry completes. Retrying cannot help; the user must reconnect |
| **Not connected** | The user never linked a calendar | Completes silently. This is the normal case for most users, not a failure |

That last row matters more than it looks: treating "no calendar linked" as an error
would dead-letter two entries for every booking made by every user who never connected
Google.

`DELETE` returning 404 or 410 is treated as success — the event is gone, which is the
outcome that was wanted.

## 5. Verifying without real credentials

Most of the flow is testable before a Google project exists. With
`CLINIC_GOOGLE_CALENDAR_ENABLED=true` and placeholder client credentials:

```bash
curl -s localhost:8080/api/v1/calendar/connect -H "Authorization: Bearer $TOKEN"
```

Confirm the returned URL carries `access_type=offline`, `prompt=consent`, the
`calendar.events` scope, the exact redirect URI, and a three-part signed `state`.

```bash
curl -s -o /dev/null -w "%{http_code}" localhost:8080/api/v1/auth/me -H "Authorization: Bearer $STATE"
```

A state token must not work as an access token — expect `401`.

```bash
curl -s -o /dev/null -w "%{redirect_url}" "localhost:8080/api/v1/calendar/oauth/callback?code=x&state=$TAMPERED"
curl -s -o /dev/null -w "%{redirect_url}" "localhost:8080/api/v1/calendar/oauth/callback?error=access_denied"
```

A tampered state must redirect with `google=failed`; a cancelled consent screen must
redirect with `google=declined` rather than producing a 500.

Only the token exchange and the Calendar REST calls themselves need real credentials.

## Troubleshooting

| Symptom | Cause |
|---|---|
| `redirect_uri_mismatch` | The configured URI differs from the registered one — check scheme, port and path |
| No refresh token returned | Missing `access_type=offline` and `prompt=consent` |
| `access_denied` on consent | App is in Testing mode and the account is not listed under Test users |
| Portal says "Not configured" | `CLINIC_GOOGLE_CALENDAR_ENABLED` is false, or the client id or secret is blank |
| Connection silently disappears | The user revoked access in their Google account; `CalendarSyncService` deletes the stale connection on 401/403 |
| Events created but not deleted | The stored `google_event_id_*` is missing — check it was written back at creation |
