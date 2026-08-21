package com.clinic.appointments.doctor;

import com.clinic.appointments.availability.AvailabilityService;
import com.clinic.appointments.availability.dto.AvailabilityDtos.AvailabilityResponse;
import com.clinic.appointments.doctor.dto.DoctorDtos.DoctorDetail;
import com.clinic.appointments.doctor.dto.DoctorDtos.DoctorSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Public doctor directory and availability.
 *
 * Deliberately unauthenticated: a prospective patient should be able to browse
 * doctors and see open slots before creating an account. Nothing here exposes
 * patient data — an occupied slot is reported as unavailable with no indication
 * of who booked it.
 */
@Tag(name = "Doctors", description = "Public doctor directory and slot availability")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class DoctorController {

    private final DoctorService doctorService;
    private final AvailabilityService availabilityService;

    @Operation(summary = "Search doctors by specialisation or name")
    @GetMapping("/doctors")
    public Page<DoctorSummary> search(
            @RequestParam(required = false) String specialisation,
            @RequestParam(required = false) String name,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        int safeSize = Math.min(Math.max(size, 1), 100);
        return doctorService.search(specialisation, name,
                PageRequest.of(Math.max(page, 0), safeSize, Sort.by("specialisation")));
    }

    @Operation(summary = "List the specialisations that currently have active doctors")
    @GetMapping("/doctors/specialisations")
    public List<String> specialisations() {
        return doctorService.specialisations();
    }

    @Operation(summary = "Full profile for one doctor, including weekly working hours")
    @GetMapping("/doctors/{doctorId}")
    public DoctorDetail get(@PathVariable UUID doctorId) {
        return doctorService.get(doctorId);
    }

    /**
     * Bookable slots for a date range.
     *
     * Defaults to the next 14 days when no range is given, so the common case
     * needs no query parameters at all.
     */
    @Operation(summary = "Bookable slots for a doctor over a date range")
    @GetMapping("/availability/{doctorId}")
    public AvailabilityResponse availability(
            @PathVariable UUID doctorId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        LocalDate start = from != null ? from : LocalDate.now(availabilityService.clinicZone());
        LocalDate end = to != null ? to : start.plusDays(13);
        return availabilityService.getAvailability(doctorId, start, end);
    }
}
