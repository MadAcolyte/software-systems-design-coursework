package com.dev.backend.gmail;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.Arrays;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class GmailTokenCipherTest {
    private final GmailTokenCipher cipher = cipher((byte) 1);

    @Test
    void roundTripsTokenIncludingUtf8WithoutStoringPlaintext() {
        String token = "refresh-token-ąčė-🔑";
        String encrypted = cipher.encrypt(1L, token);

        assertTrue(encrypted.startsWith("v1:"));
        assertNotEquals(token, encrypted);
        assertFalse(encrypted.contains(token));
        assertEquals(token, cipher.decrypt(1L, encrypted));
    }

    @Test
    void repeatedEncryptionUsesDifferentPayloads() {
        String first = cipher.encrypt(1L, "refresh-token");
        String second = cipher.encrypt(1L, "refresh-token");

        assertNotEquals(first, second);
        assertEquals("refresh-token", cipher.decrypt(1L, first));
        assertEquals("refresh-token", cipher.decrypt(1L, second));
    }

    @Test
    void anotherInstanceCanDecryptUsingTheSameKey() {
        String encrypted = cipher.encrypt(1L, "refresh-token");
        assertEquals("refresh-token", cipher((byte) 1).decrypt(1L, encrypted));
    }

    @Test
    void rejectsWrongKeyAndOrganization() {
        String encrypted = cipher.encrypt(1L, "refresh-token");

        assertThrows(IllegalStateException.class,
                () -> cipher((byte) 2).decrypt(1L, encrypted));
        assertThrows(IllegalStateException.class, () -> cipher.decrypt(2L, encrypted));
    }

    @Test
    void rejectsChangedIvCiphertextAndAuthenticationTag() {
        String encrypted = cipher.encrypt(1L, "refresh-token");
        byte[] original = Base64.getDecoder().decode(encrypted.substring(3));

        for (int position : new int[]{0, original.length / 2, original.length - 1}) {
            byte[] changed = original.clone();
            changed[position] ^= 1;
            String corrupted = "v1:" + Base64.getEncoder().encodeToString(changed);
            assertThrows(IllegalStateException.class, () -> cipher.decrypt(1L, corrupted));
        }
    }

    @Test
    void rejectsMissingUnsupportedMalformedAndTruncatedPayloads() {
        for (String value : new String[]{null, "", " ", "plain-token", "v2:AAAA",
                "v1:%%%", "v1:", "v1:AAAA"}) {
            assertThrows(IllegalArgumentException.class, () -> cipher.decrypt(1L, value));
        }
        byte[] payload = Base64.getDecoder().decode(cipher.encrypt(1L, "refresh-token").substring(3));
        String truncated = "v1:" + Base64.getEncoder()
                .encodeToString(Arrays.copyOf(payload, payload.length - 1));
        assertThrows(IllegalStateException.class, () -> cipher.decrypt(1L, truncated));
    }

    @Test
    void rejectsMissingOrganizationAndBlankTokens() {
        assertThrows(IllegalArgumentException.class, () -> cipher.encrypt(null, "refresh-token"));
        assertThrows(IllegalArgumentException.class, () -> cipher.decrypt(null, "v1:AAAA"));
        for (String value : new String[]{null, "", " ", "\t\n"}) {
            assertThrows(IllegalArgumentException.class, () -> cipher.encrypt(1L, value));
        }
    }

    @Test
    void rejectsMissingMalformedAndIncorrectLengthKeysWithoutExposingThem() {
        for (String value : new String[]{null, "", " ", "not-a-base64-secret!",
                Base64.getEncoder().encodeToString(new byte[16]),
                Base64.getEncoder().encodeToString(new byte[24]),
                Base64.getEncoder().encodeToString(new byte[31]),
                Base64.getEncoder().encodeToString(new byte[33])}) {
            GmailProperties properties = new GmailProperties();
            properties.setTokenEncryptionKey(value);
            IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                    () -> new GmailTokenCipher(properties));
            if (value != null && !value.isBlank()) {
                assertFalse(exception.getMessage().contains(value));
            }
            assertNull(exception.getCause());
        }
    }

    @Test
    void bindsKeyThroughConfigurationPropertiesAndCreatesCipherBean() {
        new ApplicationContextRunner()
                .withUserConfiguration(CipherConfiguration.class)
                .withPropertyValues(
                        "gmail.token-encryption-key=${GMAIL_TEST_KEY}",
                        "GMAIL_TEST_KEY=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    GmailTokenCipher configuredCipher = context.getBean(GmailTokenCipher.class);
                    String encrypted = configuredCipher.encrypt(1L, "refresh-token");
                    assertEquals("refresh-token", configuredCipher.decrypt(1L, encrypted));
                });
    }

    @Test
    void missingKeyPreventsCipherBeanFromStarting() {
        new ApplicationContextRunner()
                .withUserConfiguration(CipherConfiguration.class)
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(GmailProperties.class)
    @Import(GmailTokenCipher.class)
    static class CipherConfiguration {
    }

    private static GmailTokenCipher cipher(byte keyValue) {
        byte[] key = new byte[32];
        Arrays.fill(key, keyValue);
        GmailProperties properties = new GmailProperties();
        properties.setTokenEncryptionKey(Base64.getEncoder().encodeToString(key));
        return new GmailTokenCipher(properties);
    }
}