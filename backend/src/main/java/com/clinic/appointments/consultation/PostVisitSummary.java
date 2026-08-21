package com.clinic.appointments.consultation;

import com.clinic.appointments.llm.PromptTemplates;
import com.clinic.appointments.llm.dto.LlmResults.PostVisitSummaryResult;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * The consultation rewritten for the patient.
 *
 * <p>Mirrors {@link com.clinic.appointments.llm.PreVisitSummary}: same
 * provenance fields, same explicit fallback flag. When the model is unavailable
 * this holds the doctor's own notes verbatim rather than nothing — less
 * approachable, but accurate and attributable, which for clinical content beats
 * a fluent guess every time.
 */
@Getter
@Entity
@Table(name = "post_visit_summaries")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PostVisitSummary {

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "consultation_id", nullable = false, unique = true)
    private Consultation consultation;

    @Column(name = "patient_friendly_text")
    private String patientFriendlyText;

    @Column(name = "medication_schedule")
    private String medicationSchedule;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "follow_up_steps", nullable = false)
    private List<String> followUpSteps = List.of();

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

    public static PostVisitSummary from(Consultation consultation,
                                        PostVisitSummaryResult result,
                                        String modelUsed) {
        PostVisitSummary summary = new PostVisitSummary();
        summary.consultation = consultation;
        summary.patientFriendlyText = result.patientFriendlyText();
        summary.medicationSchedule = result.medicationSchedule();
        summary.followUpSteps = result.followUpSteps();
        summary.fallback = result.fallback();
        summary.failureReason = result.failureReason();
        summary.modelUsed = result.fallback() ? null : modelUsed;
        summary.promptVersion = result.fallback() ? null : PromptTemplates.VERSION;
        summary.generatedAt = Instant.now();
        return summary;
    }
}
