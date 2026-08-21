-- =====================================================================
-- Proves the double-booking guarantee at the database level.
--
-- Runs entirely inside a transaction that is rolled back, so it leaves no
-- data behind and is safe to run against any environment.
--
--   psql "<connection-string>" -f scripts/verify-constraints.sql
--
-- Expected: the first INSERT of each pair succeeds, the second is rejected.
-- =====================================================================

BEGIN;

-- ---------- fixtures ----------
INSERT INTO users (id, email, password_hash, full_name, role)
VALUES ('11111111-1111-1111-1111-111111111111', 'constraint-test-doc@example.com',
        'x', 'Dr Constraint Test', 'DOCTOR'),
       ('22222222-2222-2222-2222-222222222222', 'constraint-test-pat1@example.com',
        'x', 'Patient One', 'PATIENT'),
       ('33333333-3333-3333-3333-333333333333', 'constraint-test-pat2@example.com',
        'x', 'Patient Two', 'PATIENT');

INSERT INTO doctor_profiles (id, user_id, specialisation, slot_duration_min)
VALUES ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
        '11111111-1111-1111-1111-111111111111', 'Cardiology', 30);

INSERT INTO patient_profiles (id, user_id)
VALUES ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', '22222222-2222-2222-2222-222222222222'),
       ('cccccccc-cccc-cccc-cccc-cccccccccccc', '33333333-3333-3333-3333-333333333333');

-- ---------- baseline appointment: 10:00 to 10:30 ----------
INSERT INTO appointments (doctor_id, patient_id, starts_at, ends_at, status)
VALUES ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
        'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb',
        '2030-01-01 10:00:00+00', '2030-01-01 10:30:00+00', 'CONFIRMED');

SELECT 'SETUP OK - baseline appointment 10:00-10:30 created' AS step;

-- ---------------------------------------------------------------------
-- TEST 1: identical start time, different patient.
-- Should trip uq_appointment_active_slot.
-- ---------------------------------------------------------------------
SAVEPOINT t1;
DO $$
BEGIN
    INSERT INTO appointments (doctor_id, patient_id, starts_at, ends_at, status, hold_expires_at)
    VALUES ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
            'cccccccc-cccc-cccc-cccc-cccccccccccc',
            '2030-01-01 10:00:00+00', '2030-01-01 10:30:00+00', 'HELD', NOW() + INTERVAL '10 minutes');
    RAISE EXCEPTION 'TEST 1 FAILED - duplicate slot was allowed';
EXCEPTION
    WHEN unique_violation OR exclusion_violation THEN
        RAISE NOTICE 'TEST 1 PASSED - exact duplicate slot rejected';
END $$;
ROLLBACK TO SAVEPOINT t1;

-- ---------------------------------------------------------------------
-- TEST 2: partial overlap, 10:15 to 10:45 against 10:00 to 10:30.
-- Different start time, so only the GiST exclusion constraint catches it.
-- ---------------------------------------------------------------------
SAVEPOINT t2;
DO $$
BEGIN
    INSERT INTO appointments (doctor_id, patient_id, starts_at, ends_at, status, hold_expires_at)
    VALUES ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
            'cccccccc-cccc-cccc-cccc-cccccccccccc',
            '2030-01-01 10:15:00+00', '2030-01-01 10:45:00+00', 'HELD', NOW() + INTERVAL '10 minutes');
    RAISE EXCEPTION 'TEST 2 FAILED - overlapping slot was allowed';
EXCEPTION
    WHEN exclusion_violation THEN
        RAISE NOTICE 'TEST 2 PASSED - partial overlap rejected';
END $$;
ROLLBACK TO SAVEPOINT t2;

-- ---------------------------------------------------------------------
-- TEST 3: back-to-back, 10:30 to 11:00. Must be ALLOWED.
-- tstzrange uses half-open bounds, so touching ranges do not overlap.
-- A constraint that rejected this would silently halve clinic capacity.
-- ---------------------------------------------------------------------
SAVEPOINT t3;
DO $$
BEGIN
    INSERT INTO appointments (doctor_id, patient_id, starts_at, ends_at, status)
    VALUES ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
            'cccccccc-cccc-cccc-cccc-cccccccccccc',
            '2030-01-01 10:30:00+00', '2030-01-01 11:00:00+00', 'CONFIRMED');
    RAISE NOTICE 'TEST 3 PASSED - back-to-back appointment allowed';
EXCEPTION
    WHEN OTHERS THEN
        RAISE EXCEPTION 'TEST 3 FAILED - back-to-back wrongly rejected: %', SQLERRM;
END $$;
ROLLBACK TO SAVEPOINT t3;

-- ---------------------------------------------------------------------
-- TEST 4: same patient, two different doctors, same time.
-- Should trip appt_patient_no_overlap.
-- ---------------------------------------------------------------------
SAVEPOINT t4;
DO $$
DECLARE
    other_doctor UUID := 'dddddddd-dddd-dddd-dddd-dddddddddddd';
BEGIN
    INSERT INTO users (id, email, password_hash, full_name, role)
    VALUES ('44444444-4444-4444-4444-444444444444', 'constraint-test-doc2@example.com',
            'x', 'Dr Second', 'DOCTOR');
    INSERT INTO doctor_profiles (id, user_id, specialisation, slot_duration_min)
    VALUES (other_doctor, '44444444-4444-4444-4444-444444444444', 'Dermatology', 30);

    INSERT INTO appointments (doctor_id, patient_id, starts_at, ends_at, status)
    VALUES (other_doctor, 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb',
            '2030-01-01 10:00:00+00', '2030-01-01 10:30:00+00', 'CONFIRMED');
    RAISE EXCEPTION 'TEST 4 FAILED - patient double-booked across doctors';
EXCEPTION
    WHEN exclusion_violation THEN
        RAISE NOTICE 'TEST 4 PASSED - patient double-booking rejected';
END $$;
ROLLBACK TO SAVEPOINT t4;

-- ---------------------------------------------------------------------
-- TEST 5: cancelling frees the slot.
-- The constraints are partial on (HELD, CONFIRMED), so a cancelled row must
-- stop blocking. Without this the slot would be dead for ever.
-- ---------------------------------------------------------------------
SAVEPOINT t5;
DO $$
BEGIN
    UPDATE appointments SET status = 'CANCELLED', cancellation_reason = 'PATIENT_REQUEST'
    WHERE starts_at = '2030-01-01 10:00:00+00';

    INSERT INTO appointments (doctor_id, patient_id, starts_at, ends_at, status)
    VALUES ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
            'cccccccc-cccc-cccc-cccc-cccccccccccc',
            '2030-01-01 10:00:00+00', '2030-01-01 10:30:00+00', 'CONFIRMED');
    RAISE NOTICE 'TEST 5 PASSED - cancelled appointment freed its slot';
EXCEPTION
    WHEN OTHERS THEN
        RAISE EXCEPTION 'TEST 5 FAILED - slot still blocked after cancellation: %', SQLERRM;
END $$;
ROLLBACK TO SAVEPOINT t5;

SELECT 'ALL CONSTRAINT TESTS COMPLETE' AS result;

-- Leave no trace.
ROLLBACK;
