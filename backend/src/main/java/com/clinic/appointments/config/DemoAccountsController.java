package com.clinic.appointments.config;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Publishes the credentials of the seeded demo accounts.
 *
 * <p>Exists so the sign-in page cannot drift from reality. The seeded addresses depend
 * on {@code app.seed.email-base} — set it to route demo mail to a real inbox and every
 * login changes — and a hard-coded list on the frontend would then offer credentials
 * that no longer work.
 *
 * <p>Registered only when seeding is enabled, so a production deployment does not serve
 * this at all: the bean is absent and the route 404s. That is the same switch that
 * decides whether the accounts exist in the first place, so the two can never disagree.
 */
@Tag(name = "Demo", description = "Seeded demo credentials (development only)")
@RestController
@RequestMapping("/api/v1/demo-accounts")
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DemoAccountsController {

    private final AppProperties appProperties;

    @Operation(summary = "Seeded demo logins. Absent unless demo seeding is switched on.")
    @GetMapping
    public DemoAccounts list() {
        AppProperties.Seed seed = appProperties.seed();
        return new DemoAccounts(
                List.of(
                        new Account("Admin", seed.address(DevDataSeeder.ADMIN_LOCAL_PART)),
                        new Account("Doctor", seed.address(DevDataSeeder.LEAD_DOCTOR_LOCAL_PART))),
                DevDataSeeder.DEMO_PASSWORD);
    }

    public record DemoAccounts(List<Account> accounts, String password) {}

    public record Account(String label, String email) {}
}
