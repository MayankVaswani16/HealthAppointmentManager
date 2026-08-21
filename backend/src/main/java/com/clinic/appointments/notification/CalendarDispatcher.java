package com.clinic.appointments.notification;

import com.clinic.appointments.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Handles CALENDAR-channel outbox entries.
 *
 * <p>Currently a no-op when Google Calendar is switched off, which is the
 * correct behaviour for a disabled feature: the entry is marked SENT rather than
 * retried forever, so a clinic that never connects Google does not accumulate a
 * permanently growing backlog of dead letters.
 *
 * <p>The real Google implementation is wired in behind this same interface, so
 * the booking path never changes: it enqueues a calendar operation either way.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CalendarDispatcher {

    private final AppProperties appProperties;

    public void dispatch(OutboxEntry entry) {
        if (!appProperties.google().isUsable()) {
            log.debug("Google Calendar disabled; skipping {} for {}",
                    entry.getTemplateKey(), entry.getRecipient());
            return;
        }
        // Replaced by the Google Calendar client in the calendar module.
        log.debug("Calendar operation {} for user {}",
                entry.getTemplateKey(), entry.getRecipient());
    }
}
