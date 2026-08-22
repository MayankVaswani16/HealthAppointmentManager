package com.clinic.appointments.common.security;

import com.clinic.appointments.config.AppProperties;
import com.clinic.appointments.user.Role;
import com.clinic.appointments.user.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/**
 * Issues and verifies stateless access tokens.
 *
 * Access tokens are short lived (15 minutes by default) and carry the role, so
 * authorisation needs no database round trip. Long-lived refresh tokens are
 * stored server side as hashes and can be revoked, which is what makes logout
 * meaningful in an otherwise stateless scheme.
 */
@Slf4j
@Service
public class JwtService {

    private static final String CLAIM_ROLE = "role";
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_PURPOSE = "purpose";
    private static final String PURPOSE_OAUTH_STATE = "oauth_state";
    private static final Duration OAUTH_STATE_TTL = Duration.ofMinutes(10);

    private final SecretKey signingKey;
    private final AppProperties.Security config;

    public JwtService(AppProperties properties) {
        this.config = properties.security();
        byte[] keyBytes = config.jwtSecret().getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    "app.security.jwt-secret must be at least 32 bytes for HS256. "
                            + "Generate one with: openssl rand -base64 48");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
    }

    public String issueAccessToken(User user) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(user.getId().toString())
                .claim(CLAIM_EMAIL, user.getEmail())
                .claim(CLAIM_ROLE, user.getRole().name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(config.accessTokenTtl())))
                .signWith(signingKey)
                .compact();
    }

    /**
     * Verifies signature and expiry, returning the caller when the token is
     * good and empty when it is not. Callers get no detail about why a token
     * failed, which keeps the filter from leaking information.
     */
    public Optional<AuthenticatedUser> verify(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            // A token minted for another purpose (an OAuth state, say) must never
            // be accepted as an access token, even though it carries a valid
            // signature from the same key.
            if (claims.get(CLAIM_PURPOSE) != null) {
                log.debug("Rejected token issued for a non-authentication purpose");
                return Optional.empty();
            }

            return Optional.of(new AuthenticatedUser(
                    UUID.fromString(claims.getSubject()),
                    claims.get(CLAIM_EMAIL, String.class),
                    Role.valueOf(claims.get(CLAIM_ROLE, String.class)),
                    true));
        } catch (ExpiredJwtException ex) {
            log.debug("Rejected expired access token");
            return Optional.empty();
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("Rejected malformed access token: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Mints the OAuth {@code state} parameter for the Google consent redirect.
     *
     * <p>The callback arrives from Google with no bearer token, so state is the only
     * thing tying the response back to a user. Signing it does two jobs at once: it
     * identifies the caller, and it makes the flow CSRF-resistant, because an attacker
     * cannot forge a state that verifies.
     *
     * <p>Short-lived by design — ten minutes is far longer than a consent screen takes,
     * and limits how long a leaked redirect URL stays usable.
     */
    public String issueOAuthState(UUID userId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(userId.toString())
                .claim(CLAIM_PURPOSE, PURPOSE_OAUTH_STATE)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(OAUTH_STATE_TTL)))
                .signWith(signingKey)
                .compact();
    }

    /** Returns the user id carried by a valid, unexpired state parameter. */
    public Optional<UUID> verifyOAuthState(String state) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(state)
                    .getPayload();

            // An access token must not be accepted as a state parameter either.
            if (!PURPOSE_OAUTH_STATE.equals(claims.get(CLAIM_PURPOSE, String.class))) {
                return Optional.empty();
            }
            return Optional.of(UUID.fromString(claims.getSubject()));

        } catch (ExpiredJwtException ex) {
            log.debug("OAuth state expired before the callback arrived");
            return Optional.empty();
        } catch (JwtException | IllegalArgumentException ex) {
            log.warn("Rejected a malformed or unsigned OAuth state parameter");
            return Optional.empty();
        }
    }

    public Instant accessTokenExpiry() {
        return Instant.now().plus(config.accessTokenTtl());
    }
}
