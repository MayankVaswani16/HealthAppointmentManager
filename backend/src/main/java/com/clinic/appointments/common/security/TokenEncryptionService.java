package com.clinic.appointments.common.security;

import com.clinic.appointments.config.AppProperties;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts long-lived third-party credentials at rest.
 *
 * <p>Used for Google refresh tokens, which are effectively permanent: one leaked from
 * a database backup would grant calendar access indefinitely, and unlike a password
 * there is nothing the user would notice.
 *
 * <p>AES-256-GCM rather than AES-CBC, because GCM authenticates as well as encrypts —
 * a tampered ciphertext fails to decrypt instead of silently producing garbage that
 * then gets sent to Google as a token.
 *
 * <p>Stored format is {@code base64(iv || ciphertext)}. A random 12-byte IV per
 * encryption is generated fresh every time; reusing an IV with GCM is catastrophic, so
 * it is never derived from anything.
 */
@Service
public class TokenEncryptionService {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();

    public TokenEncryptionService(AppProperties properties) {
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(properties.security().encryptionKey());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(
                    "app.security.encryption-key must be base64. Generate one with: "
                            + "openssl rand -base64 32", ex);
        }
        if (decoded.length != 32) {
            throw new IllegalStateException(
                    "app.security.encryption-key must decode to exactly 32 bytes for AES-256, "
                            + "but was " + decoded.length + ". Generate one with: openssl rand -base64 32");
        }
        this.key = new SecretKeySpec(decoded, "AES");
    }

    public String encrypt(String plaintext) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            byte[] combined = ByteBuffer.allocate(iv.length + ciphertext.length)
                    .put(iv)
                    .put(ciphertext)
                    .array();
            return Base64.getEncoder().encodeToString(combined);

        } catch (Exception ex) {
            throw new IllegalStateException("Could not encrypt token", ex);
        }
    }

    public String decrypt(String stored) {
        try {
            byte[] combined = Base64.getDecoder().decode(stored);
            if (combined.length <= IV_LENGTH) {
                throw new IllegalArgumentException("Ciphertext is too short to contain an IV");
            }

            ByteBuffer buffer = ByteBuffer.wrap(combined);
            byte[] iv = new byte[IV_LENGTH];
            buffer.get(iv);
            byte[] ciphertext = new byte[buffer.remaining()];
            buffer.get(ciphertext);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);

        } catch (Exception ex) {
            // Deliberately vague: the caller cannot act on the detail, and a precise
            // error would help anyone probing the stored values.
            throw new IllegalStateException("Could not decrypt stored token", ex);
        }
    }
}
