package com.clinic.appointments.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

/**
 * Typed view over the app.* block in application.yml.
 *
 * Binding failures surface at startup rather than at first use, so a missing
 * secret is a boot failure instead of a 500 three hours into a demo.
 */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String baseUrl,
        String frontendUrl,
        List<String> corsAllowedOrigins,
        // IANA zone the clinic operates in. Working hours are stored as local
        // wall-clock times; this is what turns them into absolute instants.
        String clinicTimezone,
        Security security,
        Booking booking,
        Llm llm,
        Google google,
        Notifications notifications,
        Scheduling scheduling
) {

    public record Security(
            @NotBlank String jwtSecret,
            Duration accessTokenTtl,
            Duration refreshTokenTtl,
            @NotBlank String encryptionKey
    ) {}

    public record Booking(
            Duration holdDuration,
            int maxAdvanceDays,
            Duration minNotice
    ) {}

    public record Llm(
            boolean enabled,
            String baseUrl,
            String apiKey,
            String model,
            Duration timeout,
            int maxOutputTokens,
            double temperature
    ) {
        /** The model is only usable when a key was actually supplied. */
        public boolean isUsable() {
            return enabled && apiKey != null && !apiKey.isBlank();
        }
    }

    public record Google(
            boolean enabled,
            String clientId,
            String clientSecret,
            String redirectUri
    ) {
        public boolean isUsable() {
            return enabled && clientId != null && !clientId.isBlank();
        }
    }

    public record Notifications(
            String fromAddress,
            String fromName,
            int maxAttempts,
            List<Duration> backoff
    ) {
        /**
         * Backoff for the given attempt number, clamped to the last configured
         * step so an out-of-range attempt cannot blow up the dispatcher.
         */
        public Duration backoffFor(int attemptNumber) {
            if (backoff == null || backoff.isEmpty()) {
                return Duration.ofMinutes(5);
            }
            int index = Math.max(0, Math.min(attemptNumber - 1, backoff.size() - 1));
            return backoff.get(index);
        }
    }

    public record Scheduling(
            long outboxPollMs,
            int outboxBatchSize,
            long holdSweepMs,
            long reminderPollMs,
            Duration appointmentReminderLead
    ) {}
}
