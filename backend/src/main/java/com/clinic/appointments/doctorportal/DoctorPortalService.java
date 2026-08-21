package com.clinic.appointments.doctorportal;

import com.clinic.appointments.appointment.Appointment;
import com.clinic.appointments.appointment.AppointmentRepository;
import com.clinic.appointments.availability.AvailabilityService;
import com.clinic.appointments.common.exception.AppException;
import com.clinic.appointments.common.exception.ErrorCode;
import com.clinic.appointments.common.exception.NotFoundException;
import com.clinic.appointments.doctorportal.dto.DoctorPortalDtos.PreVisitBriefing;
import com.clinic.appointments.doctorportal.dto.DoctorPortalDtos.ScheduleEntry;
import com.clinic.appointments.llm.PreVisitSummary;
import com.clinic.appointments.llm.PreVisitSummaryGenerator;
import com.clinic.appointments.llm.PreVisitSummaryRepository;
import com.clinic.appointments.symptom.SymptomSubmission;
import com.clinic.appointments.symptom.SymptomSubmissionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Read-side for the doctor portal.
 *
 * Every method takes the caller's user id and checks ownership against the
 * appointment. Route-level security only establishes that the caller is
 * <em>a</em> doctor; making sure they are <em>this patient's</em> doctor needs
 * the data, so it belongs here rather than in the security config.
 */
@Service
@RequiredArgsConstructor
public class DoctorPortalService {

    private final AppointmentRepository appointmentRepository;
    private final SymptomSubmissionRepository symptomRepository;
    private final PreVisitSummaryRepository summaryRepository;
    private final PreVisitSummaryGenerator summaryGenerator;
    private final AvailabilityService availabilityService;

    /**
     * The doctor's day.
     *
     * Summaries are fetched in one batch keyed by appointment rather than one
     * query per row — a full clinic day is easily thirty appointments, and this
     * is the screen a doctor opens every morning.
     */
    @Transactional(readOnly = true)
    public List<ScheduleEntry> schedule(UUID doctorUserId, LocalDate date) {
        ZoneId zone = availabilityService.clinicZone();
        Instant from = date.atStartOfDay(zone).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(zone).toInstant();

        List<Appointment> appointments =
                appointmentRepository.findForDoctorUserBetween(doctorUserId, from, to);

        // One query for every summary on the day, not one per appointment.
        List<UUID> appointmentIds = appointments.stream().map(Appointment::getId).toList();
        Map<UUID, PreVisitSummary> summaries = appointmentIds.isEmpty()
                ? Map.of()
                : summaryRepository.findByAppointmentIdIn(appointmentIds).stream()
                        .collect(Collectors.toMap(
                                s -> s.getAppointment().getId(), Function.identity()));

        return appointments.stream()
                .map(appointment -> {
                    PreVisitSummary summary = summaries.get(appointment.getId());
                    return new ScheduleEntry(
                            appointment.getId(),
                            appointment.getStartsAt(),
                            appointment.getEndsAt(),
                            appointment.getStatus(),
                            appointment.getPatient().getUser().getFullName(),
                            appointment.getReasonForVisit(),
                            summary == null ? null : summary.getUrgencyLevel(),
                            summary != null,
                            summary != null && summary.isFallback());
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public PreVisitBriefing preVisitBriefing(UUID doctorUserId, UUID appointmentId) {
        Appointment appointment = loadOwned(doctorUserId, appointmentId);
        SymptomSubmission symptoms = symptomRepository.findByAppointmentId(appointmentId)
                .orElse(null);
        PreVisitSummary summary = summaryRepository.findByAppointmentId(appointmentId)
                .orElse(null);
        return PreVisitBriefing.of(appointment, symptoms, summary);
    }

    /**
     * Re-runs generation for a summary that previously fell back.
     *
     * Synchronous on purpose: the doctor pressed a button and is waiting to see
     * whether it worked, so returning immediately with "maybe check again later"
     * would be worse than a few seconds of latency.
     */
    @Transactional
    public PreVisitBriefing regenerateSummary(UUID doctorUserId, UUID appointmentId) {
        loadOwned(doctorUserId, appointmentId);
        summaryGenerator.regenerate(appointmentId);
        return preVisitBriefing(doctorUserId, appointmentId);
    }

    private Appointment loadOwned(UUID doctorUserId, UUID appointmentId) {
        Appointment appointment = appointmentRepository.findByIdWithParties(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment", appointmentId));
        if (!appointment.belongsToDoctorUser(doctorUserId)) {
            throw new AppException(ErrorCode.FORBIDDEN, "That appointment is not on your schedule");
        }
        return appointment;
    }
}
