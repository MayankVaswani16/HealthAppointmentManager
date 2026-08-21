package com.clinic.appointments.llm.dto;

import java.util.List;

/** Parsed, validated shapes returned by the model. */
public final class LlmResults {

    private LlmResults() {
    }

    public enum UrgencyLevel { LOW, MEDIUM, HIGH }

    /**
     * A pre-visit triage summary.
     *
     * {@code fallback} distinguishes a real model answer from the deterministic
     * stand-in produced when the model was unavailable. It is persisted and
     * surfaced in the UI, because a doctor reading an urgency level deserves to
     * know whether anything actually assessed it.
     */
    public record PreVisitSummaryResult(
            UrgencyLevel urgencyLevel,
            String chiefComplaint,
            List<String> suggestedQuestions,
            boolean fallback,
            String failureReason
    ) {
        public static PreVisitSummaryResult generated(UrgencyLevel urgency, String complaint,
                                                      List<String> questions) {
            return new PreVisitSummaryResult(urgency, complaint, questions, false, null);
        }

        /**
         * The degraded path. Urgency is deliberately null rather than guessed:
         * an unassessed triage level shown as LOW would be actively dangerous,
         * so the UI must render "not assessed" instead.
         */
        public static PreVisitSummaryResult unavailable(String rawSymptoms, String reason) {
            return new PreVisitSummaryResult(
                    null,
                    rawSymptoms,
                    List.of("What are your main symptoms and when did they start?",
                            "Has anything made them better or worse?",
                            "Are you taking any medication or do you have any known conditions?"),
                    true,
                    reason);
        }
    }

    public record PostVisitSummaryResult(
            String patientFriendlyText,
            String medicationSchedule,
            List<String> followUpSteps,
            boolean fallback,
            String failureReason
    ) {
        public static PostVisitSummaryResult generated(String text, String schedule,
                                                       List<String> steps) {
            return new PostVisitSummaryResult(text, schedule, steps, false, null);
        }

        public static PostVisitSummaryResult unavailable(String clinicalNotes,
                                                         String medicationSchedule,
                                                         String reason) {
            return new PostVisitSummaryResult(
                    clinicalNotes,
                    medicationSchedule,
                    List.of("Contact the clinic if you have questions about these notes."),
                    true,
                    reason);
        }
    }
}
