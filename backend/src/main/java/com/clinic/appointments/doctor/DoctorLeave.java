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

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A single day the doctor is unavailable, overriding the weekly template.
 *
 * Recording leave is not just a scheduling concern: creating one of these has to
 * cancel and notify any appointments already booked on that date, which is
 * handled in DoctorLeaveService rather than here.
 */
@Getter
@Entity
@Table(name = "doctor_leaves")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DoctorLeave {

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id", nullable = false)
    private DoctorProfile doctor;

    @Column(name = "leave_date", nullable = false)
    private LocalDate leaveDate;

    @Column(name = "reason")
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static DoctorLeave of(DoctorProfile doctor, LocalDate date, String reason) {
        DoctorLeave leave = new DoctorLeave();
        leave.doctor = doctor;
        leave.leaveDate = date;
        leave.reason = reason;
        leave.createdAt = Instant.now();
        return leave;
    }
}
