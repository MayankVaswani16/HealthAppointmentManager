package com.clinic.appointments.doctor;

import com.clinic.appointments.common.domain.Auditable;
import com.clinic.appointments.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

@Getter
@Entity
@Table(name = "doctor_profiles")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DoctorProfile extends Auditable {

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Setter
    @Column(name = "specialisation", nullable = false)
    private String specialisation;

    @Setter
    @Column(name = "qualification")
    private String qualification;

    @Setter
    @Column(name = "bio")
    private String bio;

    @Setter
    @Column(name = "consultation_fee", nullable = false)
    private BigDecimal consultationFee = BigDecimal.ZERO;

    /** Length of a single appointment. */
    @Setter
    @Column(name = "slot_duration_min", nullable = false)
    private int slotDurationMin = 30;

    /**
     * Turnaround padding between appointments. It widens the spacing of the
     * generated slot grid but is deliberately not part of the stored time range,
     * so an admin can still squeeze in an emergency appointment off-grid.
     */
    @Setter
    @Column(name = "buffer_min", nullable = false)
    private int bufferMin = 0;

    @Setter
    @Column(name = "active", nullable = false)
    private boolean active = true;

    public static DoctorProfile create(User user, String specialisation, String qualification,
                                       String bio, BigDecimal fee,
                                       int slotDurationMin, int bufferMin) {
        DoctorProfile profile = new DoctorProfile();
        profile.user = user;
        profile.specialisation = specialisation;
        profile.qualification = qualification;
        profile.bio = bio;
        profile.consultationFee = fee == null ? BigDecimal.ZERO : fee;
        profile.slotDurationMin = slotDurationMin;
        profile.bufferMin = bufferMin;
        profile.active = true;
        return profile;
    }

    public Duration slotDuration() {
        return Duration.ofMinutes(slotDurationMin);
    }

    /** Distance between consecutive slot start times on the generated grid. */
    public Duration slotStride() {
        return Duration.ofMinutes((long) slotDurationMin + bufferMin);
    }
}
