-- =====================================================================
-- V2: Structural double-booking prevention.
--
-- These constraints are the last line of defence, and deliberately the
-- authoritative one. The service layer also takes a transaction-scoped
-- advisory lock per (doctor, slot) so that concurrent bookers queue instead of
-- racing, but application code can be bypassed, redeployed wrong, or beaten by
-- a direct SQL insert. The database cannot be.
--
-- Concurrency story, top to bottom:
--   1. pg_advisory_xact_lock(doctor, slot)  -> serialises contenders
--   2. business validation inside that lock -> working hours, leave, ownership
--   3. the two constraints below            -> the guarantee
--   4. DataIntegrityViolationException      -> mapped to 409 SLOT_ALREADY_TAKEN
-- =====================================================================

-- Required so a GiST index can mix uuid equality with range overlap.
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- ---------------------------------------------------------------------
-- Guard 1: no two live appointments may share a doctor and a start time.
--
-- Partial, so cancelled and completed history does not block the slot from
-- being rebooked. HELD counts as live: that is what makes the slot-hold
-- mechanism work at all.
-- ---------------------------------------------------------------------
CREATE UNIQUE INDEX uq_appointment_active_slot
    ON appointments (doctor_id, starts_at)
    WHERE status IN ('HELD', 'CONFIRMED');

-- ---------------------------------------------------------------------
-- Guard 2: no two live appointments for one doctor may overlap in time.
--
-- Guard 1 only catches identical start instants. This catches the harder case:
-- a doctor whose slot_duration_min was changed, or an admin-created appointment
-- off the normal grid, producing ranges that start at different times but still
-- collide (10:00-10:30 against 10:15-10:45).
--
-- tstzrange defaults to '[)' bounds, so back-to-back appointments (10:00-10:30
-- and 10:30-11:00) are correctly treated as non-overlapping.
--
-- Note on buffer_min: the stored range is the appointment itself. Turnaround
-- padding is enforced by the availability engine when it generates the slot
-- grid, not here, so that an admin can still deliberately squeeze in an
-- emergency appointment.
-- ---------------------------------------------------------------------
ALTER TABLE appointments
    ADD CONSTRAINT appt_no_overlap
    EXCLUDE USING gist (
        doctor_id WITH =,
        tstzrange(starts_at, ends_at) WITH &&
    ) WHERE (status IN ('HELD', 'CONFIRMED'));

-- ---------------------------------------------------------------------
-- Guard 3: a patient cannot be in two places at once either.
--
-- Same reasoning applied to the other side of the appointment. Without this, a
-- patient could book two different doctors for the same 10:00 slot.
-- ---------------------------------------------------------------------
ALTER TABLE appointments
    ADD CONSTRAINT appt_patient_no_overlap
    EXCLUDE USING gist (
        patient_id WITH =,
        tstzrange(starts_at, ends_at) WITH &&
    ) WHERE (status IN ('HELD', 'CONFIRMED'));

COMMENT ON CONSTRAINT appt_no_overlap ON appointments IS
    'Prevents overlapping live appointments for the same doctor. Violation maps to HTTP 409 SLOT_ALREADY_TAKEN.';

COMMENT ON CONSTRAINT appt_patient_no_overlap ON appointments IS
    'Prevents a patient holding overlapping live appointments. Violation maps to HTTP 409 PATIENT_DOUBLE_BOOKED.';
