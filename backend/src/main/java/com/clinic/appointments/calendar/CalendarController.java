package com.clinic.appointments.calendar;

import com.clinic.appointments.common.security.AuthenticatedUser;
import com.clinic.appointments.config.AppProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Instant;

/**
 * Connecting and disconnecting a Google Calendar.
 *
 * <p>The callback is the only public route: it arrives from Google with no bearer
 * token, carrying instead a signed {@code state} parameter that identifies the user and
 * makes the flow CSRF-resistant.
 */
@Slf4j
@Tag(name = "Calendar", description = "Google Calendar connection (OAuth 2.0)")
@RestController
@RequestMapping("/api/v1/calendar")
@RequiredArgsConstructor
public class CalendarController {

    private final GoogleOAuthService oauthService;
    private final CalendarConnectionRepository connectionRepository;
    private final AppProperties appProperties;

    @Operation(summary = "Whether the signed-in user has a calendar connected")
    @GetMapping("/status")
    @Transactional(readOnly = true)
    public ConnectionStatus status(@AuthenticationPrincipal AuthenticatedUser caller) {
        return connectionRepository.findByUserId(caller.id())
                .map(connection -> new ConnectionStatus(
                        true,
                        oauthService.isEnabled(),
                        connection.getGoogleAccountEmail(),
                        connection.getConnectedAt(),
                        connection.getLastSyncAt()))
                .orElseGet(() -> new ConnectionStatus(
                        false, oauthService.isEnabled(), null, null, null));
    }

    /**
     * Returns the Google consent URL.
     *
     * Returned as JSON rather than issued as a 302, because the caller is an XHR from
     * the SPA — a redirect would be followed by fetch and land the consent page inside
     * an API response instead of the browser.
     */
    @Operation(summary = "Start the connection flow")
    @GetMapping("/connect")
    public AuthorizationUrl connect(@AuthenticationPrincipal AuthenticatedUser caller) {
        return new AuthorizationUrl(oauthService.buildAuthorizationUrl(caller.id()));
    }

    /**
     * Where Google sends the user back.
     *
     * Always redirects to the frontend rather than returning JSON, because a human is
     * looking at this in a browser tab. Success and failure both land on the same page
     * with a query flag the UI turns into a message.
     */
    @Operation(summary = "OAuth 2.0 redirect target (called by Google, not by the app)")
    @GetMapping("/oauth/callback")
    public ResponseEntity<Void> callback(
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String error) {

        if (error != null) {
            // The user pressed Cancel on the consent screen. Not an error worth logging
            // loudly, and certainly not worth a stack trace.
            log.debug("User declined Google consent: {}", error);
            return redirect("calendar", "declined");
        }
        if (code == null || state == null) {
            return redirect("calendar", "invalid");
        }

        try {
            oauthService.completeAuthorization(code, state);
            return redirect("calendar", "connected");
        } catch (Exception ex) {
            log.warn("Google Calendar connection failed: {}", ex.getMessage());
            return redirect("calendar", "failed");
        }
    }

    @Operation(summary = "Disconnect the calendar. Existing events are left in place.")
    @DeleteMapping("/connection")
    @Transactional
    public ResponseEntity<Void> disconnect(@AuthenticationPrincipal AuthenticatedUser caller) {
        // Deliberately does not delete already-created events: the appointments are
        // still real, and silently wiping entries from someone's calendar because they
        // unlinked an integration would be worse than leaving them.
        connectionRepository.deleteByUserId(caller.id());
        log.info("Disconnected Google Calendar for user {}", caller.id());
        return ResponseEntity.noContent().build();
    }

    private ResponseEntity<Void> redirect(String path, String outcome) {
        URI target = UriComponentsBuilder
                .fromUriString(appProperties.frontendUrl())
                .path("/" + path)
                .queryParam("google", outcome)
                .build()
                .toUri();
        return ResponseEntity.status(HttpStatus.FOUND).location(target).build();
    }

    public record ConnectionStatus(
            boolean connected,
            boolean featureEnabled,
            String googleAccountEmail,
            Instant connectedAt,
            Instant lastSyncAt
    ) {}

    public record AuthorizationUrl(String authorizationUrl) {}
}
