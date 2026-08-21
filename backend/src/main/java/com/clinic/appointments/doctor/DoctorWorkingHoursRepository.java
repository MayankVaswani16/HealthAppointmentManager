package com.clinic.appointments.doctor;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DoctorWorkingHoursRepository extends JpaRepository<DoctorWorkingHours, UUID> {

    List<DoctorWorkingHours> findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(UUID doctorId);

    List<DoctorWorkingHours> findByDoctorIdAndDayOfWeek(UUID doctorId, int dayOfWeek);

    void deleteByDoctorId(UUID doctorId);
}
