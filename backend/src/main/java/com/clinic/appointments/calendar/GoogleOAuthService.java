package com.clinic.appointments.calendar;

import com.clinic.appointments.common.exception.AppException;
import com.clinic.appointments.common.exception.ErrorCode;
import com.clinic.appointments.common.security.JwtService;
import com.clinic.appointments.common.security.TokenEncryptionService;
import com.clinic.appointments.config.AppProperties;
import com.clinic.appointments.user.User;
import com.clinic.appointments.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Optional;
import java.util.UUID;

/**
 * The OAuth 2.0 authorization-code flow for Google Calendar.
 *
 * <p>Authorization code, not a service account: a service account cannot write to a
 * patient's personal calendar, and the brief specifies OAuth 2.0. Each user connects
 * their own calendar and can disconnect it.
 *
 * <p>Only the refresh token is persisted, encrypted. Access tokens live for about an
 * hour and are minted on demand, so there is nothing worth stealing in the database
 * beyond the refresh token itself.
 */
@Slf4j
@Service
public class GoogleOAuthService {

    private static final String AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token";
    private static final String USERINFO_ENDPOINT = "https://www.googleapis.com/oauth2/v3/userinfo";

    /**
     * The narrowest scope that permits creating and deleting events. Deliberately not
     * the broader {@code calendar} scope, which would also grant the ability to create
     * and delete entire calendars.
     */
    private static final String SCOPE = "https://www.googleapis.com/auth/calendar.events";

    private final AppProperties.Google config;
    private final JwtService jwtService;
    private final TokenEncryptionService encryption;
    private final CalendarConnectionRepository connectionRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public GoogleOAuthService(AppProperties properties,
                              JwtService jwtService,
                              TokenEncryptionService encryption,
                              CalendarConnectionRepository connectionRepository,
                              UserRepository userRepository,
                              ObjectMapper objectMapper) {
        this.config = properties.google();
        this.jwtService = jwtService;
        this.encryption = encryption;
        this.connectionRepository = connectionRepository;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(15_000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /**
     * Builds the consent URL the user is sent to.
     *
     * <p>{@code access_type=offline} and {@code prompt=consent} are both required to
     * receive a refresh token. Without them Google returns only a one-hour access
     * token, and the integration appears to work until roughly an hour later — which
     * is the single most common way this flow is got wrong.
     */
    public String buildAuthorizationUrl(UUID userId) {
        requireConfigured();
        return UriComponentsBuilder.fromUriString(AUTH_ENDPOINT)
                .queryParam("client_id", config.clientId())
                .queryParam("redirect_uri", config.redirectUri())
                .queryParam("response_type", "code")
                .queryParam("scope", SCOPE + " openid email")
                .queryParam("access_type", "offline")
                .queryParam("prompt", "consent")
                .queryParam("include_granted_scopes", "true")
                .queryParam("state", jwtService.issueOAuthState(userId))
                .build()
                .encode()
                .toUriString();
    }

    /**
     * Completes the flow: verifies state, exchanges the code, stores the credential.
     *
     * @return the id of the user that was connected
     */
    @Transactional
    public UUID completeAuthorization(String code, String state) {
        requireConfigured();

        UUID userId = jwtService.verifyOAuthState(state)
                .orElseThrow(() -> new AppException(ErrorCode.TOKEN_INVALID,
                        "The calendar connection link is invalid or has expired. Please try again."));

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Account no longer exists"));

        JsonNode tokens = exchangeCode(code);

        String refreshToken = tokens.path("refresh_token").asText(null);
        if (refreshToken == null || refreshToken.isBlank()) {
            // Google omits the refresh token when the user has already granted consent
            // and prompt=consent was not honoured. Reconnecting resolves it.
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "Google did not return a refresh token. Remove this app from your Google "
                            + "account permissions and connect again.");
        }

        String accountEmail = fetchAccountEmail(tokens.path("access_token").asText(null));
        String encrypted = encryption.encrypt(refreshToken);

        connectionRepository.findByUserId(userId).ifPresentOrElse(
                existing -> existing.reconnect(encrypted, accountEmail),
                () -> connectionRepository.save(
                        CalendarConnection.create(user, encrypted, accountEmail)));

        log.info("Connected Google Calendar for user {}", userId);
        return userId;
    }

    /**
     * Exchanges the stored refresh token for a short-lived access token.
     *
     * <p>A 400 here almost always means the user revoked access in their Google account
     * settings, which is permanent until they reconnect — so it is reported as such
     * rather than retried.
     */
    public String freshAccessToken(CalendarConnection connection) {
        requireConfigured();

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", config.clientId());
        form.add("client_secret", config.clientSecret());
        form.add("refresh_token", encryption.decrypt(connection.getRefreshTokenEncrypted()));
        form.add("grant_type", "refresh_token");

        try {
            String body = restClient.post()
                    .uri(TOKEN_ENDPOINT)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(String.class);

            JsonNode json = objectMapper.readTree(body);
            String accessToken = json.path("access_token").asText(null);
            if (accessToken == null) {
                throw new CalendarAuthorisationRevokedException("Google returned no access token");
            }
            return accessToken;

        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 400 || ex.getStatusCode().value() == 401) {
                throw new CalendarAuthorisationRevokedException(
                        "Google rejected the stored refresh token; the user has likely revoked access");
            }
            throw new CalendarTransientException("Token refresh failed: " + ex.getMessage(), ex);
        } catch (ResourceAccessException ex) {
            throw new CalendarTransientException("Could not reach Google: " + ex.getMessage(), ex);
        } catch (CalendarAuthorisationRevokedException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CalendarTransientException("Unexpected token refresh failure", ex);
        }
    }

    private JsonNode exchangeCode(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("code", code);
        form.add("client_id", config.clientId());
        form.add("client_secret", config.clientSecret());
        form.add("redirect_uri", config.redirectUri());
        form.add("grant_type", "authorization_code");

        try {
            String body = restClient.post()
                    .uri(TOKEN_ENDPOINT)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(String.class);
            return objectMapper.readTree(body);

        } catch (RestClientResponseException ex) {
            String detail = ex.getResponseBodyAsString();
            log.error("Google token exchange failed ({}): {}", ex.getStatusCode().value(), detail);
            // redirect_uri_mismatch is by far the most common cause, so name it.
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    detail.contains("redirect_uri_mismatch")
                            ? "The configured redirect URI does not match the one registered in Google Cloud."
                            : "Google rejected the authorization code. Please try connecting again.");
        } catch (Exception ex) {
            throw new AppException(ErrorCode.UPSTREAM_UNAVAILABLE,
                    "Could not reach Google to complete the connection", ex);
        }
    }

    /** Best-effort: the connection is still usable without knowing which account it is. */
    private String fetchAccountEmail(String accessToken) {
        if (accessToken == null) {
            return null;
        }
        try {
            String body = restClient.get()
                    .uri(USERINFO_ENDPOINT)
                    .header("Authorization", "Bearer " + accessToken)
                    .retrieve()
                    .body(String.class);
            return Optional.ofNullable(objectMapper.readTree(body).path("email").asText(null))
                    .orElse(null);
        } catch (Exception ex) {
            log.debug("Could not read the Google account email: {}", ex.getMessage());
            return null;
        }
    }

    private void requireConfigured() {
        if (!config.isUsable()) {
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "Google Calendar is not configured on this server");
        }
    }

    public boolean isEnabled() {
        return config.isUsable();
    }

    /** The user revoked access. Retrying cannot fix it; they must reconnect. */
    public static class CalendarAuthorisationRevokedException extends RuntimeException {
        public CalendarAuthorisationRevokedException(String message) {
            super(message);
        }
    }

    /** Network or 5xx. Worth another attempt. */
    public static class CalendarTransientException extends RuntimeException {
        public CalendarTransientException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
