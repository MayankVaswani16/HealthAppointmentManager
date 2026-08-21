package com.clinic.appointments.auth;

import com.clinic.appointments.auth.dto.AuthDtos.AuthResponse;
import com.clinic.appointments.auth.dto.AuthDtos.LoginRequest;
import com.clinic.appointments.auth.dto.AuthDtos.RegisterRequest;
import com.clinic.appointments.auth.dto.AuthDtos.UserSummary;
import com.clinic.appointments.common.exception.AppException;
import com.clinic.appointments.common.exception.ErrorCode;
import com.clinic.appointments.common.security.JwtService;
import com.clinic.appointments.config.AppProperties;
import com.clinic.appointments.patient.PatientProfile;
import com.clinic.appointments.patient.PatientProfileRepository;
import com.clinic.appointments.user.Role;
import com.clinic.appointments.user.User;
import com.clinic.appointments.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Registration, login, refresh and logout.
 *
 * Only patients self-register. Doctor and admin accounts are provisioned by an
 * admin, so the public endpoint cannot be used to mint a privileged account by
 * passing a role in the request body.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PatientProfileRepository patientProfileRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AppProperties appProperties;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        // Checked here for a friendly message; the LOWER(email) unique index is
        // what actually prevents a duplicate under concurrent registration, and
        // the resulting violation maps to EMAIL_ALREADY_REGISTERED.
        if (userRepository.existsByEmailIgnoreCase(request.email())) {
            throw new AppException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }

        User user = User.create(
                request.email(),
                passwordEncoder.encode(request.password()),
                request.fullName(),
                blankToNull(request.phone()),
                Role.PATIENT);
        userRepository.save(user);

        // Every patient user gets a profile immediately, so downstream code can
        // rely on it existing rather than lazily creating one mid-booking.
        patientProfileRepository.save(PatientProfile.forUser(user));

        log.info("Registered patient {}", user.getId());
        return issueTokens(user);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmailIgnoreCase(request.email())
                .orElse(null);

        // Same error whether the account is missing or the password is wrong,
        // so the endpoint cannot be used to enumerate registered addresses.
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new AppException(ErrorCode.INVALID_CREDENTIALS);
        }
        if (!user.isEnabled()) {
            throw new AppException(ErrorCode.FORBIDDEN, "This account has been deactivated");
        }

        return issueTokens(user);
    }

    /**
     * Exchanges a refresh token for a new pair, rotating the old one.
     *
     * Rotation means a stolen refresh token is usable at most once before the
     * legitimate client next refresh invalidates it.
     */
    @Transactional
    public AuthResponse refresh(String rawRefreshToken) {
        String hash = sha256(rawRefreshToken);
        RefreshToken stored = refreshTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new AppException(ErrorCode.TOKEN_INVALID));

        if (!stored.isUsable()) {
            throw new AppException(ErrorCode.TOKEN_EXPIRED);
        }

        stored.revoke();
        return issueTokens(stored.getUser());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        // Logout is idempotent: an unknown or already-revoked token is a no-op,
        // never an error the client has to handle.
        refreshTokenRepository.findByTokenHash(sha256(rawRefreshToken))
                .ifPresent(RefreshToken::revoke);
    }

    @Transactional(readOnly = true)
    public UserSummary currentUser(java.util.UUID userId) {
        return userRepository.findById(userId)
                .map(UserSummary::from)
                .orElseThrow(() -> new AppException(ErrorCode.TOKEN_INVALID,
                        "The account on this token no longer exists"));
    }

    private AuthResponse issueTokens(User user) {
        String accessToken = jwtService.issueAccessToken(user);
        String rawRefreshToken = generateRefreshToken();
        Instant refreshExpiry = Instant.now().plus(appProperties.security().refreshTokenTtl());

        refreshTokenRepository.save(
                RefreshToken.issue(user, sha256(rawRefreshToken), refreshExpiry));

        return new AuthResponse(
                accessToken,
                rawRefreshToken,
                jwtService.accessTokenExpiry(),
                UserSummary.from(user));
    }

    private String generateRefreshToken() {
        byte[] bytes = new byte[48];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is mandated by the JDK spec; unreachable in practice.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
