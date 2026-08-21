package com.clinic.appointments.notification;

/**
 * Every notification the system can send.
 *
 * The key is persisted in the outbox and resolves to a Thymeleaf template at
 * dispatch time, so an enum constant here must always have a matching
 * {@code templates/email/<template>.html}. Keeping them enumerated rather than
 * passing raw strings means a typo is a compile error rather than a message
 * that silently dies in the worker three hours later.
 */
public enum NotificationTemplate {

    BOOKING_CONFIRMED_PATIENT("booking-confirmed-patient", "Your appointment is confirmed"),
    BOOKING_CONFIRMED_DOCTOR("booking-confirmed-doctor", "New appointment booked"),

    APPOINTMENT_REMINDER_PATIENT("appointment-reminder-patient", "Reminder: your appointment tomorrow"),
    APPOINTMENT_REMINDER_DOCTOR("appointment-reminder-doctor", "Reminder: your schedule tomorrow"),

    APPOINTMENT_CANCELLED_PATIENT("appointment-cancelled-patient", "Your appointment has been cancelled"),
    APPOINTMENT_CANCELLED_DOCTOR("appointment-cancelled-doctor", "An appointment was cancelled"),

    /**
     * Distinct from the ordinary cancellation notice: the clinic cancelled on
     * the patient, so the wording apologises and offers alternative slots.
     */
    DOCTOR_LEAVE_CANCELLATION("doctor-leave-cancellation", "Important: your appointment needs rescheduling"),

    APPOINTMENT_RESCHEDULED_PATIENT("appointment-rescheduled-patient", "Your appointment has been moved"),

    POST_VISIT_SUMMARY("post-visit-summary", "Your visit summary and prescription"),
    MEDICATION_REMINDER("medication-reminder", "Time for your medication");

    private final String key;
    private final String defaultSubject;

    NotificationTemplate(String key, String defaultSubject) {
        this.key = key;
        this.defaultSubject = defaultSubject;
    }

    public String key() {
        return key;
    }

    public String defaultSubject() {
        return defaultSubject;
    }

    public static NotificationTemplate fromKey(String key) {
        for (NotificationTemplate template : values()) {
            if (template.key.equals(key)) {
                return template;
            }
        }
        throw new IllegalArgumentException("Unknown notification template: " + key);
    }
}
