package com.clinic.appointments.llm;

import com.clinic.appointments.appointment.Appointment;
import com.clinic.appointments.llm.dto.LlmResults.PreVisitSummaryResult;
import com.clinic.appointments.llm.dto.LlmResults.UrgencyLevel;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The AI triage summary a doctor sees before the visit.
 *
 * Stored separately from {@link com.clinic.appointments.symptom.SymptomSubmission}
 * rather than as fields on it, for three reasons: the raw patient input is never
 * overwritten by generated text, the summary can be regenerated without touching
 * clinical source data, and a missing summary is representable (the symptom row
 * exists on its own) instead of requiring nullable columns everywhere.
 */
@Getter
@Entity
@Table(name = "pre_visit_summaries")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PreVisitSummary {

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "appointment_id", nullable = false, unique = true)
    private Appointment appointment;

    /**
     * Null when the model was unavailable.
     *
     * Deliberately not defaulted to LOW: an unassessed patient displayed as low
     * urgency is worse than one displayed as unassessed, so the absence has to
     * survive all the way to the doctor's screen.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "urgency_level")
    private UrgencyLevel urgencyLevel;

    @Column(name = "chief_complaint")
    private String chiefComplaint;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "suggested_questions", nullable = false)
    private List<String> suggestedQuestions = List.of();

    @Column(name = "model_used")
    private String modelUsed;

    @Column(name = "prompt_version")
    private String promptVersion;

    @Column(name = "is_fallback", nullable = false)
    private boolean fallback;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    public static PreVisitSummary from(Appointment appointment,
                                       PreVisitSummaryResult result,
                                       String modelUsed) {
        PreVisitSummary summary = new PreVisitSummary();
        summary.appointment = appointment;
        summary.urgencyLevel = result.urgencyLevel();
        summary.chiefComplaint = result.chiefComplaint();
        summary.suggestedQuestions = result.suggestedQuestions();
        summary.fallback = result.fallback();
        summary.failureReason = result.failureReason();
        // Provenance is only meaningful for real generations.
        summary.modelUsed = result.fallback() ? null : modelUsed;
        summary.promptVersion = result.fallback() ? null : PromptTemplates.VERSION;
        summary.generatedAt = Instant.now();
        return summary;
    }
}
