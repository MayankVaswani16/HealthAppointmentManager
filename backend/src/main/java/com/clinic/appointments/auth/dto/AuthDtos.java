package com.clinic.appointments.auth.dto;

import com.clinic.appointments.user.Role;
import com.clinic.appointments.user.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Request and response shapes for the auth endpoints, kept together. */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 8, max = 100,
                    message = "Password must be at least 8 characters") String password,
            @NotBlank @Size(max = 150) String fullName,
            @Pattern(regexp = "^$|^[+0-9 ()-]{7,20}$",
                    message = "Phone number format looks wrong") String phone
    ) {}

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String password
    ) {}

    public record RefreshRequest(
            @NotBlank String refreshToken
    ) {}

    public record UserSummary(
            UUID id,
            String email,
            String fullName,
            Role role
    ) {
        public static UserSummary from(User user) {
            return new UserSummary(user.getId(), user.getEmail(), user.getFullName(), user.getRole());
        }
    }

    public record AuthResponse(
            String accessToken,
            String refreshToken,
            Instant accessTokenExpiresAt,
            UserSummary user
    ) {}
}
