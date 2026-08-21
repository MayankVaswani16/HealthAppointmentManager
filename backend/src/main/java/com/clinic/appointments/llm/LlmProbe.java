package com.clinic.appointments.llm;

import com.clinic.appointments.config.AppProperties;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * A cheap liveness check against the configured model provider.
 *
 * <p>Exists because "is the LLM actually working right now?" is otherwise only
 * answerable by booking an appointment and inspecting the resulting summary —
 * which is a slow and destructive way to find out that a key expired.
 *
 * <p>Deliberately <b>not</b> an Actuator health indicator. Wiring this into
 * {@code /actuator/health} would bill a model call on every probe from a load
 * balancer, and would let a provider outage mark the whole service DOWN when
 * the application is in fact working exactly as designed — degrading. It is an
 * on-demand admin diagnostic instead.
 *
 * <p>It also bypasses the circuit breaker on purpose: the point is to see the
 * real current state of the provider, not a cached "open circuit" verdict.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LlmProbe {

    private final LlmClient client;
    private final AppProperties appProperties;
    private final CircuitBreakerRegistry circuitBreakerRegistry;

    private static final String PROBE_SCHEMA = """
            {
              "type": "object",
              "properties": { "status": { "type": "string" } },
              "required": ["status"],
              "additionalProperties": false
            }
            """;

    public LlmProbeResult probe() {
        AppProperties.Llm config = appProperties.llm();
        String circuitState = circuitBreakerRegistry.circuitBreaker("llm").getState().name();

        if (!config.isUsable()) {
            return new LlmProbeResult(false, false, config.model(), config.baseUrl(),
                    null, "No API key configured (CLINIC_OPENAI_API_KEY is blank)",
                    circuitState, "Summaries will fall back to raw patient input");
        }

        long started = System.nanoTime();
        try {
            // Smallest possible structured call: proves auth, model name, and
            // strict-schema support all at once.
            client.completeStructured(
                    "You are a health check. Reply with status OK.",
                    "Report your status.",
                    "probe",
                    PROBE_SCHEMA);

            long millis = (System.nanoTime() - started) / 1_000_000;
            return new LlmProbeResult(true, true, config.model(), config.baseUrl(),
                    millis, null, circuitState, "Live summaries are working");

        } catch (Exception ex) {
            long millis = (System.nanoTime() - started) / 1_000_000;
            String hint = hintFor(ex);
            log.warn("LLM probe failed: {}", ex.getMessage());
            return new LlmProbeResult(true, false, config.model(), config.baseUrl(),
                    millis, ex.getMessage(), circuitState, hint);
        }
    }

    /**
     * Turns a raw provider error into something actionable, because the most
     * likely cause of a sudden failure is a credential that stopped working.
     */
    private String hintFor(Exception ex) {
        String message = ex.getMessage() == null ? "" : ex.getMessage();
        if (message.contains("401") || message.contains("403")) {
            return "The API key was rejected. It may have expired or been revoked - issue a new one.";
        }
        if (message.contains("404")) {
            return "Model or endpoint not found. Check CLINIC_LLM_MODEL and CLINIC_LLM_BASE_URL.";
        }
        if (message.contains("429")) {
            return "Rate limited by the provider. Summaries will retry and then fall back.";
        }
        if (message.contains("could not complete")) {
            return "Network problem reaching the provider. Check connectivity.";
        }
        return "Summaries will degrade to raw patient input until this is resolved.";
    }

    public record LlmProbeResult(
            boolean configured,
            boolean reachable,
            String model,
            String baseUrl,
            Long latencyMs,
            String error,
            String circuitBreakerState,
            String impact
    ) {}
}
