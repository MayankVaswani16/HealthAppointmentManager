package com.clinic.appointments;

import com.clinic.appointments.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * {@code UserDetailsServiceAutoConfiguration} is excluded deliberately.
 *
 * <p>Authentication here is stateless JWT: the filter chain enables neither HTTP Basic
 * nor form login, and nothing injects an {@code AuthenticationManager}. Left in place,
 * the auto-configuration still builds an in-memory user and prints a generated password
 * on every boot — noise in the logs, and a live account waiting to happen the day
 * somebody adds {@code .httpBasic()} without noticing.
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableConfigurationProperties(AppProperties.class)
@EnableScheduling
public class AppointmentsApplication {

    public static void main(String[] args) {
        SpringApplication.run(AppointmentsApplication.class, args);
    }
}
