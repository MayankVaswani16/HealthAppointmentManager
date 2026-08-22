package com.clinic.appointments.notification;

import com.clinic.appointments.calendar.CalendarSyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Bridges CALENDAR-channel outbox entries to the calendar integration.
 *
 * <p>Kept as a thin seam so the notification package does not depend on the calendar
 * package's internals, and so the booking path is identical whether or not Google is
 * configured — it enqueues the operation either way.
 *
 * <p>A transient failure propagates, which is what makes the outbox retry it with
 * backoff. Anything the sync service decides is not worth retrying returns quietly and
 * the entry is marked sent.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CalendarDispatcher {

    private final CalendarSyncService calendarSyncService;

    public void dispatch(OutboxEntry entry) {
        boolean performed = calendarSyncService.handle(entry);
        if (!performed) {
            log.debug("Calendar entry {} completed without an API call", entry.getTemplateKey());
        }
    }
}
