-- =====================================================================
-- V1: Core schema for the Healthcare Appointment and Follow-up Manager.
--
-- Conventions:
--   * UUID primary keys (opaque in URLs, safe to generate client-side).
--   * TIMESTAMPTZ for every instant. Clinic-local wall-clock time is a
--     presentation concern; storage is always absolute.
--   * Enum-like columns are VARCHAR + CHECK rather than native PG enums, so
--     adding a value is a plain migration instead of an ALTER TYPE dance.
--   * version columns back JPA optimistic locking.
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ---------------------------------------------------------------------
-- Identity
-- ---------------------------------------------------------------------
CREATE TABLE users (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email          VARCHAR(255) NOT NULL,
    password_hash  VARCHAR(255) NOT NULL,
    full_name      VARCHAR(150) NOT NULL,
    phone          VARCHAR(20),
    role           VARCHAR(20)  NOT NULL,
    enabled        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    version        BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT users_role_check CHECK (role IN ('PATIENT', 'DOCTOR', 'ADMIN'))
);

-- Case-insensitive uniqueness: one address cannot register twice under
-- different capitalisation.
CREATE UNIQUE INDEX uq_users_email ON users (LOWER(email));

CREATE TABLE refresh_tokens (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash  VARCHAR(64) NOT NULL UNIQUE,
    expires_at  TIMESTAMPTZ NOT NULL,
    revoked_at  TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_refresh_tokens_user ON refresh_tokens (user_id);

CREATE TABLE patient_profiles (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        UUID NOT NULL UNIQUE REFERENCES users (id) ON DELETE CASCADE,
    date_of_birth  DATE,
    gender         VARCHAR(20),
    blood_group    VARCHAR(5),
    CONSTRAINT patient_gender_check
        CHECK (gender IS NULL OR gender IN ('MALE', 'FEMALE', 'OTHER', 'UNDISCLOSED'))
);

CREATE TABLE doctor_profiles (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id            UUID           NOT NULL UNIQUE REFERENCES users (id) ON DELETE CASCADE,
    specialisation     VARCHAR(100)   NOT NULL,
    qualification      VARCHAR(150),
    bio                TEXT,
    consultation_fee   NUMERIC(10, 2) NOT NULL DEFAULT 0,
    -- Slot geometry. slot_duration_min is the appointment itself; buffer_min is
    -- turnaround padding that the next slot may not start inside.
    slot_duration_min  INTEGER        NOT NULL DEFAULT 30,
    buffer_min         INTEGER        NOT NULL DEFAULT 0,
    active             BOOLEAN        NOT NULL DEFAULT TRUE,
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    version            BIGINT         NOT NULL DEFAULT 0,
    CONSTRAINT doctor_slot_duration_check CHECK (slot_duration_min BETWEEN 5 AND 240),
    CONSTRAINT doctor_buffer_check        CHECK (buffer_min BETWEEN 0 AND 120)
);

CREATE INDEX idx_doctor_specialisation ON doctor_profiles (LOWER(specialisation));

-- Recurring weekly template. Availability is derived from this at read time and
-- never stored as pre-generated slot rows, which would need regenerating on
-- every working-hours edit.
CREATE TABLE doctor_working_hours (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    doctor_id   UUID    NOT NULL REFERENCES doctor_profiles (id) ON DELETE CASCADE,
    day_of_week INTEGER NOT NULL,   -- ISO-8601: 1 = Monday .. 7 = Sunday
    start_time  TIME    NOT NULL,
    end_time    TIME    NOT NULL,
    CONSTRAINT wh_day_check   CHECK (day_of_week BETWEEN 1 AND 7),
    CONSTRAINT wh_range_check CHECK (end_time > start_time),
    CONSTRAINT uq_wh_slot UNIQUE (doctor_id, day_of_week, start_time)
);

CREATE INDEX idx_wh_doctor_day ON doctor_working_hours (doctor_id, day_of_week);

-- Exceptions that punch holes in the recurring template.
CREATE TABLE doctor_leaves (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    doctor_id   UUID NOT NULL REFERENCES doctor_profiles (id) ON DELETE CASCADE,
    leave_date  DATE NOT NULL,
    reason      VARCHAR(255),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_leave UNIQUE (doctor_id, leave_date)
);

CREATE INDEX idx_leaves_doctor_date ON doctor_leaves (doctor_id, leave_date);

-- ---------------------------------------------------------------------
-- Appointments
-- ---------------------------------------------------------------------
CREATE TABLE appointments (
    id                       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    doctor_id                UUID        NOT NULL REFERENCES doctor_profiles (id) ON DELETE RESTRICT,
    patient_id               UUID        NOT NULL REFERENCES patient_profiles (id) ON DELETE RESTRICT,
    starts_at                TIMESTAMPTZ NOT NULL,
    ends_at                  TIMESTAMPTZ NOT NULL,
    status                   VARCHAR(20) NOT NULL,
    -- Set only while status = HELD. A hold occupies the slot (and therefore the
    -- unique index below) so nobody else can take it while the patient fills in
    -- the symptom form, but it self-expires if the patient abandons the flow.
    hold_expires_at          TIMESTAMPTZ,
    reason_for_visit         VARCHAR(500),
    cancellation_reason      VARCHAR(30),
    cancellation_note        VARCHAR(500),
    cancelled_at             TIMESTAMPTZ,
    rescheduled_from_id      UUID REFERENCES appointments (id) ON DELETE SET NULL,
    google_event_id_patient  VARCHAR(255),
    google_event_id_doctor   VARCHAR(255),
    created_at               TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at               TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version                  BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT appt_status_check CHECK (
        status IN ('HELD', 'CONFIRMED', 'COMPLETED', 'CANCELLED', 'NO_SHOW')),
    CONSTRAINT appt_cancel_reason_check CHECK (
        cancellation_reason IS NULL OR cancellation_reason IN (
            'PATIENT_REQUEST', 'DOCTOR_LEAVE', 'HOLD_EXPIRED', 'RESCHEDULED', 'ADMIN_ACTION')),
    CONSTRAINT appt_range_check CHECK (ends_at > starts_at),
    -- A hold with no expiry would never be swept up and would occupy the slot
    -- forever, so the database refuses to store one.
    CONSTRAINT appt_hold_expiry_check CHECK (
        status <> 'HELD' OR hold_expires_at IS NOT NULL)
);

CREATE INDEX idx_appt_doctor_time  ON appointments (doctor_id, starts_at);
CREATE INDEX idx_appt_patient_time ON appointments (patient_id, starts_at DESC);

-- Lets the hold-expiry sweeper find its work without scanning the table.
CREATE INDEX idx_appt_hold_expiry  ON appointments (hold_expires_at) WHERE status = 'HELD';

-- Same, for the 24-hour appointment reminder scan.
CREATE INDEX idx_appt_upcoming     ON appointments (starts_at) WHERE status = 'CONFIRMED';

-- ---------------------------------------------------------------------
-- Pre-visit: symptoms in, AI triage summary out
-- ---------------------------------------------------------------------
CREATE TABLE symptom_submissions (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    appointment_id       UUID    NOT NULL UNIQUE REFERENCES appointments (id) ON DELETE CASCADE,
    raw_symptoms         TEXT    NOT NULL,
    duration_days        INTEGER,
    severity             VARCHAR(20),
    existing_conditions  TEXT,
    current_medications  TEXT,
    allergies            TEXT,
    submitted_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT symptom_severity_check CHECK (
        severity IS NULL OR severity IN ('MILD', 'MODERATE', 'SEVERE'))
);

CREATE TABLE pre_visit_summaries (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    appointment_id      UUID  NOT NULL UNIQUE REFERENCES appointments (id) ON DELETE CASCADE,
    -- NULL urgency means the model was unavailable and this row is a fallback:
    -- the doctor still gets the raw symptoms, just without triage.
    urgency_level       VARCHAR(10),
    chief_complaint     TEXT,
    suggested_questions JSONB NOT NULL DEFAULT '[]'::jsonb,
    -- Provenance. In a clinical context, which model and which prompt revision
    -- produced a piece of text needs an answer after the fact.
    model_used          VARCHAR(80),
    prompt_version      VARCHAR(20),
    is_fallback         BOOLEAN     NOT NULL DEFAULT FALSE,
    failure_reason      VARCHAR(255),
    generated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT previsit_urgency_check CHECK (
        urgency_level IS NULL OR urgency_level IN ('LOW', 'MEDIUM', 'HIGH'))
);

-- ---------------------------------------------------------------------
-- Post-visit: clinical notes in, patient-friendly summary and reminders out
-- ---------------------------------------------------------------------
CREATE TABLE consultations (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    appointment_id  UUID NOT NULL UNIQUE REFERENCES appointments (id) ON DELETE CASCADE,
    clinical_notes  TEXT NOT NULL,
    diagnosis       VARCHAR(500),
    follow_up_date  DATE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version         BIGINT      NOT NULL DEFAULT 0
);

CREATE TABLE prescriptions (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    consultation_id  UUID         NOT NULL REFERENCES consultations (id) ON DELETE CASCADE,
    medication_name  VARCHAR(200) NOT NULL,
    dosage           VARCHAR(100) NOT NULL,
    frequency        VARCHAR(30)  NOT NULL,
    duration_days    INTEGER      NOT NULL,
    instructions     VARCHAR(500),
    CONSTRAINT rx_frequency_check CHECK (frequency IN (
        'ONCE_DAILY', 'TWICE_DAILY', 'THRICE_DAILY', 'FOUR_TIMES_DAILY',
        'EVERY_6_HOURS', 'EVERY_8_HOURS', 'AS_NEEDED')),
    CONSTRAINT rx_duration_check CHECK (duration_days BETWEEN 1 AND 365)
);

CREATE INDEX idx_rx_consultation ON prescriptions (consultation_id);

CREATE TABLE post_visit_summaries (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    consultation_id       UUID  NOT NULL UNIQUE REFERENCES consultations (id) ON DELETE CASCADE,
    patient_friendly_text TEXT,
    medication_schedule   TEXT,
    follow_up_steps       JSONB NOT NULL DEFAULT '[]'::jsonb,
    model_used            VARCHAR(80),
    prompt_version        VARCHAR(20),
    is_fallback           BOOLEAN     NOT NULL DEFAULT FALSE,
    failure_reason        VARCHAR(255),
    generated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- One row per dose-reminder occurrence, materialised when the prescription is
-- written so the dispatcher only ever polls a cheap indexed range.
CREATE TABLE medication_reminders (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    prescription_id  UUID        NOT NULL REFERENCES prescriptions (id) ON DELETE CASCADE,
    patient_id       UUID        NOT NULL REFERENCES patient_profiles (id) ON DELETE CASCADE,
    scheduled_at     TIMESTAMPTZ NOT NULL,
    status           VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    dispatched_at    TIMESTAMPTZ,
    CONSTRAINT med_reminder_status_check CHECK (status IN ('PENDING', 'DISPATCHED', 'CANCELLED')),
    CONSTRAINT uq_med_reminder UNIQUE (prescription_id, scheduled_at)
);

CREATE INDEX idx_med_reminder_due ON medication_reminders (scheduled_at) WHERE status = 'PENDING';

-- ---------------------------------------------------------------------
-- Transactional outbox: the durability backbone for every side effect
--
-- Nothing in this system calls an external service inside a business
-- transaction. Bookings write an appointment row and an outbox row atomically;
-- a background dispatcher does the talking to SMTP and Google afterwards.
-- ---------------------------------------------------------------------
CREATE TABLE notification_outbox (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    channel          VARCHAR(20)  NOT NULL,
    template_key     VARCHAR(60)  NOT NULL,
    recipient        VARCHAR(255) NOT NULL,
    subject          VARCHAR(255),
    payload          JSONB        NOT NULL DEFAULT '{}'::jsonb,
    status           VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    attempts         INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    last_error       VARCHAR(1000),
    -- Keeps at-least-once delivery from becoming at-least-twice when a worker
    -- dies between sending and recording the send.
    idempotency_key  VARCHAR(200) NOT NULL UNIQUE,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    dispatched_at    TIMESTAMPTZ,
    CONSTRAINT outbox_channel_check CHECK (channel IN ('EMAIL', 'CALENDAR')),
    CONSTRAINT outbox_status_check  CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'DEAD'))
);

-- The dispatcher hot path: pending work that is due, oldest first.
CREATE INDEX idx_outbox_dispatchable
    ON notification_outbox (next_attempt_at)
    WHERE status = 'PENDING';

-- ---------------------------------------------------------------------
-- Google Calendar linkage (OAuth 2.0 authorization-code flow)
-- ---------------------------------------------------------------------
CREATE TABLE calendar_connections (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id               UUID NOT NULL UNIQUE REFERENCES users (id) ON DELETE CASCADE,
    -- AES-GCM ciphertext. The raw refresh token is never persisted.
    refresh_token_enc     TEXT         NOT NULL,
    google_calendar_id    VARCHAR(255) NOT NULL DEFAULT 'primary',
    google_account_email  VARCHAR(255),
    connected_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    last_sync_at          TIMESTAMPTZ,
    version               BIGINT       NOT NULL DEFAULT 0
);
