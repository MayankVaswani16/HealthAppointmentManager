package com.clinic.appointments.appointment;

import java.util.UUID;

/**
 * Published when a hold becomes a real booking.
 *
 * Consumed after commit to kick off pre-visit summary generation. Going through
 * an event rather than calling the model inline keeps a slow or unavailable LLM
 * out of the booking transaction entirely: by the time this fires, the
 * appointment is already durably confirmed and the patient already has their
 * response.
 */
public record AppointmentConfirmedEvent(UUID appointmentId, UUID symptomSubmissionId) {
}
