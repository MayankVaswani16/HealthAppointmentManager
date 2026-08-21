package com.clinic.appointments.appointment;

import com.clinic.appointments.appointment.dto.BookingDtos.ConfirmBookingRequest;
import com.clinic.appointments.appointment.dto.BookingDtos.SymptomFormRequest;
import com.clinic.appointments.availability.AvailabilityService;
import com.clinic.appointments.common.exception.AppException;
import com.clinic.appointments.common.exception.ErrorCode;
import com.clinic.appointments.common.exception.NotFoundException;
import com.clinic.appointments.config.AppProperties;
import com.clinic.appointments.doctor.DoctorProfile;
import com.clinic.appointments.doctor.DoctorProfileRepository;
import com.clinic.appointments.notification.NotificationService;
import com.clinic.appointments.notification.NotificationTemplate;
import com.clinic.appointments.patient.PatientProfile;
import com.clinic.appointments.patient.PatientProfileRepository;
import com.clinic.appointments.symptom.SymptomSubmission;
import com.clinic.appointments.symptom.SymptomSubmissionRepository;
import com.clinic.appointments.user.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The booking lifecycle: hold, confirm, cancel, reschedule.
 *
 * <h2>How double-booking is prevented</h2>
 * Three layers, in order, and each exists because the one below it is not
 * enough on its own:
 * <ol>
 *   <li><b>Advisory lock.</b> {@code pg_advisory_xact_lock} keyed on doctor and
 *       slot makes concurrent bookers queue rather than race. Without it the
 *       database still produces a correct outcome, but every loser burns a
 *       transaction rollback.</li>
 *   <li><b>Validation inside the lock.</b> Working hours, leave, grid alignment
 *       and notice period are checked while the lock is held, so two requests
 *       cannot both pass validation for the same slot.</li>
 *   <li><b>Database constraints.</b> The partial unique index and the GiST
 *       exclusion constraints are the actual guarantee. Application code can be
 *       bypassed or deployed wrong; the constraints cannot.</li>
 * </ol>
 * A constraint violation is an <em>expected</em> outcome under contention, not
 * a bug: {@code GlobalExceptionHandler} maps it to 409 SLOT_ALREADY_TAKEN.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingService {

    private final AppointmentRepository appointmentRepository;
    private final DoctorProfileRepository doctorRepository;
    private final PatientProfileRepository patientRepository;
    private final SymptomSubmissionRepository symptomRepository;
    private final AvailabilityService availabilityService;
    private final NotificationService notificationService;
    private final ApplicationEventPublisher eventPublisher;
    private final AppProperties appProperties;

    private static final DateTimeFormatter HUMAN_DATE_TIME =
            DateTimeFormatter.ofPattern("EEEE d MMMM yyyy 'at' h:mm a");

    // -----------------------------------------------------------------
    // Hold
    // -----------------------------------------------------------------

    /**
     * Reserves a slot for the configured hold window.
     *
     * The row is inserted as HELD, which means it immediately occupies the
     * unique index and blocks every other booker — before the patient has typed
     * a single symptom. That is the whole point of the hold: without it, two
     * patients can both spend five minutes on the form and only one can win.
     */
    @Transactional
    public Appointment holdSlot(UUID doctorId, UUID patientUserId, Instant startsAt) {
        DoctorProfile doctor = doctorRepository.findByIdWithUser(doctorId)
                .orElseThrow(() -> new NotFoundException("Doctor", doctorId));
        if (!doctor.isActive()) {
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "That doctor is not currently accepting appointments");
        }

        PatientProfile patient = patientRepository.findByUserId(patientUserId)
                .orElseThrow(() -> new NotFoundException(
                        "No patient profile exists for the signed-in account"));

        validateBookingWindow(startsAt);

        // Serialise everyone competing for this exact doctor and slot. Released
        // automatically when the transaction ends, so there is no unlock to forget.
        appointmentRepository.acquireSlotLock(doctorId, startsAt.getEpochSecond());

        // Confirms the requested time is genuinely on this doctor grid, and that
        // the day is a working day and not a leave day. Runs inside the lock so
        // two requests cannot both pass.
        Instant endsAt = availabilityService.resolveSlotEnd(doctor, startsAt);

        Appointment appointment = Appointment.hold(
                doctor, patient, startsAt,
                Duration.between(startsAt, endsAt),
                appProperties.booking().holdDuration());

        // saveAndFlush, not save: the constraint violation must surface here,
        // where the handler can turn it into a 409, rather than at commit time.
        Appointment held = appointmentRepository.saveAndFlush(appointment);
        log.info("Held slot {} with doctor {} for patient {}", startsAt, doctorId, patient.getId());
        return held;
    }

    // -----------------------------------------------------------------
    // Confirm
    // -----------------------------------------------------------------

    /**
     * Turns a hold into a booking, attaching the symptom form.
     *
     * Everything that touches the outside world — email, calendar, the LLM — is
     * deferred: notifications go to the outbox, and summary generation is an
     * after-commit event. The transaction contains database writes only.
     */
    @Transactional
    public Appointment confirmBooking(UUID appointmentId, UUID patientUserId,
                                      ConfirmBookingRequest request) {

        Appointment appointment = appointmentRepository.findByIdWithParties(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment", appointmentId));

        if (!appointment.belongsToPatientUser(patientUserId)) {
            throw new AppException(ErrorCode.FORBIDDEN, "That appointment is not yours");
        }
        if (symptomRepository.existsByAppointmentId(appointmentId)) {
            throw new AppException(ErrorCode.SYMPTOMS_ALREADY_SUBMITTED);
        }

        SymptomFormRequest form = request.symptoms();
        SymptomSubmission submission = symptomRepository.save(SymptomSubmission.create(
                appointment,
                form.description(),
                form.durationDays(),
                form.severity(),
                form.existingConditions(),
                form.currentMedications(),
                form.allergies()));

        // Throws HOLD_EXPIRED if the hold lapsed between the two requests. The
        // entity checks this itself rather than trusting the sweeper to have run.
        appointment.confirm();
        appointment.setReasonForVisit(request.reasonForVisit());

        queueBookingNotifications(appointment);
        eventPublisher.publishEvent(
                new AppointmentConfirmedEvent(appointment.getId(), submission.getId()));

        log.info("Confirmed appointment {}", appointmentId);
        return appointment;
    }

    // -----------------------------------------------------------------
    // Cancel
    // -----------------------------------------------------------------

    @Transactional
    public Appointment cancel(UUID appointmentId, UUID callerUserId, Role callerRole, String note) {
        Appointment appointment = appointmentRepository.findByIdWithParties(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment", appointmentId));

        boolean isOwner = switch (callerRole) {
            case PATIENT -> appointment.belongsToPatientUser(callerUserId);
            case DOCTOR -> appointment.belongsToDoctorUser(callerUserId);
            case ADMIN -> true;
        };
        if (!isOwner) {
            throw new AppException(ErrorCode.FORBIDDEN, "That appointment is not yours to cancel");
        }

        CancellationReason reason = switch (callerRole) {
            case PATIENT -> CancellationReason.PATIENT_REQUEST;
            case DOCTOR, ADMIN -> CancellationReason.ADMIN_ACTION;
        };

        appointment.cancel(reason, note);
        queueCancellationNotifications(appointment, reason, note);

        log.info("Cancelled appointment {} by {}", appointmentId, callerRole);
        return appointment;
    }

    /**
     * Moves an appointment to a new slot.
     *
     * Implemented as cancel-then-book rather than an in-place update so the
     * original row stays in history, and so the new slot goes through exactly
     * the same locking and constraint path as any other booking. The old
     * appointment is cancelled first, inside the same transaction, which also
     * frees its slot for whoever wants it.
     */
    @Transactional
    public Appointment reschedule(UUID appointmentId, UUID patientUserId, Instant newStartsAt) {
        Appointment original = appointmentRepository.findByIdWithParties(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment", appointmentId));

        if (!original.belongsToPatientUser(patientUserId)) {
            throw new AppException(ErrorCode.FORBIDDEN, "That appointment is not yours");
        }
        if (!original.isLive()) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Only an upcoming appointment can be rescheduled");
        }

        DoctorProfile doctor = original.getDoctor();
        validateBookingWindow(newStartsAt);

        original.cancel(CancellationReason.RESCHEDULED, "Moved to a new time");
        // Flush the cancellation before inserting, so the old row has already
        // left the partial index and cannot collide with the replacement.
        appointmentRepository.flush();

        appointmentRepository.acquireSlotLock(doctor.getId(), newStartsAt.getEpochSecond());
        Instant endsAt = availabilityService.resolveSlotEnd(doctor, newStartsAt);

        Appointment replacement = Appointment.hold(
                doctor, original.getPatient(), newStartsAt,
                Duration.between(newStartsAt, endsAt),
                appProperties.booking().holdDuration());
        replacement.linkRescheduledFrom(original);
        replacement.setReasonForVisit(original.getReasonForVisit());

        Appointment saved = appointmentRepository.saveAndFlush(replacement);
        saved.confirm();

        queueRescheduleNotifications(original, saved);
        log.info("Rescheduled appointment {} to {} as {}", appointmentId, newStartsAt, saved.getId());
        return saved;
    }

    // -----------------------------------------------------------------
    // Hold expiry
    // -----------------------------------------------------------------

    /**
     * Releases holds whose window has passed.
     *
     * This is a safety net, not the primary mechanism: {@code confirm()} checks
     * expiry itself, so a stale hold can never be confirmed even if this has not
     * run. What the sweeper adds is freeing the slot for other patients rather
     * than leaving it blocked until someone tries to use it.
     *
     * Silent by design — an abandoned booking flow is not worth an email.
     */
    @Transactional
    public int releaseExpiredHolds(int batchSize) {
        List<Appointment> expired = appointmentRepository.findExpiredHolds(
                Instant.now(), PageRequest.of(0, batchSize));

        expired.forEach(appointment ->
                appointment.cancel(CancellationReason.HOLD_EXPIRED, "Reservation window elapsed"));

        if (!expired.isEmpty()) {
            log.info("Released {} expired hold(s)", expired.size());
        }
        return expired.size();
    }

    // -----------------------------------------------------------------
    // Internals
    // -----------------------------------------------------------------

    private void validateBookingWindow(Instant startsAt) {
        Instant now = Instant.now();
        if (startsAt.isBefore(now.plus(appProperties.booking().minNotice()))) {
            throw new AppException(ErrorCode.BOOKING_TOO_SOON);
        }
        LocalDate horizon = LocalDate.now(availabilityService.clinicZone())
                .plusDays(appProperties.booking().maxAdvanceDays());
        LocalDate target = startsAt.atZone(availabilityService.clinicZone()).toLocalDate();
        if (target.isAfter(horizon)) {
            throw new AppException(ErrorCode.BOOKING_TOO_FAR_AHEAD);
        }
    }

    private void queueBookingNotifications(Appointment appointment) {
        Map<String, Object> payload = basePayload(appointment);

        notificationService.enqueueEmail(
                NotificationTemplate.BOOKING_CONFIRMED_PATIENT,
                appointment.getPatient().getUser().getEmail(),
                payload,
                "booking-confirmed-patient:" + appointment.getId());

        notificationService.enqueueEmail(
                NotificationTemplate.BOOKING_CONFIRMED_DOCTOR,
                appointment.getDoctor().getUser().getEmail(),
                payload,
                "booking-confirmed-doctor:" + appointment.getId());

        // Calendar events for both parties, per the brief. Queued rather than
        // called, so a Google outage cannot fail the booking.
        notificationService.enqueueCalendar(
                NotificationService.CalendarOperation.CREATE_EVENT,
                appointment.getPatient().getUser().getId(),
                payload,
                "calendar-create-patient:" + appointment.getId());

        notificationService.enqueueCalendar(
                NotificationService.CalendarOperation.CREATE_EVENT,
                appointment.getDoctor().getUser().getId(),
                payload,
                "calendar-create-doctor:" + appointment.getId());
    }

    private void queueCancellationNotifications(Appointment appointment,
                                                CancellationReason reason, String note) {
        if (!reason.warrantsPatientNotification()) {
            return;
        }
        Map<String, Object> payload = basePayload(appointment);
        payload.put("cancellationNote", note == null ? "" : note);
        payload.put("cancellationReason", reason.name());

        notificationService.enqueueEmail(
                NotificationTemplate.APPOINTMENT_CANCELLED_PATIENT,
                appointment.getPatient().getUser().getEmail(),
                payload,
                "cancelled-patient:" + appointment.getId());

        notificationService.enqueueEmail(
                NotificationTemplate.APPOINTMENT_CANCELLED_DOCTOR,
                appointment.getDoctor().getUser().getEmail(),
                payload,
                "cancelled-doctor:" + appointment.getId());

        // Remove the calendar entries we created at booking time.
        notificationService.enqueueCalendar(
                NotificationService.CalendarOperation.DELETE_EVENT,
                appointment.getPatient().getUser().getId(),
                payload,
                "calendar-delete-patient:" + appointment.getId());

        notificationService.enqueueCalendar(
                NotificationService.CalendarOperation.DELETE_EVENT,
                appointment.getDoctor().getUser().getId(),
                payload,
                "calendar-delete-doctor:" + appointment.getId());
    }

    private void queueRescheduleNotifications(Appointment original, Appointment replacement) {
        Map<String, Object> payload = basePayload(replacement);
        payload.put("previousStartsAt", formatForHumans(original.getStartsAt()));

        notificationService.enqueueEmail(
                NotificationTemplate.APPOINTMENT_RESCHEDULED_PATIENT,
                replacement.getPatient().getUser().getEmail(),
                payload,
                "rescheduled-patient:" + replacement.getId());

        notificationService.enqueueCalendar(
                NotificationService.CalendarOperation.DELETE_EVENT,
                replacement.getPatient().getUser().getId(),
                basePayload(original),
                "calendar-delete-patient:" + original.getId());

        notificationService.enqueueCalendar(
                NotificationService.CalendarOperation.CREATE_EVENT,
                replacement.getPatient().getUser().getId(),
                payload,
                "calendar-create-patient:" + replacement.getId());
    }

    /**
     * Snapshot of everything a template or calendar event needs.
     *
     * Captured now rather than re-read at dispatch time, so the message reflects
     * what was true when it was triggered even if the appointment changes before
     * the worker gets to it.
     */
    private Map<String, Object> basePayload(Appointment appointment) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("appointmentId", appointment.getId().toString());
        payload.put("patientName", appointment.getPatient().getUser().getFullName());
        payload.put("patientEmail", appointment.getPatient().getUser().getEmail());
        payload.put("doctorName", appointment.getDoctor().getUser().getFullName());
        payload.put("doctorEmail", appointment.getDoctor().getUser().getEmail());
        payload.put("specialisation", appointment.getDoctor().getSpecialisation());
        payload.put("startsAt", appointment.getStartsAt().toString());
        payload.put("endsAt", appointment.getEndsAt().toString());
        payload.put("startsAtLocal", formatForHumans(appointment.getStartsAt()));
        payload.put("timezone", availabilityService.clinicZone().getId());
        payload.put("reasonForVisit",
                appointment.getReasonForVisit() == null ? "" : appointment.getReasonForVisit());
        return payload;
    }

    private String formatForHumans(Instant instant) {
        ZoneId zone = availabilityService.clinicZone();
        return HUMAN_DATE_TIME.format(instant.atZone(zone));
    }
}
