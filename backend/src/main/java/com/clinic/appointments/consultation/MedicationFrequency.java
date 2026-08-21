package com.clinic.appointments.consultation;

import java.time.LocalTime;
import java.util.List;

/**
 * How often a prescribed medication is taken.
 *
 * <p>Each constant carries the actual clock times a dose falls at, which is what
 * turns "twice daily for 5 days" into ten concrete reminder rows. Storing the
 * times here rather than computing them at reminder-generation time keeps the
 * clinical meaning next to the code that defines it, and makes the schedule
 * reviewable in one place.
 *
 * <p>The times are sensible defaults rather than medical advice — a real clinic
 * would let the prescriber adjust them per patient. {@code plainEnglish} feeds
 * the post-visit summary prompt so the model has no reason to invent its own
 * phrasing for a dosing schedule.
 */
public enum MedicationFrequency {

    ONCE_DAILY("once a day, in the morning",
            List.of(LocalTime.of(9, 0))),

    TWICE_DAILY("twice a day, morning and evening",
            List.of(LocalTime.of(9, 0), LocalTime.of(21, 0))),

    THRICE_DAILY("three times a day, with meals",
            List.of(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0))),

    FOUR_TIMES_DAILY("four times a day",
            List.of(LocalTime.of(8, 0), LocalTime.of(12, 0),
                    LocalTime.of(16, 0), LocalTime.of(20, 0))),

    EVERY_6_HOURS("every 6 hours, around the clock",
            List.of(LocalTime.of(0, 0), LocalTime.of(6, 0),
                    LocalTime.of(12, 0), LocalTime.of(18, 0))),

    EVERY_8_HOURS("every 8 hours",
            List.of(LocalTime.of(6, 0), LocalTime.of(14, 0), LocalTime.of(22, 0))),

    /**
     * Taken only when symptoms require it, so there is nothing to remind about.
     * Scheduling reminders for a PRN painkiller would train patients to ignore
     * every reminder the system sends.
     */
    AS_NEEDED("only when you need it", List.of());

    private final String plainEnglish;
    private final List<LocalTime> doseTimes;

    MedicationFrequency(String plainEnglish, List<LocalTime> doseTimes) {
        this.plainEnglish = plainEnglish;
        this.doseTimes = doseTimes;
    }

    public String plainEnglish() {
        return plainEnglish;
    }

    public List<LocalTime> doseTimes() {
        return doseTimes;
    }

    public boolean isScheduled() {
        return !doseTimes.isEmpty();
    }

    public int dosesPerDay() {
        return doseTimes.size();
    }
}
