package com.clinic.appointments.symptom;

import com.clinic.appointments.appointment.Appointment;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * What the patient reported before the visit, in their own words.
 *
 * This is the raw clinical input and is never overwritten by the LLM output —
 * the generated summary lives in its own table. If the model is unavailable, or
 * later turns out to have summarised badly, the doctor can still read exactly
 * what the patient wrote.
 */
@Getter
@Entity
@Table(name = "symptom_submissions")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SymptomSubmission {

    public enum Severity { MILD, MODERATE, SEVERE }

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "appointment_id", nullable = false, unique = true)
    private Appointment appointment;

    @Column(name = "raw_symptoms", nullable = false)
    private String rawSymptoms;

    @Column(name = "duration_days")
    private Integer durationDays;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity")
    private Severity severity;

    @Column(name = "existing_conditions")
    private String existingConditions;

    @Column(name = "current_medications")
    private String currentMedications;

    @Column(name = "allergies")
    private String allergies;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt;

    public static SymptomSubmission create(Appointment appointment, String rawSymptoms,
                                           Integer durationDays, Severity severity,
                                           String existingConditions, String currentMedications,
                                           String allergies) {
        SymptomSubmission submission = new SymptomSubmission();
        submission.appointment = appointment;
        submission.rawSymptoms = rawSymptoms;
        submission.durationDays = durationDays;
        submission.severity = severity;
        submission.existingConditions = existingConditions;
        submission.currentMedications = currentMedications;
        submission.allergies = allergies;
        submission.submittedAt = Instant.now();
        return submission;
    }

    /** Flattens the submission into the block of text the model is asked to triage. */
    public String toPromptContext() {
        StringBuilder sb = new StringBuilder();
        sb.append("Symptoms: ").append(rawSymptoms);
        if (durationDays != null) {
            sb.append("\nDuration: ").append(durationDays).append(" day(s)");
        }
        if (severity != null) {
            sb.append("\nPatient-reported severity: ").append(severity.name().toLowerCase());
        }
        appendIfPresent(sb, "Existing conditions", existingConditions);
        appendIfPresent(sb, "Current medications", currentMedications);
        appendIfPresent(sb, "Allergies", allergies);
        return sb.toString();
    }

    private void appendIfPresent(StringBuilder sb, String label, String value) {
        if (value != null && !value.isBlank()) {
            sb.append("\n").append(label).append(": ").append(value);
        }
    }
}
