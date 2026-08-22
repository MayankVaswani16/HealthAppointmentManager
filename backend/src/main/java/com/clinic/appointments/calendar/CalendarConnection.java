package com.clinic.appointments.calendar;

import com.clinic.appointments.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * A user's linked Google Calendar.
 *
 * <p>One per user, patient or doctor alike — the brief requires an event on both sides
 * of an appointment, and each person owns their own calendar.
 *
 * <p>Only the refresh token is persisted, and only as AES-GCM ciphertext. Access tokens
 * are minted on demand and deliberately never stored: they expire within the hour, so
 * storing them buys nothing and widens the blast radius of a database leak.
 */
@Getter
@Entity
@Table(name = "calendar_connections")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CalendarConnection {

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "refresh_token_enc", nullable = false)
    private String refreshTokenEncrypted;

    @Column(name = "google_calendar_id", nullable = false)
    private String googleCalendarId = "primary";

    @Column(name = "google_account_email")
    private String googleAccountEmail;

    @Column(name = "connected_at", nullable = false)
    private Instant connectedAt;

    @Column(name = "last_sync_at")
    private Instant lastSyncAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public static CalendarConnection create(User user, String encryptedRefreshToken,
                                            String googleAccountEmail) {
        CalendarConnection connection = new CalendarConnection();
        connection.user = user;
        connection.refreshTokenEncrypted = encryptedRefreshToken;
        connection.googleAccountEmail = googleAccountEmail;
        connection.googleCalendarId = "primary";
        connection.connectedAt = Instant.now();
        return connection;
    }

    /**
     * Replaces the stored credential when the user reconnects.
     *
     * Reconnecting is the normal remedy after revoking access, so this updates in place
     * rather than requiring the row to be deleted first.
     */
    public void reconnect(String encryptedRefreshToken, String googleAccountEmail) {
        this.refreshTokenEncrypted = encryptedRefreshToken;
        this.googleAccountEmail = googleAccountEmail;
        this.connectedAt = Instant.now();
        this.lastSyncAt = null;
    }

    public void markSynced() {
        this.lastSyncAt = Instant.now();
    }
}
