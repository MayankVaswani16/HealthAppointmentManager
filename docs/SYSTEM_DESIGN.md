# System Design Write-up

Covering the four areas named in the brief: double-booking prevention, doctor-leave
conflict handling, the slot hold mechanism, and notification failure handling.

---

## Double-booking prevention

Three layers, ordered so that each covers what the one below cannot.

**1. Transaction-scoped advisory lock.** Before validating anything, the booking
transaction takes `pg_advisory_xact_lock` keyed on a hash of *(doctor, slot start)*.
Concurrent bookers for the same slot queue rather than race. The lock releases on
commit or rollback, so there is no unlock to forget.

**2. Validation inside the lock.** Working hours, leave days, grid alignment and the
minimum-notice window are checked while the lock is held, so two requests cannot both
pass validation for the same slot.

**3. Database constraints — the actual guarantee.** A partial unique index on
`(doctor_id, starts_at)` filtered to live statuses, plus GiST exclusion constraints on
`tstzrange(starts_at, ends_at)` for both doctor and patient. Application code can be
bypassed or deployed wrong; the constraints cannot.

The exclusion constraint catches what the unique index misses: appointments that start
at different times but still overlap, which happens when a doctor's slot duration
changes. `tstzrange` uses half-open bounds, so back-to-back appointments are correctly
permitted — a constraint that rejected those would silently halve clinic capacity.

A violation is an *expected* outcome under contention, not a bug. The global exception
handler reads the constraint name out of the exception chain and maps it to `409
SLOT_ALREADY_TAKEN` rather than a 500. Verified: 50 simultaneous requests for one slot
produce exactly one 201, forty-nine 409s, and zero server errors.

## Slot hold mechanism

The brief requires symptoms before confirmation, which creates a window in which two
patients can both be filling in a form for the same slot. Booking is therefore two
steps: selecting a slot inserts a row with status `HELD` and a ten-minute expiry, then
the symptom form is shown, then confirmation promotes `HELD → CONFIRMED`.

Because `HELD` counts as live in the partial index, the hold occupies the slot the
instant it is created — before the patient types anything.

Expiry is guarded twice, deliberately split:

- `Appointment.confirm()` re-checks expiry itself, so a lapsed hold can never be
  confirmed **even if the sweeper is stopped or broken**. Correctness does not depend
  on a scheduled job.
- A sweeper releases expired holds so the slot returns to the pool. Liveness depends on
  the schedule, but the worst case is a slot staying blocked for one polling interval.

Periodic jobs are exactly the thing that silently stops running in production, so
nothing load-bearing is placed on one.

## Doctor leave conflict handling

Recording leave is not a calendar edit; it is a cascade that cancels real appointments
and owes those patients an explanation. One transaction writes the leave record,
cancels every live appointment that day, and queues an apology email plus a calendar
deletion per affected patient. There is no state in which a patient is cancelled but
never told, or told but not cancelled.

Because the operation is destructive, a separate non-destructive endpoint reports how
many appointments *would* be cancelled, so the admin UI can confirm the blast radius
first. Removing a leave day afterwards deliberately does **not** reinstate bookings —
those patients have already been told, and silently un-cancelling would be worse than
leaving the slots open.

## Notification failure handling

Every side effect goes through a **transactional outbox**. Booking writes the
appointment row and the notification row in the same transaction: if it commits the
notification will eventually be delivered, and if it rolls back neither exists. No SMTP
or Google outage can decide whether a booking succeeds.

A background dispatcher claims work with `SELECT … FOR UPDATE SKIP LOCKED`, which lets
several instances poll concurrently without ShedLock — coordination is delegated to the
database rather than bolted on. Each entry is delivered in its own transaction, so one
bad recipient cannot roll back forty-nine successful sends.

Failures are classified rather than lumped together. Transient ones (connection
refused, timeouts, 5xx) back off 1m → 5m → 30m → 2h → 12h, then land in `DEAD` where an
admin diagnostics endpoint surfaces them. Permanent ones (missing template, bad
credentials) skip straight to `DEAD`, because retrying four more times only hides a real
bug behind a slow-burning queue.

Delivery is **at-least-once**. A worker can send and die before recording the send,
producing a duplicate. That is the correct trade: a duplicate confirmation is an
annoyance, a missing one is a patient who never learns their appointment exists.

The same reasoning governs the LLM. Summaries generate *after commit*, asynchronously,
behind a circuit breaker. When the model is unavailable the doctor still receives the
patient's own words verbatim, and urgency is stored as `null` rather than defaulted —
an unassessed patient displayed as low urgency would be actively dangerous.
