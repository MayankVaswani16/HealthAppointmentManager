package com.clinic.appointments.config;

import com.clinic.appointments.doctor.DoctorProfile;
import com.clinic.appointments.doctor.DoctorProfileRepository;
import com.clinic.appointments.doctor.DoctorWorkingHours;
import com.clinic.appointments.doctor.DoctorWorkingHoursRepository;
import com.clinic.appointments.user.Role;
import com.clinic.appointments.user.User;
import com.clinic.appointments.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;

/**
 * Seeds a usable dataset so the app is demonstrable the moment it boots.
 *
 * Guarded by {@code app.seed.enabled}, which defaults to false: this must never
 * run in production, where it would create accounts with published passwords.
 * It is also idempotent — it checks for an existing admin and does nothing if
 * one is there, so restarts do not accumulate duplicates.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true")
public class DevDataSeeder implements ApplicationRunner {

    private static final String ADMIN_EMAIL = "admin@clinic.local";
    private static final String DEMO_PASSWORD = "Passw0rd!23";

    private final UserRepository userRepository;
    private final DoctorProfileRepository doctorRepository;
    private final DoctorWorkingHoursRepository workingHoursRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (userRepository.existsByEmailIgnoreCase(ADMIN_EMAIL)) {
            log.info("Seed data already present, skipping");
            return;
        }

        userRepository.save(User.create(ADMIN_EMAIL, passwordEncoder.encode(DEMO_PASSWORD),
                "Clinic Administrator", null, Role.ADMIN));

        seedDoctor("dr.mehta@clinic.local", "Dr Anita Mehta", "Cardiology",
                "MD, DM Cardiology", new BigDecimal("800.00"), 30, 5,
                List.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                        DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
                LocalTime.of(9, 0), LocalTime.of(13, 0));

        seedDoctor("dr.rao@clinic.local", "Dr Vikram Rao", "Dermatology",
                "MBBS, MD Dermatology", new BigDecimal("600.00"), 20, 0,
                List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
                LocalTime.of(14, 0), LocalTime.of(18, 0));

        seedDoctor("dr.iyer@clinic.local", "Dr Priya Iyer", "General Medicine",
                "MBBS, MD", new BigDecimal("450.00"), 15, 0,
                List.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                        DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY),
                LocalTime.of(10, 0), LocalTime.of(16, 0));

        log.info("Seeded 1 admin and 3 doctors. Demo password for every seeded account: {}",
                DEMO_PASSWORD);
    }

    private void seedDoctor(String email, String name, String specialisation,
                            String qualification, BigDecimal fee,
                            int slotMinutes, int bufferMinutes,
                            List<DayOfWeek> days, LocalTime from, LocalTime to) {

        User user = userRepository.save(User.create(
                email, passwordEncoder.encode(DEMO_PASSWORD), name, null, Role.DOCTOR));

        DoctorProfile doctor = doctorRepository.save(DoctorProfile.create(
                user, specialisation, qualification,
                name + " practises at the city clinic.", fee, slotMinutes, bufferMinutes));

        days.forEach(day -> workingHoursRepository.save(
                DoctorWorkingHours.of(doctor, day, from, to)));
    }
}
