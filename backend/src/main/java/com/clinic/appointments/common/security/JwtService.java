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

    public Instant accessTokenExpiry() {
        return Instant.now().plus(config.accessTokenTtl());
    }
}
