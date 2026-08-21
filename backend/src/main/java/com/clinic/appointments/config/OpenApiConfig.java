package com.clinic.appointments.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Serves the API documentation deliverable straight from the code, so it can
 * never drift out of date with the controllers.
 */
@Configuration
public class OpenApiConfig {

    private static final String BEARER_SCHEME = "bearerAuth";

    @Bean
    public OpenAPI clinicOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Healthcare Appointment and Follow-up Manager API")
                        .version("1.0.0")
                        .description("""
                                Appointment booking with AI-assisted pre-visit triage and
                                post-visit summaries, email notifications and Google Calendar sync.

                                Authenticate at /api/v1/auth/login, then send the access token
                                as: Authorization: Bearer TOKEN
                                """)
                        .contact(new Contact().name("Clinic Engineering")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME))
                .components(new Components().addSecuritySchemes(BEARER_SCHEME,
                        new SecurityScheme()
                                .name(BEARER_SCHEME)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }
}
