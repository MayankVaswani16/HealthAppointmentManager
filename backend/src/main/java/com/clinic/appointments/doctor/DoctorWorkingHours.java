package com.clinic.appointments.doctor;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.UUID;

/**
 * One block of a recurring weekly schedule, for example Monday 09:00 to 13:00.
 * A doctor running a morning and an evening clinic simply has two rows for that
 * day, which is why the unique key includes the start time.
 */
@Getter
@Entity
@Table(name = "doctor_working_hours")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DoctorWorkingHours {

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id", nullable = false)
    private DoctorProfile doctor;

    /** ISO-8601 day number: 1 is Monday, 7 is Sunday. */
    @Column(name = "day_of_week", nullable = false)
    private int dayOfWeek;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    public static DoctorWorkingHours of(DoctorProfile doctor, DayOfWeek day,
                                        LocalTime start, LocalTime end) {
        DoctorWorkingHours hours = new DoctorWorkingHours();
        hours.doctor = doctor;
        hours.dayOfWeek = day.getValue();
        hours.startTime = start;
        hours.endTime = end;
        return hours;
    }

    public DayOfWeek day() {
        return DayOfWeek.of(dayOfWeek);
    }
}
