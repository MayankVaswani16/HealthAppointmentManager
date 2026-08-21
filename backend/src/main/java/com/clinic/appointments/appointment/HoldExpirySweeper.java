package com.clinic.appointments.appointment;

import com.clinic.appointments.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Frees slots whose hold window has elapsed.
 *
 * This is the second half of a two-part guard, and the pairing is deliberate:
 *
 *   1. {@link Appointment#confirm()} re-checks expiry itself, so an expired hold
 *      can never be confirmed even if this sweeper is broken, stopped, or has
 *      simply not run yet. Correctness does not depend on the schedule.
 *   2. This sweeper releases the slot so other patients can book it. Liveness
 *      does depend on the schedule, but nothing worse than a slot staying
 *      blocked for up to one polling interval.
 *
 * Splitting the guarantee this way means the periodic job is never on the
 * critical path for correctness — which matters, because periodic jobs are
 * exactly the thing that silently stops running in production.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HoldExpirySweeper {

    private final BookingService bookingService;
    private final AppProperties appProperties;

    @Scheduled(fixedDelayString = "${app.scheduling.hold-sweep-ms}")
    public void sweep() {
        try {
            int released = bookingService.releaseExpiredHolds(
                    appProperties.scheduling().outboxBatchSize());
            if (released > 0) {
                log.debug("Hold sweeper released {} slot(s)", released);
            }
        } catch (Exception ex) {
            // A scheduled method that throws is silently unscheduled by some
            // executors. Swallow, log, and let the next tick try again.
            log.error("Hold sweep failed; will retry next tick", ex);
        }
    }
}
