package com.clinic.appointments.doctor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DoctorProfileRepository extends JpaRepository<DoctorProfile, UUID> {

    Optional<DoctorProfile> findByUserId(UUID userId);

    /**
     * Doctor search for the patient-facing directory. Both filters are optional.
     *
     * Absent filters are passed as an empty string rather than null. A null
     * String parameter reaches PostgreSQL as an untyped null, which the driver
     * infers as bytea, and {@code lower(bytea)} does not exist — the query fails
     * at runtime with a type error rather than simply matching everything.
     * Comparing against '' sidesteps the inference problem entirely.
     *
     * The count query is spelled out because Spring cannot derive one from a
     * JOIN FETCH.
     */
    @Query(value = """
            SELECT d FROM DoctorProfile d
            JOIN FETCH d.user u
            WHERE d.active = true
              AND (:specialisation = ''
                   OR LOWER(d.specialisation) LIKE LOWER(CONCAT('%', :specialisation, '%')))
              AND (:name = ''
                   OR LOWER(u.fullName) LIKE LOWER(CONCAT('%', :name, '%')))
            """,
            countQuery = """
            SELECT COUNT(d) FROM DoctorProfile d
            JOIN d.user u
            WHERE d.active = true
              AND (:specialisation = ''
                   OR LOWER(d.specialisation) LIKE LOWER(CONCAT('%', :specialisation, '%')))
              AND (:name = ''
                   OR LOWER(u.fullName) LIKE LOWER(CONCAT('%', :name, '%')))
            """)
    Page<DoctorProfile> search(@Param("specialisation") String specialisation,
                               @Param("name") String name,
                               Pageable pageable);

    @Query("SELECT DISTINCT d.specialisation FROM DoctorProfile d "
            + "WHERE d.active = true ORDER BY d.specialisation")
    List<String> findDistinctSpecialisations();

    /**
     * Every doctor, including deactivated ones.
     *
     * The public search deliberately hides {@code active = false}; the admin console
     * must still see them, or a doctor could be deactivated and then never found
     * again to reactivate.
     */
    @Query("SELECT d FROM DoctorProfile d JOIN FETCH d.user u ORDER BY u.fullName")
    List<DoctorProfile> findAllWithUser();

    /** Eagerly joins the user so a detail view cannot trip lazy loading. */
    @Query("SELECT d FROM DoctorProfile d JOIN FETCH d.user WHERE d.id = :id")
    Optional<DoctorProfile> findByIdWithUser(@Param("id") UUID id);
}
