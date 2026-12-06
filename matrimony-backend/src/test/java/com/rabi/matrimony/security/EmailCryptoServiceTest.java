package com.rabi.matrimony.security;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class EmailCryptoServiceTest {

    @Test
    void encryptsDecryptsAndHashesAnEmail() {
        SecureRandom random = new SecureRandom();
        EmailCryptoService service = new EmailCryptoService(
                generateTestKey(random), generateTestKey(random));

        String typedEmail = "  Demo@Example.com  ";
        String normalizedEmail = "demo@example.com";

        String encryptedFirst = service.encrypt(typedEmail);
        String encryptedSecond = service.encrypt(typedEmail);
        String decryptedFirst = service.decrypt(encryptedFirst);
        String decryptedSecond = service.decrypt(encryptedSecond);
        String typedEmailHmac = service.hashForLookup(typedEmail);
        String normalizedEmailHmac = service.hashForLookup(normalizedEmail);

        System.out.printf("""
                %-18s | %-64s | %s
                %-18s | %-64s | %s
                %-18s | %-64s | %s
                %-18s | %-64s | %s
                %-18s | %-64s | %s
                """,
                "Step", "First value", "Second value",
                "Input", "[" + typedEmail + "]", "[" + normalizedEmail + "]",
                "Encryption", encryptedFirst, encryptedSecond,
                "Decryption", decryptedFirst, decryptedSecond,
                "HMAC", typedEmailHmac, normalizedEmailHmac);

        assertNotEquals(encryptedFirst, encryptedSecond);
        assertEquals(normalizedEmail, decryptedFirst);
        assertEquals(normalizedEmail, decryptedSecond);
        assertEquals(typedEmailHmac, normalizedEmailHmac);
        assertEquals(64, typedEmailHmac.length());
        assertNotEquals(typedEmailHmac, service.hashForLookup("other@example.com"));
    }

    private static String generateTestKey(SecureRandom random) {
        byte[] key = new byte[32];
        random.nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}