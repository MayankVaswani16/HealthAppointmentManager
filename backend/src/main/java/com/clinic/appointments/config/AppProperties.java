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
        Scheduling scheduling,
        Seed seed
) {

    /**
     * Normalises the two URL properties as they are bound.
     *
     * <p>Deployment platforms often expose a service's address as {@code host:port}
     * with no scheme — Render's {@code hostport} blueprint property does exactly
     * that. Fed to {@code UriComponentsBuilder}, {@code city-clinic:443} parses the
     * hostname as a <em>protocol</em>, and every link built from it comes out as
     * {@code city-clinic://…}: unopenable in a browser, and silently wrong in both
     * the OAuth redirect and outgoing email.
     *
     * <p>Normalising here rather than at each call site means the value is correct
     * for every consumer, present and future.
     */
    public AppProperties {
        baseUrl = normaliseUrl(baseUrl);
        frontendUrl = normaliseUrl(frontendUrl);
    }

    private static String normaliseUrl(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        String trimmed = value.trim();

        // Already absolute: leave the scheme alone, only drop a trailing slash so
        // path concatenation cannot produce a double slash.
        if (trimmed.contains("://")) {
            return trimmed.replaceAll("/+$", "");
        }

        // Scheme-less. ":443" is the platform naming the TLS port; as https that is
        // the default, and leaving it in produces a needlessly ugly URL.
        String host = trimmed.replaceAll(":443$", "");
        return "https://" + host.replaceAll("/+$", "");
    }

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

    /**
     * Demo data settings.
     *
     * <p>{@code emailBase} exists because the seeded accounts otherwise use
     * {@code @clinic.local}, which no mail provider will deliver to. Set it to an
     * address you control and the seeder derives plus-addressed variants
     * ({@code you+dr.mehta@gmail.com}), so notifications to seeded doctors actually
     * arrive. Left blank, the original {@code @clinic.local} addresses are used.
     */
    public record Seed(
            boolean enabled,
            String emailBase
    ) {
        /** The address a seeded account with this local part should use. */
        public String address(String localPart) {
            if (emailBase == null || emailBase.isBlank()) {
                return localPart + "@clinic.local";
            }
            int at = emailBase.indexOf('@');
            if (at < 1 || at == emailBase.length() - 1) {
                throw new IllegalStateException(
                        "app.seed.email-base must be a full email address, but was: " + emailBase);
            }
            // Plus-addressing keeps every seeded account in one real inbox while
            // remaining a distinct address as far as the login and the mail relay
            // are concerned.
            return emailBase.substring(0, at) + "+" + localPart + emailBase.substring(at);
        }
    }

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
