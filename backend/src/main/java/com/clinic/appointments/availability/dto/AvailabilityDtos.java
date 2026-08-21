package com.clinic.appointments.availability.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Shapes returned by the availability endpoint. */
public final class AvailabilityDtos {

    private AvailabilityDtos() {
    }

    /**
     * One slot on the grid.
     *
     * Start and end are absolute instants so the client never has to reason
     * about the clinic timezone; localTime is included purely so a UI can label
     * the slot without re-deriving the zone.
     */
    public record SlotView(
            Instant startsAt,
            Instant endsAt,
            String localTime,
            boolean available
    ) {}

    public record DayAvailability(
            LocalDate date,
            boolean doctorOnLeave,
            String leaveReason,
            List<SlotView> slots
    ) {
        public long availableCount() {
            return slots.stream().filter(SlotView::available).count();
        }
    }

    public record AvailabilityResponse(
            UUID doctorId,
            String doctorName,
            String specialisation,
            int slotDurationMin,
            String timezone,
            List<DayAvailability> days
    ) {}
}
