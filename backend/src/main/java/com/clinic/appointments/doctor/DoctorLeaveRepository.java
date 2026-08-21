package com.clinic.appointments.doctor;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DoctorLeaveRepository extends JpaRepository<DoctorLeave, UUID> {

    List<DoctorLeave> findByDoctorIdAndLeaveDateBetweenOrderByLeaveDate(
            UUID doctorId, LocalDate from, LocalDate to);

    boolean existsByDoctorIdAndLeaveDate(UUID doctorId, LocalDate date);

    Optional<DoctorLeave> findByDoctorIdAndLeaveDate(UUID doctorId, LocalDate date);

    /**
     * Returns just the leave dates in a window. The availability engine only
     * needs dates to subtract from the working-hours template, so fetching whole
     * entities would be waste.
     */
    @Query("SELECT l.leaveDate FROM DoctorLeave l "
            + "WHERE l.doctor.id = :doctorId AND l.leaveDate BETWEEN :from AND :to")
    List<LocalDate> findLeaveDates(@Param("doctorId") UUID doctorId,
                                   @Param("from") LocalDate from,
                                   @Param("to") LocalDate to);
}
