package com.clinic.appointments.doctor;

import com.clinic.appointments.appointment.Appointment;
import com.clinic.appointments.appointment.AppointmentRepository;
import com.clinic.appointments.appointment.CancellationReason;
import com.clinic.appointments.availability.AvailabilityService;
import com.clinic.appointments.common.exception.AppException;
import com.clinic.appointments.common.exception.ErrorCode;
import com.clinic.appointments.common.exception.NotFoundException;
import com.clinic.appointments.doctor.dto.DoctorDtos.CreateDoctorRequest;
import com.clinic.appointments.doctor.dto.DoctorDtos.CreateLeaveRequest;
import com.clinic.appointments.doctor.dto.DoctorDtos.DoctorDetail;
import com.clinic.appointments.doctor.dto.DoctorDtos.DoctorSummary;
import com.clinic.appointments.doctor.dto.DoctorDtos.LeaveCreatedResponse;
import com.clinic.appointments.doctor.dto.DoctorDtos.SetWorkingHoursRequest;
import com.clinic.appointments.doctor.dto.DoctorDtos.UpdateDoctorRequest;
import com.clinic.appointments.doctor.dto.DoctorDtos.WorkingHoursRequest;
import com.clinic.appointments.notification.NotificationService;
import com.clinic.appointments.notification.NotificationTemplate;
import com.clinic.appointments.user.Role;
import com.clinic.appointments.user.User;
import com.clinic.appointments.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Doctor profiles, working hours, and leave.
 *
 * The interesting method is {@link #markLeave}: recording a day off is not a
 * calendar edit, it is a cascade that cancels real appointments and owes those
 * patients an explanation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DoctorService {

    private final DoctorProfileRepository doctorRepository;
    private final DoctorWorkingHoursRepository workingHoursRepository;
    private final DoctorLeaveRepository leaveRepository;
    private final AppointmentRepository appointmentRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final NotificationService notificationService;
    private final AvailabilityService availabilityService;

    private static final DateTimeFormatter HUMAN_DATE_TIME =
            DateTimeFormatter.ofPattern("EEEE d MMMM yyyy 'at' h:mm a");

    // -----------------------------------------------------------------
    // Reads
    // -----------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<DoctorSummary> search(String specialisation, String name, Pageable pageable) {
        // Empty string, not null: see the note on DoctorProfileRepository.search.
        return doctorRepository
                .search(nullToBlank(specialisation), nullToBlank(name), pageable)
                .map(DoctorSummary::from);
    }

    @Transactional(readOnly = true)
    public List<String> specialisations() {
        return doctorRepository.findDistinctSpecialisations();
    }

    @Transactional(readOnly = true)
    public DoctorDetail get(UUID doctorId) {
        DoctorProfile doctor = doctorRepository.findByIdWithUser(doctorId)
                .orElseThrow(() -> new NotFoundException("Doctor", doctorId));
        return DoctorDetail.from(doctor,
                workingHoursRepository.findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(doctorId));
    }

    // -----------------------------------------------------------------
    // Admin writes
    // -----------------------------------------------------------------

    @Transactional
    public DoctorDetail createDoctor(CreateDoctorRequest request) {
        if (userRepository.existsByEmailIgnoreCase(request.email())) {
            throw new AppException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }

        User user = User.create(
                request.email(),
                passwordEncoder.encode(request.password()),
                request.fullName(),
                request.phone(),
                Role.DOCTOR);
        userRepository.save(user);

        DoctorProfile doctor = DoctorProfile.create(
                user,
                request.specialisation(),
                request.qualification(),
                request.bio(),
                request.consultationFee() == null ? BigDecimal.ZERO : request.consultationFee(),
                request.slotDurationMin() == null ? 30 : request.slotDurationMin(),
                request.bufferMin() == null ? 0 : request.bufferMin());
        doctorRepository.save(doctor);

        List<DoctorWorkingHours> hours = new ArrayList<>();
        if (request.workingHours() != null) {
            hours = persistWorkingHours(doctor, request.workingHours());
        }

        log.info("Created doctor {} ({})", doctor.getId(), request.specialisation());
        return DoctorDetail.from(doctor, hours);
    }

    @Transactional
    public DoctorDetail updateDoctor(UUID doctorId, UpdateDoctorRequest request) {
        DoctorProfile doctor = doctorRepository.findByIdWithUser(doctorId)
                .orElseThrow(() -> new NotFoundException("Doctor", doctorId));

        // Null means "leave alone" rather than "clear", so a partial update from
        // a form that only sends changed fields behaves as expected.
        if (request.specialisation() != null) doctor.setSpecialisation(request.specialisation());
        if (request.qualification() != null) doctor.setQualification(request.qualification());
        if (request.bio() != null) doctor.setBio(request.bio());
        if (request.consultationFee() != null) doctor.setConsultationFee(request.consultationFee());
        if (request.slotDurationMin() != null) doctor.setSlotDurationMin(request.slotDurationMin());
        if (request.bufferMin() != null) doctor.setBufferMin(request.bufferMin());
        if (request.active() != null) doctor.setActive(request.active());

        return DoctorDetail.from(doctor,
                workingHoursRepository.findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(doctorId));
    }

    /**
     * Replaces the whole weekly template.
     *
     * Wholesale replacement rather than incremental edits, because a schedule is
     * naturally edited as a unit and partial updates invite a half-applied
     * timetable. Already-booked appointments are untouched: shrinking hours does
     * not cancel anything, it only stops new bookings in the removed window.
     */
    @Transactional
    public DoctorDetail setWorkingHours(UUID doctorId, SetWorkingHoursRequest request) {
        DoctorProfile doctor = doctorRepository.findByIdWithUser(doctorId)
                .orElseThrow(() -> new NotFoundException("Doctor", doctorId));

        validateNoOverlaps(request.blocks());

        workingHoursRepository.deleteByDoctorId(doctorId);
        workingHoursRepository.flush();

        List<DoctorWorkingHours> hours = persistWorkingHours(doctor, request.blocks());
        return DoctorDetail.from(doctor, hours);
    }

    // -----------------------------------------------------------------
    // Leave, and the cancellation cascade it triggers
    // -----------------------------------------------------------------

    /**
     * Marks a doctor unavailable for a date and deals with the fallout.
     *
     * Everything happens in one transaction: the leave record, the cancellations
     * and the queued notifications either all land or none do. There is no state
     * in which a patient is cancelled but never told, or told but not cancelled.
     *
     * The count comes back in the response so the admin UI can warn before
     * committing rather than silently wiping a day of bookings.
     */
    @Transactional
    public LeaveCreatedResponse markLeave(UUID doctorId, CreateLeaveRequest request) {
        DoctorProfile doctor = doctorRepository.findByIdWithUser(doctorId)
                .orElseThrow(() -> new NotFoundException("Doctor", doctorId));

        if (leaveRepository.existsByDoctorIdAndLeaveDate(doctorId, request.date())) {
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "That date is already marked as leave");
        }
        if (request.date().isBefore(LocalDate.now(availabilityService.clinicZone()))) {
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "Leave cannot be recorded for a date in the past");
        }

        DoctorLeave leave = leaveRepository.save(
                DoctorLeave.of(doctor, request.date(), request.reason()));

        ZoneId zone = availabilityService.clinicZone();
        Instant dayStart = request.date().atStartOfDay(zone).toInstant();
        Instant dayEnd = request.date().plusDays(1).atStartOfDay(zone).toInstant();

        List<Appointment> affected =
                appointmentRepository.findLiveForCancellation(doctorId, dayStart, dayEnd);

        List<String> notified = new ArrayList<>();
        for (Appointment appointment : affected) {
            appointment.cancel(CancellationReason.DOCTOR_LEAVE, request.reason());

            String patientEmail = appointment.getPatient().getUser().getEmail();
            Map<String, Object> payload = new HashMap<>();
            payload.put("appointmentId", appointment.getId().toString());
            payload.put("patientName", appointment.getPatient().getUser().getFullName());
            payload.put("doctorName", doctor.getUser().getFullName());
            payload.put("specialisation", doctor.getSpecialisation());
            payload.put("startsAtLocal", HUMAN_DATE_TIME.format(appointment.getStartsAt().atZone(zone)));
            payload.put("leaveReason", request.reason() == null ? "" : request.reason());
            payload.put("rebookUrl", "/doctors/" + doctorId);

            notificationService.enqueueEmail(
                    NotificationTemplate.DOCTOR_LEAVE_CANCELLATION,
                    patientEmail,
                    payload,
                    "leave-cancellation:" + appointment.getId());

            // The patient calendar entry has to go too, or they will show up.
            notificationService.enqueueCalendar(
                    NotificationService.CalendarOperation.DELETE_EVENT,
                    appointment.getPatient().getUser().getId(),
                    payload,
                    "calendar-delete-leave:" + appointment.getId());

            notified.add(patientEmail);
        }

        log.info("Doctor {} on leave {} - cancelled {} appointment(s)",
                doctorId, request.date(), affected.size());

        return new LeaveCreatedResponse(
                leave.getId(), leave.getLeaveDate(), leave.getReason(), affected.size(), notified);
    }

    /**
     * Counts what marking leave would cancel, without changing anything.
     * Lets the admin UI show a confirmation before the destructive call.
     */
    @Transactional(readOnly = true)
    public int previewLeaveImpact(UUID doctorId, LocalDate date) {
        ZoneId zone = availabilityService.clinicZone();
        return appointmentRepository.findLiveForCancellation(
                doctorId,
                date.atStartOfDay(zone).toInstant(),
                date.plusDays(1).atStartOfDay(zone).toInstant()).size();
    }

    @Transactional(readOnly = true)
    public List<DoctorLeave> listLeave(UUID doctorId, LocalDate from, LocalDate to) {
        return leaveRepository.findByDoctorIdAndLeaveDateBetweenOrderByLeaveDate(doctorId, from, to);
    }

    /**
     * Permanently removes a doctor, but only one with no history.
     *
     * <p>Deletion is deliberately narrow. Appointments, consultations and
     * prescriptions are clinical records, and {@code appointments.doctor_id} is
     * {@code ON DELETE RESTRICT} precisely so nobody can erase the practitioner
     * attached to them. A doctor who has ever been booked is therefore
     * <em>deactivated</em>, not deleted — {@code active = false} removes them from
     * the directory and stops new bookings while leaving the record intact.
     *
     * <p>What remains genuinely deletable is the case this exists for: a profile
     * created by mistake, never booked. Removing the user cascades to the profile,
     * working hours and leave.
     */
    /** Every doctor including deactivated, for the admin console. */
    @Transactional(readOnly = true)
    public List<DoctorSummary> listAll() {
        return doctorRepository.findAllWithUser().stream().map(DoctorSummary::from).toList();
    }

    @Transactional
    public void deleteDoctor(UUID doctorId) {
        DoctorProfile doctor = doctorRepository.findByIdWithUser(doctorId)
                .orElseThrow(() -> new NotFoundException("Doctor", doctorId));

        long history = appointmentRepository.countByDoctorId(doctorId);
        if (history > 0) {
            throw new AppException(ErrorCode.DOCTOR_HAS_HISTORY,
                    "%s has %d appointment%s on record and cannot be deleted. Deactivate "
                            .formatted(doctor.getUser().getFullName(), history, history == 1 ? "" : "s")
                            + "them instead — they will stop appearing to patients, and the "
                            + "clinical history stays intact.");
        }

        User user = doctor.getUser();

        // Order matters. The database would cascade from users down to the profile,
        // but Hibernate does not know that: deleting the user first leaves a managed
        // DoctorProfile pointing at a transient User, and the flush fails. Removing
        // the profile through JPA first keeps the persistence context honest.
        // Working hours and leave rows cascade from doctor_profiles in the schema.
        doctorRepository.delete(doctor);
        doctorRepository.flush();
        userRepository.delete(user);

        log.info("Deleted doctor {} ({}) - no appointment history", doctorId, user.getEmail());
    }

    @Transactional
    public void removeLeave(UUID doctorId, LocalDate date) {
        DoctorLeave leave = leaveRepository.findByDoctorIdAndLeaveDate(doctorId, date)
                .orElseThrow(() -> new NotFoundException(
                        "No leave recorded for that doctor on " + date));
        // Deliberately does not un-cancel the appointments. Those patients have
        // already been told; silently reinstating them would be worse than
        // leaving the slots open for rebooking.
        leaveRepository.delete(leave);
    }

    // -----------------------------------------------------------------
    // Internals
    // -----------------------------------------------------------------

    private List<DoctorWorkingHours> persistWorkingHours(DoctorProfile doctor,
                                                         List<WorkingHoursRequest> blocks) {
        validateNoOverlaps(blocks);
        List<DoctorWorkingHours> saved = new ArrayList<>();
        for (WorkingHoursRequest block : blocks) {
            if (!block.endTime().isAfter(block.startTime())) {
                throw new AppException(ErrorCode.INVALID_REQUEST,
                        "Working hours must end after they start (" + block.dayOfWeek() + ")");
            }
            saved.add(workingHoursRepository.save(DoctorWorkingHours.of(
                    doctor, block.dayOfWeek(), block.startTime(), block.endTime())));
        }
        return saved;
    }

    /**
     * Rejects overlapping blocks on the same day. Two overlapping sessions would
     * make the availability engine emit the same slot twice.
     */
    private void validateNoOverlaps(List<WorkingHoursRequest> blocks) {
        for (int i = 0; i < blocks.size(); i++) {
            for (int j = i + 1; j < blocks.size(); j++) {
                WorkingHoursRequest a = blocks.get(i);
                WorkingHoursRequest b = blocks.get(j);
                if (a.dayOfWeek() == b.dayOfWeek()
                        && a.startTime().isBefore(b.endTime())
                        && b.startTime().isBefore(a.endTime())) {
                    throw new AppException(ErrorCode.INVALID_REQUEST,
                            "Working hours overlap on " + a.dayOfWeek());
                }
            }
        }
    }

    private String nullToBlank(String value) {
        return (value == null) ? "" : value.trim();
    }
}
