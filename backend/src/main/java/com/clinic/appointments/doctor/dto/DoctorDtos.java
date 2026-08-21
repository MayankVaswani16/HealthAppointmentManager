package com.clinic.appointments.doctor.dto;

import com.clinic.appointments.doctor.DoctorLeave;
import com.clinic.appointments.doctor.DoctorProfile;
import com.clinic.appointments.doctor.DoctorWorkingHours;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public final class DoctorDtos {

    private DoctorDtos() {
    }

    /**
     * Admin creates the doctor account and profile together.
     *
     * Doctors never self-register: the public registration endpoint hard-codes
     * the PATIENT role, so this is the only path to a DOCTOR account.
     */
    public record CreateDoctorRequest(
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 8, max = 100) String password,
            @NotBlank @Size(max = 150) String fullName,
            @Size(max = 20) String phone,
            @NotBlank @Size(max = 100) String specialisation,
            @Size(max = 150) String qualification,
            @Size(max = 2000) String bio,
            BigDecimal consultationFee,
            @Min(5) @Max(240) Integer slotDurationMin,
            @Min(0) @Max(120) Integer bufferMin,
            @Valid List<WorkingHoursRequest> workingHours
    ) {}

    public record UpdateDoctorRequest(
            @Size(max = 100) String specialisation,
            @Size(max = 150) String qualification,
            @Size(max = 2000) String bio,
            BigDecimal consultationFee,
            @Min(5) @Max(240) Integer slotDurationMin,
            @Min(0) @Max(120) Integer bufferMin,
            Boolean active
    ) {}

    public record WorkingHoursRequest(
            @NotNull DayOfWeek dayOfWeek,
            @NotNull LocalTime startTime,
            @NotNull LocalTime endTime
    ) {}

    public record SetWorkingHoursRequest(
            @NotEmpty(message = "Provide at least one working-hours block")
            @Valid List<WorkingHoursRequest> blocks
    ) {}

    public record WorkingHoursView(
            UUID id,
            DayOfWeek dayOfWeek,
            LocalTime startTime,
            LocalTime endTime
    ) {
        public static WorkingHoursView from(DoctorWorkingHours hours) {
            return new WorkingHoursView(hours.getId(), hours.day(),
                    hours.getStartTime(), hours.getEndTime());
        }
    }

    public record CreateLeaveRequest(
            @NotNull LocalDate date,
            @Size(max = 255) String reason
    ) {}

    /**
     * Marking leave is destructive: it cancels appointments already booked that
     * day. The response reports how many, so the admin UI can confirm the blast
     * radius rather than silently wiping a day of the schedule.
     */
    public record LeaveCreatedResponse(
            UUID leaveId,
            LocalDate date,
            String reason,
            int cancelledAppointments,
            List<String> notifiedPatients
    ) {}

    public record LeaveView(UUID id, LocalDate date, String reason) {
        public static LeaveView from(DoctorLeave leave) {
            return new LeaveView(leave.getId(), leave.getLeaveDate(), leave.getReason());
        }
    }

    public record DoctorSummary(
            UUID id,
            String fullName,
            String specialisation,
            String qualification,
            BigDecimal consultationFee,
            int slotDurationMin,
            boolean active
    ) {
        public static DoctorSummary from(DoctorProfile doctor) {
            return new DoctorSummary(
                    doctor.getId(),
                    doctor.getUser().getFullName(),
                    doctor.getSpecialisation(),
                    doctor.getQualification(),
                    doctor.getConsultationFee(),
                    doctor.getSlotDurationMin(),
                    doctor.isActive());
        }
    }

    public record DoctorDetail(
            UUID id,
            String fullName,
            String email,
            String specialisation,
            String qualification,
            String bio,
            BigDecimal consultationFee,
            int slotDurationMin,
            int bufferMin,
            boolean active,
            List<WorkingHoursView> workingHours
    ) {
        public static DoctorDetail from(DoctorProfile doctor, List<DoctorWorkingHours> hours) {
            return new DoctorDetail(
                    doctor.getId(),
                    doctor.getUser().getFullName(),
                    doctor.getUser().getEmail(),
                    doctor.getSpecialisation(),
                    doctor.getQualification(),
                    doctor.getBio(),
                    doctor.getConsultationFee(),
                    doctor.getSlotDurationMin(),
                    doctor.getBufferMin(),
                    doctor.isActive(),
                    hours.stream().map(WorkingHoursView::from).toList());
        }
    }
}
