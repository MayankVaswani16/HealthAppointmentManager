package com.clinic.appointments.consultation;

import java.util.UUID;

/**
 * Published after a doctor records a consultation.
 *
 * Consumed after commit to generate the patient-friendly summary. Same reasoning
 * as the pre-visit path: the doctor should not wait several seconds on a model
 * call before their save returns, and a model outage must not prevent clinical
 * notes being recorded.
 */
public record ConsultationRecordedEvent(UUID consultationId, UUID appointmentId) {
}
