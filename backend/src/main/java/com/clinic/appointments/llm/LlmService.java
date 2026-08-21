package com.clinic.appointments.llm;

import com.clinic.appointments.config.AppProperties;
import com.clinic.appointments.llm.dto.LlmResults.PostVisitSummaryResult;
import com.clinic.appointments.llm.dto.LlmResults.PreVisitSummaryResult;
import com.clinic.appointments.llm.dto.LlmResults.UrgencyLevel;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Generates the two AI summaries the brief calls for, and — more importantly —
 * guarantees that neither can break the application.
 *
 * <h2>The degradation contract</h2>
 * These methods never throw. Every path returns a result; when the model is
 * unavailable that result is a deterministic fallback with {@code fallback=true}
 * and a stored reason. This is a deliberate design choice rather than defensive
 * habit:
 * <ul>
 *   <li>A booking must not fail because OpenAI is down.</li>
 *   <li>A doctor must still receive the patient's own words, unsummarised, so
 *       the consultation can go ahead.</li>
 *   <li>The absence of a summary must be <em>visible</em>, never silently
 *       rendered as a confident-looking one.</li>
 * </ul>
 *
 * <h2>Layers of protection</h2>
 * <ol>
 *   <li>Timeout on the HTTP client — a hung request cannot pin a thread.</li>
 *   <li>{@code @Retry} on transient failures only, with exponential backoff.</li>
 *   <li>{@code @CircuitBreaker} — after repeated failure the circuit opens and
 *       subsequent calls fail instantly rather than each waiting out a timeout.
 *       During a sustained outage this is the difference between degrading
 *       gracefully and queueing every request behind a 30-second wait.</li>
 *   <li>Fallback methods that convert any surviving exception into usable
 *       output.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmService {

    private static final String CIRCUIT = "llm";

    private final LlmClient client;
    private final AppProperties appProperties;

    // -----------------------------------------------------------------
    // Pre-visit
    // -----------------------------------------------------------------

    @Retry(name = CIRCUIT)
    @CircuitBreaker(name = CIRCUIT, fallbackMethod = "preVisitFallback")
    public PreVisitSummaryResult generatePreVisitSummary(String symptomContext) {
        JsonNode json = client.completeStructured(
                PromptTemplates.PRE_VISIT_SYSTEM,
                PromptTemplates.PRE_VISIT_USER.formatted(symptomContext),
                "pre_visit_summary",
                PromptTemplates.PRE_VISIT_SCHEMA);

        return PreVisitSummaryResult.generated(
                UrgencyLevel.valueOf(json.get("urgencyLevel").asText()),
                json.get("chiefComplaint").asText(),
                toStringList(json.get("suggestedQuestions")));
    }

    /**
     * Resilience4j fallback. The trailing Throwable is what marks it as such;
     * the signature must otherwise match the guarded method exactly.
     */
    @SuppressWarnings("unused")
    private PreVisitSummaryResult preVisitFallback(String symptomContext, Throwable cause) {
        logDegradation("pre-visit", cause);
        return PreVisitSummaryResult.unavailable(symptomContext, describe(cause));
    }

    // -----------------------------------------------------------------
    // Post-visit
    // -----------------------------------------------------------------

    @Retry(name = CIRCUIT)
    @CircuitBreaker(name = CIRCUIT, fallbackMethod = "postVisitFallback")
    public PostVisitSummaryResult generatePostVisitSummary(String diagnosis,
                                                           String clinicalNotes,
                                                           String medicationList,
                                                           String followUpDate) {
        JsonNode json = client.completeStructured(
                PromptTemplates.POST_VISIT_SYSTEM,
                PromptTemplates.POST_VISIT_USER.formatted(
                        blankToPlaceholder(diagnosis, "not recorded"),
                        clinicalNotes,
                        blankToPlaceholder(medicationList, "none prescribed"),
                        blankToPlaceholder(followUpDate, "none scheduled")),
                "post_visit_summary",
                PromptTemplates.POST_VISIT_SCHEMA);

        return PostVisitSummaryResult.generated(
                json.get("patientFriendlyText").asText(),
                json.get("medicationSchedule").asText(),
                toStringList(json.get("followUpSteps")));
    }

    @SuppressWarnings("unused")
    private PostVisitSummaryResult postVisitFallback(String diagnosis, String clinicalNotes,
                                                     String medicationList, String followUpDate,
                                                     Throwable cause) {
        logDegradation("post-visit", cause);
        // Falls back to the doctor's own notes verbatim. Less friendly than a
        // generated summary, but accurate and attributable — which for clinical
        // content beats a fluent guess.
        return PostVisitSummaryResult.unavailable(
                clinicalNotes,
                blankToPlaceholder(medicationList, "No medication was prescribed."),
                describe(cause));
    }

    // -----------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------

    public boolean isConfigured() {
        return appProperties.llm().isUsable();
    }

    private void logDegradation(String kind, Throwable cause) {
        if (cause instanceof LlmPermanentException) {
            // Misconfiguration: shout, because no amount of waiting fixes it.
            log.error("{} summary permanently unavailable: {}", kind, cause.getMessage());
        } else {
            log.warn("{} summary degraded to fallback: {}", kind, cause.getMessage());
        }
    }

    private String describe(Throwable cause) {
        String message = cause.getMessage();
        if (message == null) {
            return cause.getClass().getSimpleName();
        }
        return message.length() > 250 ? message.substring(0, 247) + "..." : message;
    }

    private List<String> toStringList(JsonNode array) {
        List<String> values = new ArrayList<>();
        if (array != null && array.isArray()) {
            array.forEach(node -> values.add(node.asText()));
        }
        return values;
    }

    private String blankToPlaceholder(String value, String placeholder) {
        return (value == null || value.isBlank()) ? placeholder : value;
    }
}
