package com.clinic.appointments.consultation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Triggers post-visit summary generation once the consultation is committed.
 *
 * Separate bean from {@link PostVisitSummaryGenerator} so the call crosses a
 * proxy boundary and the generator's {@code REQUIRES_NEW} takes effect.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PostVisitSummaryListener {

    private final PostVisitSummaryGenerator generator;

    @Async
    @TransactionalEventListener
    public void onConsultationRecorded(ConsultationRecordedEvent event) {
        try {
            generator.generateAndSend(event.consultationId());
        } catch (Exception ex) {
            // The consultation is already durably saved; a failure here costs a
            // summary email, not clinical data. Nothing upstream can catch it
            // across the async boundary, so log it here.
            log.error("Post-visit summary generation failed for consultation {}",
                    event.consultationId(), ex);
        }
    }
}
