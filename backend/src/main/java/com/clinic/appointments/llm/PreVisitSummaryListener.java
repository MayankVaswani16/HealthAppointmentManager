package com.clinic.appointments.llm;

import com.clinic.appointments.appointment.AppointmentConfirmedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Kicks off summary generation once a booking is durably committed.
 *
 * <p>Separate bean from {@link PreVisitSummaryGenerator} so the call crosses a
 * Spring proxy and the generator's transaction settings apply.
 *
 * <p>{@code @TransactionalEventListener} defaults to AFTER_COMMIT, so a booking
 * that rolls back never triggers a model call. {@code @Async} returns the
 * patient's confirm response immediately rather than making them wait several
 * seconds for output aimed at the doctor.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PreVisitSummaryListener {

    private final PreVisitSummaryGenerator generator;

    @Async
    @TransactionalEventListener
    public void onAppointmentConfirmed(AppointmentConfirmedEvent event) {
        try {
            generator.generateFor(event.appointmentId());
        } catch (Exception ex) {
            // Nothing upstream can catch this: the async boundary means the
            // exception has nowhere to propagate to. The appointment is already
            // committed and unaffected, so log and move on.
            log.error("Pre-visit summary generation failed for appointment {}",
                    event.appointmentId(), ex);
        }
    }
}
