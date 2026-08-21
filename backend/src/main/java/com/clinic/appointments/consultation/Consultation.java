package com.clinic.appointments.consultation;

import com.clinic.appointments.appointment.Appointment;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What the doctor recorded after the visit.
 *
 * <p>This is the clinical source of truth. The patient-friendly version lives in
 * {@link PostVisitSummary} and is generated from it — the same separation used
 * on the pre-visit side, and for the same reason: generated text must never
 * overwrite or stand in for what a clinician actually wrote.
 *
 * <p>Prescriptions cascade from here because they have no meaning apart from the
 * consultation that issued them.
 */
@Getter
@Entity
@Table(name = "consultations")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Consultation {

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "appointment_id", nullable = false, unique = true)
    private Appointment appointment;

    @Setter
    @Column(name = "clinical_notes", nullable = false)
    private String clinicalNotes;

    @Setter
    @Column(name = "diagnosis")
    private String diagnosis;

    @Setter
    @Column(name = "follow_up_date")
    private LocalDate followUpDate;

    @OneToMany(mappedBy = "consultation", cascade = CascadeType.ALL, orphanRemoval = true,
            fetch = FetchType.LAZY)
    @OrderBy("medicationName ASC")
    private List<Prescription> prescriptions = new ArrayList<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public static Consultation create(Appointment appointment, String clinicalNotes,
                                      String diagnosis, LocalDate followUpDate) {
        Consultation consultation = new Consultation();
        consultation.appointment = appointment;
        consultation.clinicalNotes = clinicalNotes;
        consultation.diagnosis = diagnosis;
        consultation.followUpDate = followUpDate;
        consultation.createdAt = Instant.now();
        return consultation;
    }

    /** Keeps both sides of the association in step. */
    public void addPrescription(Prescription prescription) {
        prescriptions.add(prescription);
        prescription.attachTo(this);
    }

    /**
     * The prescription rendered for the summary prompt.
     *
     * Built here rather than in the LLM service so the model receives exactly
     * the structured facts, with frequency codes already expanded into plain
     * English. That removes the most likely place for it to improvise a dosing
     * instruction that was never prescribed.
     */
    public String prescriptionsAsText() {
        if (prescriptions.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Prescription rx : prescriptions) {
            sb.append("- ").append(rx.getMedicationName())
              .append(", ").append(rx.getDosage())
              .append(", ").append(rx.getFrequency().plainEnglish())
              .append(", for ").append(rx.getDurationDays()).append(" day(s)");
            if (rx.getInstructions() != null && !rx.getInstructions().isBlank()) {
                sb.append(" (").append(rx.getInstructions()).append(")");
            }
            sb.append("\n");
        }
        return sb.toString().trim();
    }
}
