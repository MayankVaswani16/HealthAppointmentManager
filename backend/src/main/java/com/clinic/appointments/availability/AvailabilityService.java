package com.clinic.appointments.availability;

import com.clinic.appointments.appointment.Appointment;
import com.clinic.appointments.appointment.AppointmentRepository;
import com.clinic.appointments.availability.dto.AvailabilityDtos.AvailabilityResponse;
import com.clinic.appointments.availability.dto.AvailabilityDtos.DayAvailability;
import com.clinic.appointments.availability.dto.AvailabilityDtos.SlotView;
import com.clinic.appointments.common.exception.AppException;
import com.clinic.appointments.common.exception.ErrorCode;
import com.clinic.appointments.common.exception.NotFoundException;
import com.clinic.appointments.config.AppProperties;
import com.clinic.appointments.doctor.DoctorLeave;
import com.clinic.appointments.doctor.DoctorLeaveRepository;
import com.clinic.appointments.doctor.DoctorProfile;
import com.clinic.appointments.doctor.DoctorProfileRepository;
import com.clinic.appointments.doctor.DoctorWorkingHours;
import com.clinic.appointments.doctor.DoctorWorkingHoursRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Computes bookable slots on demand.
 *
 * Slots are deliberately never stored. Materialising a slots table would mean
 * regenerating rows every time a doctor edits their hours or slot duration, and
 * would leave the grid and the working-hours template able to disagree. Instead
 * availability is derived each time it is asked for:
 *
 *   working hours template
 *     - leave days
 *     - live appointments (HELD or CONFIRMED)
 *     - slots too soon to book
 *     = what the patient sees
 *
 * The only persisted rows are actual appointments.
 */
@Service
@RequiredArgsConstructor
public class AvailabilityService {

    private static final DateTimeFormatter LOCAL_TIME_LABEL = DateTimeFormatter.ofPattern("HH:mm");
    /** Guards against a caller asking for a years-wide window in one request. */
    private static final int MAX_WINDOW_DAYS = 62;

    private final DoctorProfileRepository doctorRepository;
    private final DoctorWorkingHoursRepository workingHoursRepository;
    private final DoctorLeaveRepository leaveRepository;
    private final AppointmentRepository appointmentRepository;
    private final AppProperties appProperties;

    @Transactional(readOnly = true)
    public AvailabilityResponse getAvailability(UUID doctorId, LocalDate from, LocalDate to) {
        DoctorProfile doctor = doctorRepository.findByIdWithUser(doctorId)
                .orElseThrow(() -> new NotFoundException("Doctor", doctorId));

        validateWindow(from, to);

        ZoneId zone = clinicZone();
        Instant windowStart = from.atStartOfDay(zone).toInstant();
        Instant windowEnd = to.plusDays(1).atStartOfDay(zone).toInstant();

        // Three queries for the whole window, not three per day.
        Map<Integer, List<DoctorWorkingHours>> hoursByDay =
                workingHoursRepository.findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(doctorId)
                        .stream()
                        .collect(Collectors.groupingBy(DoctorWorkingHours::getDayOfWeek));

        Map<LocalDate, String> leaveByDate =
                leaveRepository.findByDoctorIdAndLeaveDateBetweenOrderByLeaveDate(doctorId, from, to)
                        .stream()
                        .collect(Collectors.toMap(DoctorLeave::getLeaveDate,
                                leave -> leave.getReason() == null ? "" : leave.getReason(),
                                (a, b) -> a));

        List<Appointment> taken =
                appointmentRepository.findLiveInWindow(doctorId, windowStart, windowEnd);

        List<DayAvailability> days = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            days.add(buildDay(doctor, date, zone, hoursByDay, leaveByDate, taken));
        }

        return new AvailabilityResponse(
                doctor.getId(),
                doctor.getUser().getFullName(),
                doctor.getSpecialisation(),
                doctor.getSlotDurationMin(),
                zone.getId(),
                days);
    }

    private DayAvailability buildDay(DoctorProfile doctor,
                                     LocalDate date,
                                     ZoneId zone,
                                     Map<Integer, List<DoctorWorkingHours>> hoursByDay,
                                     Map<LocalDate, String> leaveByDate,
                                     List<Appointment> taken) {

        if (leaveByDate.containsKey(date)) {
            String reason = leaveByDate.get(date);
            return new DayAvailability(date, true,
                    reason.isBlank() ? null : reason, List.of());
        }

        List<DoctorWorkingHours> blocks =
                hoursByDay.getOrDefault(date.getDayOfWeek().getValue(), List.of());
        if (blocks.isEmpty()) {
            return new DayAvailability(date, false, null, List.of());
        }

        Instant earliestBookable = Instant.now().plus(appProperties.booking().minNotice());
        Duration duration = doctor.slotDuration();
        Duration stride = doctor.slotStride();

        List<SlotView> slots = new ArrayList<>();
        for (DoctorWorkingHours block : blocks) {
            slots.addAll(slotsInBlock(block, date, zone, duration, stride, earliestBookable, taken));
        }
        slots.sort((a, b) -> a.startsAt().compareTo(b.startsAt()));

        return new DayAvailability(date, false, null, slots);
    }

    /**
     * Walks one working-hours block, emitting a slot every stride until the next
     * slot would run past the end of the block. A partial slot at the end of a
     * session is never offered.
     */
    private List<SlotView> slotsInBlock(DoctorWorkingHours block,
                                        LocalDate date,
                                        ZoneId zone,
                                        Duration duration,
                                        Duration stride,
                                        Instant earliestBookable,
                                        List<Appointment> taken) {

        List<SlotView> slots = new ArrayList<>();
        LocalDateTime blockEnd = LocalDateTime.of(date, block.getEndTime());
        LocalDateTime cursor = LocalDateTime.of(date, block.getStartTime());

        while (!cursor.plus(duration).isAfter(blockEnd)) {
            // Resolving through the zone here is what handles DST correctly:
            // on a spring-forward day the invalid local times simply do not map
            // to a distinct instant, and the grid stays consistent.
            Instant startsAt = cursor.atZone(zone).toInstant();
            Instant endsAt = startsAt.plus(duration);

            boolean bookable = !startsAt.isBefore(earliestBookable) && !overlapsTaken(startsAt, endsAt, taken);

            slots.add(new SlotView(
                    startsAt,
                    endsAt,
                    cursor.toLocalTime().format(LOCAL_TIME_LABEL),
                    bookable));

            cursor = cursor.plus(stride);
        }
        return slots;
    }

    /**
     * Half-open overlap test, matching the tstzrange bounds the database
     * exclusion constraint uses. Back-to-back slots do not collide.
     */
    private boolean overlapsTaken(Instant startsAt, Instant endsAt, List<Appointment> taken) {
        for (Appointment appointment : taken) {
            if (appointment.getStartsAt().isBefore(endsAt)
                    && appointment.getEndsAt().isAfter(startsAt)) {
                return true;
            }
        }
        return false;
    }

    private void validateWindow(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new AppException(ErrorCode.INVALID_REQUEST, "End date is before start date");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_WINDOW_DAYS) {
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "Availability can be requested for at most " + MAX_WINDOW_DAYS + " days at a time");
        }
        LocalDate horizon = LocalDate.now(clinicZone())
                .plusDays(appProperties.booking().maxAdvanceDays());
        if (from.isAfter(horizon)) {
            throw new AppException(ErrorCode.BOOKING_TOO_FAR_AHEAD);
        }
    }

    public ZoneId clinicZone() {
        return ZoneId.of(appProperties.clinicTimezone());
    }

    /**
     * Confirms a requested start time is a real slot on this doctor grid, and
     * returns its end. The booking path calls this before inserting, so a client
     * cannot post an arbitrary timestamp and land off-grid.
     */
    @Transactional(readOnly = true)
    public Instant resolveSlotEnd(DoctorProfile doctor, Instant startsAt) {
        ZoneId zone = clinicZone();
        LocalDateTime local = LocalDateTime.ofInstant(startsAt, zone);
        LocalDate date = local.toLocalDate();

        if (leaveRepository.existsByDoctorIdAndLeaveDate(doctor.getId(), date)) {
            throw new AppException(ErrorCode.DOCTOR_ON_LEAVE);
        }

        List<DoctorWorkingHours> blocks = workingHoursRepository
                .findByDoctorIdAndDayOfWeek(doctor.getId(), date.getDayOfWeek().getValue());
        if (blocks.isEmpty()) {
            throw new AppException(ErrorCode.DOCTOR_NOT_WORKING);
        }

        Duration duration = doctor.slotDuration();
        Duration stride = doctor.slotStride();
        LocalTime target = local.toLocalTime();

        for (DoctorWorkingHours block : blocks) {
            LocalDateTime blockEnd = LocalDateTime.of(date, block.getEndTime());
            LocalDateTime cursor = LocalDateTime.of(date, block.getStartTime());
            while (!cursor.plus(duration).isAfter(blockEnd)) {
                if (cursor.toLocalTime().equals(target)) {
                    return startsAt.plus(duration);
                }
                cursor = cursor.plus(stride);
            }
        }
        throw new AppException(ErrorCode.SLOT_NOT_ON_GRID);
    }

    /** Convenience for callers that only have the id. */
    @Transactional(readOnly = true)
    public Map<UUID, DoctorProfile> loadDoctors(List<UUID> ids) {
        return doctorRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(DoctorProfile::getId, Function.identity()));
    }

    /** Exposed for the booking service, which needs the same map keyed by date. */
    Map<LocalDate, String> leaveMap(UUID doctorId, LocalDate from, LocalDate to) {
        Map<LocalDate, String> map = new HashMap<>();
        leaveRepository.findByDoctorIdAndLeaveDateBetweenOrderByLeaveDate(doctorId, from, to)
                .forEach(leave -> map.put(leave.getLeaveDate(),
                        leave.getReason() == null ? "" : leave.getReason()));
        return map;
    }
}
