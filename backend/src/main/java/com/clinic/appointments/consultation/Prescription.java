package com.clinic.appointments.consultation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Getter
@Entity
@Table(name = "prescriptions")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Prescription {

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "consultation_id", nullable = false)
    private Consultation consultation;

    @Column(name = "medication_name", nullable = false)
    private String medicationName;

    /** Free text such as "500mg" or "two puffs" — deliberately not parsed. */
    @Column(name = "dosage", nullable = false)
    private String dosage;

    @Enumerated(EnumType.STRING)
    @Column(name = "frequency", nullable = false)
    private MedicationFrequency frequency;

    @Column(name = "duration_days", nullable = false)
    private int durationDays;

    @Column(name = "instructions")
    private String instructions;

    public static Prescription create(String medicationName, String dosage,
                                      MedicationFrequency frequency, int durationDays,
                                      String instructions) {
        Prescription prescription = new Prescription();
        prescription.medicationName = medicationName;
        prescription.dosage = dosage;
        prescription.frequency = frequency;
        prescription.durationDays = durationDays;
        prescription.instructions = instructions;
        return prescription;
    }

    void attachTo(Consultation consultation) {
        this.consultation = consultation;
    }

    /**
     * Expands this prescription into the exact instants each dose is due.
     *
     * <p>Two decisions worth noting:
     *
     * <ul>
     *   <li>Doses already in the past are skipped. A prescription written at 4pm
     *       for a three-times-daily course should not immediately fire reminders
     *       for the 8am and 2pm doses the patient has already missed.</li>
     *   <li>Times resolve through the clinic's zone rather than UTC, so "take it
     *       at 9am" means 9am where the patient is, and stays correct across a
     *       daylight-saving change mid-course.</li>
     * </ul>
     */
    public List<java.time.Instant> doseSchedule(ZoneId zone, java.time.Instant from) {
        List<java.time.Instant> schedule = new ArrayList<>();
        if (!frequency.isScheduled()) {
            return schedule;
        }

        LocalDate startDate = from.atZone(zone).toLocalDate();
        for (int day = 0; day < durationDays; day++) {
            LocalDate date = startDate.plusDays(day);
            for (LocalTime doseTime : frequency.doseTimes()) {
                ZonedDateTime due = ZonedDateTime.of(date, doseTime, zone);
                java.time.Instant instant = due.toInstant();
                if (instant.isAfter(from)) {
                    schedule.add(instant);
                }
            }
        }
        return schedule;
    }
}
