package com.clinic.appointments.calendar;

import com.clinic.appointments.calendar.GoogleOAuthService.CalendarAuthorisationRevokedException;
import com.clinic.appointments.calendar.GoogleOAuthService.CalendarTransientException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Instant;

/**
 * Google Calendar event operations.
 *
 * <p>Written against the REST API with {@code RestClient} rather than the Google client
 * library, for the same reason as the LLM client: the request shape and the failure
 * taxonomy stay visible in one readable file, and there is no heavyweight dependency
 * whose transitive versions have to be managed.
 *
 * <p>As with the LLM client, the important job beyond making the call is classifying
 * failure, so the outbox knows whether a retry could possibly help.
 */
@Slf4j
@Component
public class GoogleCalendarClient {

    private static final String EVENTS_URL =
            "https://www.googleapis.com/calendar/v3/calendars/{calendarId}/events";
    private static final String EVENT_URL = EVENTS_URL + "/{eventId}";

    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public GoogleCalendarClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(20_000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /** @return the created Google event id, to be stored for later update or delete */
    public String createEvent(String accessToken, String calendarId, EventDetails details) {
        try {
            String body = restClient.post()
                    .uri(EVENTS_URL, calendarId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(buildEvent(details))
                    .retrieve()
                    .body(String.class);

            JsonNode json = objectMapper.readTree(body);
            String eventId = json.path("id").asText(null);
            if (eventId == null) {
                throw new CalendarTransientException("Google returned no event id", null);
            }
            return eventId;

        } catch (RestClientResponseException ex) {
            throw classify(ex, "create");
        } catch (ResourceAccessException ex) {
            throw new CalendarTransientException("Could not reach Google Calendar", ex);
        } catch (CalendarTransientException | CalendarAuthorisationRevokedException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CalendarTransientException("Unexpected failure creating event", ex);
        }
    }

    public void updateEvent(String accessToken, String calendarId, String eventId,
                            EventDetails details) {
        try {
            restClient.patch()
                    .uri(EVENT_URL, calendarId, eventId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(buildEvent(details))
                    .retrieve()
                    .toBodilessEntity();

        } catch (RestClientResponseException ex) {
            // The user deleted the event by hand. Nothing to update, and nothing wrong.
            if (ex.getStatusCode().value() == 404 || ex.getStatusCode().value() == 410) {
                log.debug("Event {} no longer exists; treating update as done", eventId);
                return;
            }
            throw classify(ex, "update");
        } catch (ResourceAccessException ex) {
            throw new CalendarTransientException("Could not reach Google Calendar", ex);
        }
    }

    public void deleteEvent(String accessToken, String calendarId, String eventId) {
        try {
            restClient.delete()
                    .uri(EVENT_URL, calendarId, eventId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .retrieve()
                    .toBodilessEntity();

        } catch (RestClientResponseException ex) {
            // Already gone is the desired end state, so both of these are successes.
            if (ex.getStatusCode().value() == 404 || ex.getStatusCode().value() == 410) {
                log.debug("Event {} was already removed", eventId);
                return;
            }
            throw classify(ex, "delete");
        } catch (ResourceAccessException ex) {
            throw new CalendarTransientException("Could not reach Google Calendar", ex);
        }
    }

    private ObjectNode buildEvent(EventDetails details) {
        ObjectNode event = objectMapper.createObjectNode();
        event.put("summary", details.summary());
        event.put("description", details.description());

        // RFC-3339 with an explicit UTC offset. Sending a bare local time would make
        // Google guess the zone, which is exactly the ambiguity the whole scheduling
        // design avoids elsewhere.
        event.putObject("start").put("dateTime", details.startsAt().toString());
        event.putObject("end").put("dateTime", details.endsAt().toString());

        ObjectNode reminders = event.putObject("reminders");
        reminders.put("useDefault", false);
        var overrides = reminders.putArray("overrides");
        overrides.addObject().put("method", "popup").put("minutes", 60);
        overrides.addObject().put("method", "email").put("minutes", 1440);

        return event;
    }

    /**
     * 401/403 after a token refresh means the grant itself is gone — the user revoked
     * access — so retrying is pointless. 429 and 5xx are worth another attempt.
     */
    private RuntimeException classify(RestClientResponseException ex, String operation) {
        int status = ex.getStatusCode().value();
        if (status == 401 || status == 403) {
            return new CalendarAuthorisationRevokedException(
                    "Google denied the " + operation + " (HTTP " + status + ")");
        }
        if (status == 429 || status >= 500) {
            return new CalendarTransientException(
                    "Google Calendar " + operation + " failed with HTTP " + status, ex);
        }
        log.error("Calendar {} rejected ({}): {}", operation, status, ex.getResponseBodyAsString());
        return new CalendarAuthorisationRevokedException(
                "Google rejected the " + operation + " request (HTTP " + status + ")");
    }

    /** Everything an event needs, decoupled from the outbox payload shape. */
    public record EventDetails(
            String summary,
            String description,
            Instant startsAt,
            Instant endsAt
    ) {}
}
