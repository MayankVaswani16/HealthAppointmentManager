package com.clinic.appointments.calendar;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CalendarConnectionRepository extends JpaRepository<CalendarConnection, UUID> {

    /** Joins the user because the dispatcher needs the email for logging context. */
    @Query("SELECT c FROM CalendarConnection c JOIN FETCH c.user WHERE c.user.id = :userId")
    Optional<CalendarConnection> findByUserId(@Param("userId") UUID userId);

    boolean existsByUserId(UUID userId);

    void deleteByUserId(UUID userId);
}
