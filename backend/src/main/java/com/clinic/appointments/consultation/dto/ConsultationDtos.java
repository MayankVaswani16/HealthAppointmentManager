package com.clinic.appointments.consultation.dto;

import com.clinic.appointments.consultation.Consultation;
import com.clinic.appointments.consultation.MedicationFrequency;
import com.clinic.appointments.consultation.PostVisitSummary;
import com.clinic.appointments.consultation.Prescription;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ConsultationDtos {

    private ConsultationDtos() {
    }

    /** What the doctor submits at the end of a visit. */
    public record RecordConsultationRequest(
            @NotBlank @Size(max = 8000, message = "Clinical notes must be under 8000 characters")
            String clinicalNotes,
            @Size(max = 500) String diagnosis,
            LocalDate followUpDate,
            @Valid List<PrescriptionRequest> prescriptions
    ) {}

    public record PrescriptionRequest(
            @NotBlank @Size(max = 200) String medicationName,
            @NotBlank @Size(max = 100) String dosage,
            @NotNull MedicationFrequency frequency,
            @Min(1) @Max(365) int durationDays,
            @Size(max = 500) String instructions
    ) {}

    public record PrescriptionView(
            UUID id,
            String medicationName,
            String dosage,
            MedicationFrequency frequency,
            String frequencyPlainEnglish,
            int durationDays,
            String instructions
    ) {
        public static PrescriptionView from(Prescription rx) {
            return new PrescriptionView(
                    rx.getId(), rx.getMedicationName(), rx.getDosage(),
                    rx.getFrequency(), rx.getFrequency().plainEnglish(),
                    rx.getDurationDays(), rx.getInstructions());
        }
    }

    /**
     * The doctor's view: clinical record plus operational facts about what the
     * system did as a result (reminders scheduled, summary generated or not).
     */
    public record ConsultationView(
            UUID id,
            UUID appointmentId,
            String patientName,
            String doctorName,
            Instant appointmentAt,
            String clinicalNotes,
            String diagnosis,
            LocalDate followUpDate,
            List<PrescriptionView> prescriptions,
            long remindersScheduled,
            boolean summaryGenerated,
            boolean summaryIsFallback,
            Instant recordedAt
    ) {
        public static ConsultationView of(Consultation c, PostVisitSummary summary,
                                          long remindersScheduled) {
            return new ConsultationView(
                    c.getId(),
                    c.getAppointment().getId(),
                    c.getAppointment().getPatient().getUser().getFullName(),
                    c.getAppointment().getDoctor().getUser().getFullName(),
                    c.getAppointment().getStartsAt(),
                    c.getClinicalNotes(),
                    c.getDiagnosis(),
                    c.getFollowUpDate(),
                    c.getPrescriptions().stream().map(PrescriptionView::from).toList(),
                    remindersScheduled,
                    summary != null && !summary.isFallback(),
                    summary != null && summary.isFallback(),
                    c.getCreatedAt());
        }
    }

    /**
     * The patient's view.
     *
     * Deliberately omits raw clinical notes when a generated summary exists —
     * the point of the post-visit summary is that the patient reads plain
     * language, not shorthand written for another clinician. When the model was
     * unavailable the notes are all there is, so they are shown with the
     * fallback flag set and the UI can caption them accordingly.
     */
    public record PatientVisitSummary(
            UUID appointmentId,
            String doctorName,
            String specialisation,
            Instant appointmentAt,
            String diagnosis,
            LocalDate followUpDate,

            boolean summaryAvailable,
            boolean isFallback,
            String summaryText,
            String medicationSchedule,
            List<String> followUpSteps,
            List<PrescriptionView> prescriptions
    ) {
        public static PatientVisitSummary of(Consultation c, PostVisitSummary summary) {
            boolean has = summary != null;
            return new PatientVisitSummary(
                    c.getAppointment().getId(),
                    c.getAppointment().getDoctor().getUser().getFullName(),
                    c.getAppointment().getDoctor().getSpecialisation(),
                    c.getAppointment().getStartsAt(),
                    c.getDiagnosis(),
                    c.getFollowUpDate(),
                    has && !summary.isFallback(),
                    has && summary.isFallback(),
                    has ? summary.getPatientFriendlyText() : c.getClinicalNotes(),
                    has ? summary.getMedicationSchedule() : c.prescriptionsAsText(),
                    has ? summary.getFollowUpSteps() : List.of(),
                    c.getPrescriptions().stream().map(PrescriptionView::from).toList());
        }
    }
}
