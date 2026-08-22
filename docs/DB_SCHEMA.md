# Database Schema

PostgreSQL 15+. Defined in
[`V1__initial_schema.sql`](../backend/src/main/resources/db/migration/V1__initial_schema.sql)
and
[`V2__booking_concurrency_constraints.sql`](../backend/src/main/resources/db/migration/V2__booking_concurrency_constraints.sql).

Conventions throughout: UUID primary keys, `TIMESTAMPTZ` for every instant, enum-like
columns as `VARCHAR` + `CHECK` (so adding a value is a plain migration rather than an
`ALTER TYPE` dance), and `version` columns backing JPA optimistic locking.

---

## Entity relationships

```
users ──1:1── patient_profiles ──┐
  │                              ├──< appointments >── doctor_profiles ──1:1── users
  ├──1:1── doctor_profiles ──────┘         │                  │
  │                                        │                  ├──< doctor_working_hours
  ├──< refresh_tokens                      │                  └──< doctor_leaves
  └──1:1── calendar_connections            │
                                           ├──1:1── symptom_submissions
                                           ├──1:1── pre_visit_summaries
                                           └──1:1── consultations
                                                        ├──< prescriptions ──< medication_reminders
                                                        └──1:1── post_visit_summaries

notification_outbox   (standalone — durable side effects)
```

## Tables

| Table | Purpose | Notable |
|---|---|---|
| `users` | Identity for all three roles | Unique index on `LOWER(email)`, so one address cannot register twice under different capitalisation |
| `refresh_tokens` | Server-side half of the refresh flow | Stores a SHA-256 hash, never the token, so a database leak yields no usable sessions |
| `patient_profiles` / `doctor_profiles` | Role-specific data | Doctor carries slot geometry: `slot_duration_min`, `buffer_min` |
| `doctor_working_hours` | Recurring weekly template | Unique on `(doctor, day, start_time)` so a doctor can run separate morning and evening clinics |
| `doctor_leaves` | Exceptions to the template | Unique on `(doctor, date)` |
| `appointments` | The central entity | See constraints below |
| `symptom_submissions` | Patient's own words | Never overwritten by generated text |
| `pre_visit_summaries` | AI triage output | `urgency_level` is **nullable** — see below |
| `consultations` | Doctor's clinical record | |
| `prescriptions` | Medication issued | `frequency` drives reminder expansion |
| `post_visit_summaries` | Patient-friendly rewrite | Mirrors the pre-visit provenance fields |
| `medication_reminders` | One row per dose occurrence | Unique on `(prescription, scheduled_at)` gives idempotency for free |
| `notification_outbox` | Every side effect | Unique `idempotency_key` prevents duplicate enqueue |
| `calendar_connections` | Google OAuth linkage | Refresh token stored as AES-GCM ciphertext |

## Design decisions worth explaining

### Slots are computed, never stored

There is no `slots` table. Availability is derived per request:

```
working hours template − leave days − live appointments − slots inside the notice window
```

A materialised slot table would need regenerating every time a doctor edits their hours
or slot duration, and would let the grid and the template silently disagree. The only
persisted rows are actual appointments. Cost is three queries per availability request
regardless of window size.

### `urgency_level` is nullable on purpose

`NULL` means the model was unavailable and the row is a fallback. Defaulting it to
`LOW` would be actively dangerous — an unassessed patient displayed as low urgency is
worse than one displayed as unassessed — so the absence survives all the way to the
doctor's screen, where it renders as "Not assessed".

### Provenance on every generated row

Both summary tables carry `model_used`, `prompt_version`, `is_fallback` and
`failure_reason`. In a clinical context, which model and which prompt revision produced
a piece of text needs an answer after the fact.

### The outbox payload is a snapshot

`notification_outbox.payload` is a `JSONB` snapshot captured at enqueue time rather than
an appointment id to re-read later. If the appointment changes before the worker runs,
the email should still say what was true when it was triggered.

---

## The double-booking constraints

This is where the anti-double-booking guarantee actually lives.

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- Guard 1: no two live appointments share a doctor and a start time.
-- Partial, so cancelled history stops blocking the slot. HELD counts as live,
-- which is what makes the hold mechanism work at all.
CREATE UNIQUE INDEX uq_appointment_active_slot
    ON appointments (doctor_id, starts_at)
    WHERE status IN ('HELD', 'CONFIRMED');

-- Guard 2: no two live appointments for one doctor may overlap.
-- Catches what Guard 1 misses: ranges that start at different times but still
-- collide, which happens when slot_duration_min changes.
ALTER TABLE appointments ADD CONSTRAINT appt_no_overlap
    EXCLUDE USING gist (
        doctor_id WITH =,
        tstzrange(starts_at, ends_at) WITH &&
    ) WHERE (status IN ('HELD', 'CONFIRMED'));

-- Guard 3: a patient cannot be in two places at once either.
ALTER TABLE appointments ADD CONSTRAINT appt_patient_no_overlap
    EXCLUDE USING gist (
        patient_id WITH =,
        tstzrange(starts_at, ends_at) WITH &&
    ) WHERE (status IN ('HELD', 'CONFIRMED'));
```

`tstzrange` defaults to `[)` bounds, so 10:00–10:30 and 10:30–11:00 correctly do **not**
overlap. A constraint that rejected back-to-back appointments would silently halve
clinic capacity.

There is also a check constraint that a `HELD` row must carry `hold_expires_at` — a hold
with no expiry would never be swept up and would occupy its slot forever.

Constraint violations map to HTTP codes by name in `GlobalExceptionHandler`, so a lost
race returns `409 SLOT_ALREADY_TAKEN` rather than a 500.

## Indexes beyond the constraints

| Index | Serves |
|---|---|
| `idx_appt_doctor_time`, `idx_appt_patient_time` | Schedule and history listings |
| `idx_appt_hold_expiry` (partial, `HELD`) | The hold sweeper, without scanning the table |
| `idx_appt_upcoming` (partial, `CONFIRMED`) | The 24-hour reminder scan |
| `idx_outbox_dispatchable` (partial, `PENDING`) | The outbox dispatcher hot path |
| `idx_med_reminder_due` (partial, `PENDING`) | The medication reminder poll |

Every hot background query is served by a partial index restricted to exactly the rows
that job cares about.

## Verifying it

`scripts/verify-constraints.sql` proves the guarantee inside a transaction it then rolls
back, so it is safe against any environment:

```
TEST 1 PASSED - exact duplicate slot rejected
TEST 2 PASSED - partial overlap rejected
TEST 3 PASSED - back-to-back appointment allowed
TEST 4 PASSED - patient double-booking rejected
TEST 5 PASSED - cancelled appointment freed its slot
```
