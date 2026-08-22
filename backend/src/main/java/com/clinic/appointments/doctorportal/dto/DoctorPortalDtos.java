package com.clinic.appointments.doctorportal.dto;

import com.clinic.appointments.appointment.Appointment;
import com.clinic.appointments.appointment.AppointmentStatus;
import com.clinic.appointments.llm.PreVisitSummary;
import com.clinic.appointments.llm.dto.LlmResults.UrgencyLevel;
import com.clinic.appointments.symptom.SymptomSubmission;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class DoctorPortalDtos {

    private DoctorPortalDtos() {
    }

    /**
     * One row in the doctor's day view.
     *
     * Carries the urgency so the schedule can be triaged at a glance, and
     * {@code summaryAvailable} so a missing AI summary is visible as a state
     * rather than an empty-looking field.
     */
    public record ScheduleEntry(
            UUID appointmentId,
            Instant startsAt,
            Instant endsAt,
            AppointmentStatus status,
            String patientName,
            String reasonForVisit,
            UrgencyLevel urgencyLevel,
            boolean summaryAvailable,
            boolean summaryIsFallback
    ) {}

    /**
     * The pre-visit briefing.
     *
     * The patient's own words are always present. The AI section may be a
     * fallback, and the flags say so explicitly — a clinician should never have
     * to guess whether an urgency level was actually assessed.
     */
    public record PreVisitBriefing(
            UUID appointmentId,
            Instant startsAt,
            String patientName,
            String reasonForVisit,

            // Raw patient input, never generated
            String reportedSymptoms,
            Integer durationDays,
            SymptomSubmission.Severity reportedSeverity,
            String existingConditions,
            String currentMedications,
            String allergies,

            // Generated section
            boolean aiSummaryAvailable,
            boolean aiSummaryIsFallback,
            String aiUnavailableReason,
            UrgencyLevel urgencyLevel,
            String chiefComplaint,
            List<String> suggestedQuestions,
            String modelUsed,
            String promptVersion,
            Instant summaryGeneratedAt
    ) {

        public static PreVisitBriefing of(Appointment appointment,
                                          SymptomSubmission symptoms,
                                          PreVisitSummary summary) {
            boolean hasSummary = summary != null;
            return new PreVisitBriefing(
                    appointment.getId(),
                    appointment.getStartsAt(),
                    appointment.getPatient().getUser().getFullName(),
                    appointment.getReasonForVisit(),

                    symptoms == null ? null : symptoms.getRawSymptoms(),
                    symptoms == null ? null : symptoms.getDurationDays(),
                    symptoms == null ? null : symptoms.getSeverity(),
                    symptoms == null ? null : symptoms.getExistingConditions(),
                    symptoms == null ? null : symptoms.getCurrentMedications(),
                    symptoms == null ? null : symptoms.getAllergies(),

                    hasSummary && !summary.isFallback(),
                    hasSummary && summary.isFallback(),
                    hasSummary ? summary.getFailureReason() : "Summary has not been generated yet",
                    hasSummary ? summary.getUrgencyLevel() : null,
                    hasSummary ? summary.getChiefComplaint() : null,
                    hasSummary ? summary.getSuggestedQuestions() : List.of(),
                    hasSummary ? summary.getModelUsed() : null,
                    hasSummary ? summary.getPromptVersion() : null,
                    hasSummary ? summary.getGeneratedAt() : null);
        }
    }

    /**
     * What marking a date as leave would cost, before it is done.
     *
     * <p>Returned by the preview route so the confirmation can name a number
     * rather than warning vaguely that "appointments may be cancelled".
     */
    public record LeaveImpact(
            LocalDate date,
            int appointmentsToCancel
    ) {}

    /** A day the doctor has already booked off. */
    public record LeaveEntry(
            UUID id,
            LocalDate date,
            String reason
    ) {}
}
