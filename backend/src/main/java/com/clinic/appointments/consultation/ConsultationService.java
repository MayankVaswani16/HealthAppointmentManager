package com.clinic.appointments.consultation;

import com.clinic.appointments.appointment.Appointment;
import com.clinic.appointments.appointment.AppointmentRepository;
import com.clinic.appointments.appointment.AppointmentStatus;
import com.clinic.appointments.availability.AvailabilityService;
import com.clinic.appointments.common.exception.AppException;
import com.clinic.appointments.common.exception.ErrorCode;
import com.clinic.appointments.common.exception.NotFoundException;
import com.clinic.appointments.consultation.dto.ConsultationDtos.ConsultationView;
import com.clinic.appointments.consultation.dto.ConsultationDtos.PatientVisitSummary;
import com.clinic.appointments.consultation.dto.ConsultationDtos.PrescriptionRequest;
import com.clinic.appointments.consultation.dto.ConsultationDtos.RecordConsultationRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * The post-visit half of the clinical workflow.
 *
 * <p>Recording a consultation does four things atomically: stores the notes and
 * prescriptions, closes the appointment, materialises every medication reminder,
 * and queues the patient's summary email. Either all of it happens or none of
 * it — there is no state where a patient has a prescription but no reminders, or
 * reminders for a consultation that failed to save.
 *
 * <p>The one thing deliberately outside the transaction is the LLM call, which
 * runs after commit. A model outage must never stop a doctor recording notes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConsultationService {

    private final ConsultationRepository consultationRepository;
    private final PostVisitSummaryRepository summaryRepository;
    private final MedicationReminderRepository reminderRepository;
    private final AppointmentRepository appointmentRepository;
    private final AvailabilityService availabilityService;
    private final ApplicationEventPublisher eventPublisher;
    private final PostVisitSummaryGenerator summaryGenerator;

    // -----------------------------------------------------------------
    // Write
    // -----------------------------------------------------------------

    @Transactional
    public ConsultationView recordConsultation(UUID doctorUserId, UUID appointmentId,
                                               RecordConsultationRequest request) {

        Appointment appointment = appointmentRepository.findByIdWithParties(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment", appointmentId));

        if (!appointment.belongsToDoctorUser(doctorUserId)) {
            throw new AppException(ErrorCode.FORBIDDEN, "That appointment is not on your schedule");
        }
        if (consultationRepository.existsByAppointmentId(appointmentId)) {
            throw new AppException(ErrorCode.CONSULTATION_ALREADY_RECORDED);
        }
        if (appointment.getStatus() != AppointmentStatus.CONFIRMED) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Notes can only be recorded for a confirmed appointment, but this one is "
                            + appointment.getStatus().name().toLowerCase());
        }

        Consultation consultation = Consultation.create(
                appointment,
                request.clinicalNotes(),
                blankToNull(request.diagnosis()),
                request.followUpDate());

        if (request.prescriptions() != null) {
            for (PrescriptionRequest rx : request.prescriptions()) {
                consultation.addPrescription(Prescription.create(
                        rx.medicationName().trim(),
                        rx.dosage().trim(),
                        rx.frequency(),
                        rx.durationDays(),
                        blankToNull(rx.instructions())));
            }
        }
        consultationRepository.save(consultation);

        // The visit is now closed. Doing this here rather than on a timer means
        // completion reflects the doctor actually writing it up, not the clock
        // passing the appointment end time.
        appointment.complete();

        long reminders = scheduleReminders(consultation);

        eventPublisher.publishEvent(
                new ConsultationRecordedEvent(consultation.getId(), appointmentId));

        log.info("Recorded consultation {} for appointment {} with {} prescription(s) "
                        + "and {} reminder(s)",
                consultation.getId(), appointmentId,
                consultation.getPrescriptions().size(), reminders);

        return ConsultationView.of(consultation, null, reminders);
    }

    /**
     * Expands every prescription into concrete reminder rows.
     *
     * <p>Returns the count so the doctor's UI can confirm what was set up —
     * "12 reminders scheduled" is a far better acknowledgement than silence, and
     * makes a misconfigured frequency obvious immediately rather than when the
     * patient does not get reminded.
     */
    private long scheduleReminders(Consultation consultation) {
        ZoneId zone = availabilityService.clinicZone();
        Instant from = Instant.now();
        long created = 0;

        for (Prescription rx : consultation.getPrescriptions()) {
            List<Instant> schedule = rx.doseSchedule(zone, from);
            for (Instant due : schedule) {
                reminderRepository.save(MedicationReminder.scheduled(
                        rx, consultation.getAppointment().getPatient(), due));
                created++;
            }
            if (!rx.getFrequency().isScheduled()) {
                log.debug("No reminders for {} - taken as needed", rx.getMedicationName());
            }
        }
        return created;
    }

    // -----------------------------------------------------------------
    // Read
    // -----------------------------------------------------------------

    @Transactional(readOnly = true)
    public ConsultationView forDoctor(UUID doctorUserId, UUID appointmentId) {
        Consultation consultation = consultationRepository
                .findByAppointmentIdWithDetail(appointmentId)
                .orElseThrow(() -> new NotFoundException(
                        "No consultation recorded for appointment " + appointmentId));

        if (!consultation.getAppointment().belongsToDoctorUser(doctorUserId)) {
            throw new AppException(ErrorCode.FORBIDDEN, "That consultation is not yours");
        }

        PostVisitSummary summary = summaryRepository
                .findByConsultationId(consultation.getId()).orElse(null);
        long reminders = reminderRepository.countForConsultation(
                consultation.getId(), MedicationReminder.Status.PENDING);

        return ConsultationView.of(consultation, summary, reminders);
    }

    @Transactional(readOnly = true)
    public PatientVisitSummary forPatient(UUID patientUserId, UUID appointmentId) {
        Consultation consultation = consultationRepository
                .findByAppointmentIdWithDetail(appointmentId)
                .orElseThrow(() -> new NotFoundException(
                        "No visit summary is available for appointment " + appointmentId));

        if (!consultation.getAppointment().belongsToPatientUser(patientUserId)) {
            throw new AppException(ErrorCode.FORBIDDEN, "That visit is not yours");
        }

        PostVisitSummary summary = summaryRepository
                .findByConsultationId(consultation.getId()).orElse(null);

        return PatientVisitSummary.of(consultation, summary);
    }

    /**
     * Retries summary generation for a consultation whose summary fell back.
     * Synchronous: the doctor pressed a button and wants to know if it worked.
     */
    @Transactional
    public ConsultationView regenerateSummary(UUID doctorUserId, UUID appointmentId) {
        ConsultationView current = forDoctor(doctorUserId, appointmentId);
        summaryGenerator.regenerate(current.id());
        return forDoctor(doctorUserId, appointmentId);
    }

    private String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
