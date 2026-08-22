package com.clinic.appointments.calendar;

import com.clinic.appointments.appointment.Appointment;
import com.clinic.appointments.appointment.AppointmentRepository;
import com.clinic.appointments.calendar.GoogleCalendarClient.EventDetails;
import com.clinic.appointments.calendar.GoogleOAuthService.CalendarAuthorisationRevokedException;
import com.clinic.appointments.notification.NotificationService.CalendarOperation;
import com.clinic.appointments.notification.OutboxEntry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Performs the calendar operations queued by the booking flow.
 *
 * <p>Invoked from the outbox dispatcher, never from a business transaction, so a Google
 * outage can delay a calendar entry but can never fail a booking. Failures are
 * classified so the outbox knows what to do with them:
 *
 * <ul>
 *   <li><b>Transient</b> (429, 5xx, network) — thrown, so the outbox retries with backoff.</li>
 *   <li><b>Revoked</b> — the user withdrew access. The connection is deleted and the
 *       entry completes rather than retrying five times against a grant that no longer
 *       exists.</li>
 *   <li><b>Not connected</b> — most users never link a calendar. That is a normal
 *       state, not a failure, so the entry completes silently.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CalendarSyncService {

    private final CalendarConnectionRepository connectionRepository;
    private final GoogleOAuthService oauthService;
    private final GoogleCalendarClient calendarClient;
    private final AppointmentRepository appointmentRepository;

    /**
     * @return true when the operation was performed, false when it was skipped for a
     *         reason that is not worth retrying
     */
    @Transactional
    public boolean handle(OutboxEntry entry) {
        if (!oauthService.isEnabled()) {
            log.debug("Google Calendar disabled; skipping {}", entry.getTemplateKey());
            return false;
        }

        UUID userId = UUID.fromString(entry.getRecipient());
        CalendarConnection connection = connectionRepository.findByUserId(userId).orElse(null);
        if (connection == null) {
            // Not an error: linking a calendar is optional.
            log.debug("User {} has no calendar connected; skipping {}", userId, entry.getTemplateKey());
            return false;
        }

        Map<String, Object> payload = entry.getPayload();
        UUID appointmentId = UUID.fromString(String.valueOf(payload.get("appointmentId")));
        Appointment appointment = appointmentRepository.findByIdWithParties(appointmentId)
                .orElse(null);
        if (appointment == null) {
            log.warn("Appointment {} no longer exists; dropping calendar operation", appointmentId);
            return false;
        }

        // Which side of the appointment this entry belongs to, derived from the
        // recipient rather than duplicated into the payload.
        boolean isPatientSide = appointment.getPatient().getUser().getId().equals(userId);

        try {
            String accessToken = oauthService.freshAccessToken(connection);
            CalendarOperation operation = CalendarOperation.valueOf(entry.getTemplateKey());

            switch (operation) {
                case CREATE_EVENT -> {
                    String eventId = calendarClient.createEvent(
                            accessToken, connection.getGoogleCalendarId(),
                            buildDetails(appointment, isPatientSide));
                    // Store it, or the appointment can never be updated or removed.
                    if (isPatientSide) {
                        appointment.setGoogleEventIdPatient(eventId);
                    } else {
                        appointment.setGoogleEventIdDoctor(eventId);
                    }
                }
                case UPDATE_EVENT -> {
                    String eventId = existingEventId(appointment, isPatientSide);
                    if (eventId == null) {
                        // Nothing to update, so create instead. Happens if the original
                        // create failed while the calendar was disconnected.
                        String created = calendarClient.createEvent(
                                accessToken, connection.getGoogleCalendarId(),
                                buildDetails(appointment, isPatientSide));
                        storeEventId(appointment, isPatientSide, created);
                    } else {
                        calendarClient.updateEvent(accessToken, connection.getGoogleCalendarId(),
                                eventId, buildDetails(appointment, isPatientSide));
                    }
                }
                case DELETE_EVENT -> {
                    String eventId = existingEventId(appointment, isPatientSide);
                    if (eventId == null) {
                        log.debug("No stored event id for appointment {}; nothing to delete",
                                appointmentId);
                        return false;
                    }
                    calendarClient.deleteEvent(accessToken, connection.getGoogleCalendarId(), eventId);
                    storeEventId(appointment, isPatientSide, null);
                }
            }

            connection.markSynced();
            log.debug("Calendar {} completed for user {}", entry.getTemplateKey(), userId);
            return true;

        } catch (CalendarAuthorisationRevokedException ex) {
            // Retrying cannot help: the grant is gone until the user reconnects.
            // Removing the stale connection also stops every future queued operation
            // for this user from failing the same way.
            log.warn("Google access revoked for user {}; removing the stored connection", userId);
            connectionRepository.delete(connection);
            return false;
        }
        // CalendarTransientException propagates so the outbox retries with backoff.
    }

    private EventDetails buildDetails(Appointment appointment, boolean isPatientSide) {
        String doctorName = appointment.getDoctor().getUser().getFullName();
        String patientName = appointment.getPatient().getUser().getFullName();
        String specialisation = appointment.getDoctor().getSpecialisation();

        String summary = isPatientSide
                ? "Appointment with " + doctorName
                : "Consultation: " + patientName;

        StringBuilder description = new StringBuilder();
        if (isPatientSide) {
            description.append(doctorName).append(" - ").append(specialisation);
        } else {
            description.append("Patient: ").append(patientName);
        }
        if (appointment.getReasonForVisit() != null && !appointment.getReasonForVisit().isBlank()) {
            description.append("\nReason: ").append(appointment.getReasonForVisit());
        }
        description.append("\n\nBooked through the City Clinic appointment system.");

        return new EventDetails(
                summary,
                description.toString(),
                appointment.getStartsAt(),
                appointment.getEndsAt());
    }

    private String existingEventId(Appointment appointment, boolean isPatientSide) {
        return isPatientSide
                ? appointment.getGoogleEventIdPatient()
                : appointment.getGoogleEventIdDoctor();
    }

    private void storeEventId(Appointment appointment, boolean isPatientSide, String eventId) {
        if (isPatientSide) {
            appointment.setGoogleEventIdPatient(eventId);
        } else {
            appointment.setGoogleEventIdDoctor(eventId);
        }
    }

    /** Exposed for the connection status endpoint. */
    @Transactional(readOnly = true)
    public Instant lastSyncFor(UUID userId) {
        return connectionRepository.findByUserId(userId)
                .map(CalendarConnection::getLastSyncAt)
                .orElse(null);
    }
}
