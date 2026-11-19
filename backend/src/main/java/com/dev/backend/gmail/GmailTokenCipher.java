package com.dev.backend.gmail;

import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

@Component
public class GmailTokenCipher {
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String FORMAT_PREFIX = "v1:";
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public GmailTokenCipher(GmailProperties properties) {
        String encodedKey = properties.getTokenEncryptionKey();
        if (encodedKey == null || encodedKey.isBlank()) {
            throw new IllegalArgumentException("Gmail token encryption key is required");
        }
        byte[] keyBytes = decodeBase64(encodedKey, "Gmail token encryption key must be Base64");
        try {
            if (keyBytes.length != KEY_BYTES) {
                throw new IllegalArgumentException("Gmail token encryption key must contain 32 bytes");
            }
            key = new SecretKeySpec(keyBytes, "AES");
        } finally {
            Arrays.fill(keyBytes, (byte) 0);
        }
    }

    public String encrypt(Long organizationId, String refreshToken) {
        byte[] context = organizationContext(organizationId);
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new IllegalArgumentException("Refresh token is required");
        }
        byte[] plaintext = refreshToken.getBytes(StandardCharsets.UTF_8);
        byte[] iv = new byte[IV_BYTES];
        // GCM requires a fresh IV for each encryption with the same key.
        random.nextBytes(iv);
        try {
            Cipher cipher = createCipher(Cipher.ENCRYPT_MODE, iv, context);
            byte[] ciphertext = cipher.doFinal(plaintext);
            byte[] payload = ByteBuffer.allocate(iv.length + ciphertext.length)
                    .put(iv).put(ciphertext).array();
            return FORMAT_PREFIX + Base64.getEncoder().encodeToString(payload);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not encrypt Gmail refresh token");
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    public String decrypt(Long organizationId, String encryptedRefreshToken) {
        byte[] context = organizationContext(organizationId);
        if (encryptedRefreshToken == null || !encryptedRefreshToken.startsWith(FORMAT_PREFIX)) {
            throw new IllegalArgumentException("Unsupported Gmail refresh token format");
        }
        byte[] payload = decodeBase64(encryptedRefreshToken.substring(FORMAT_PREFIX.length()),
                "Invalid encrypted Gmail refresh token");
        if (payload.length <= IV_BYTES + TAG_BITS / Byte.SIZE) {
            throw new IllegalArgumentException("Invalid encrypted Gmail refresh token");
        }
        byte[] iv = Arrays.copyOf(payload, IV_BYTES);
        byte[] plaintext = null;
        try {
            Cipher cipher = createCipher(Cipher.DECRYPT_MODE, iv, context);
            plaintext = cipher.doFinal(payload, IV_BYTES, payload.length - IV_BYTES);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not decrypt Gmail refresh token");
        } finally {
            if (plaintext != null) {
                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    private Cipher createCipher(int mode, byte[] iv, byte[] context) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(context);
        return cipher;
    }

    private byte[] decodeBase64(String value, String errorMessage) {
        try {
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(errorMessage);
        }
    }

    private byte[] organizationContext(Long organizationId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Organization ID is required");
        }
        // Prevent a token copied between organizations from being decrypted.
        return ("gmail-refresh-token:" + FORMAT_PREFIX + organizationId)
                .getBytes(StandardCharsets.UTF_8);
    }
}