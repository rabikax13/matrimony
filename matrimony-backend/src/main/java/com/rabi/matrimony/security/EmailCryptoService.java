package com.rabi.matrimony.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

@Service
public class EmailCryptoService {

    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final String ENCRYPTION_ALGORITHM = "AES/GCM/NoPadding";
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec encryptionKey;
    private final SecretKeySpec hmacKey;

    public EmailCryptoService(
            @Value("${app.security.email-encryption-key}") String encryptionKeyBase64,
            @Value("${app.security.email-hmac-key}") String hmacKeyBase64) {
        byte[] encryptionKeyBytes = decodeKey(encryptionKeyBase64, "Email encryption key");
        byte[] hmacKeyBytes = decodeKey(hmacKeyBase64, "Email HMAC key");

        if (java.security.MessageDigest.isEqual(encryptionKeyBytes, hmacKeyBytes)) {
            throw new IllegalArgumentException("Email encryption and HMAC require separate keys");
        }

        this.encryptionKey = new SecretKeySpec(encryptionKeyBytes, "AES");
        this.hmacKey = new SecretKeySpec(hmacKeyBytes, HMAC_ALGORITHM);
    }

    public String encrypt(String email) {
        return encryptPrivateValue(normalize(email));
    }

    public String encryptContactNumber(String number) {
        return encryptPrivateValue(number);
    }

    private String encryptPrivateValue(String value) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);

        try {
            Cipher cipher = Cipher.getInstance(ENCRYPTION_ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, new GCMParameterSpec(TAG_BITS, iv));

            byte[] plaintext = value.getBytes(StandardCharsets.UTF_8);
            byte[] ciphertextWithTag = cipher.doFinal(plaintext);
            byte[] storedValue = ByteBuffer.allocate(iv.length + ciphertextWithTag.length)
                    .put(iv)
                    .put(ciphertextWithTag)
                    .array();

            return Base64.getEncoder().encodeToString(storedValue);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not encrypt private account information", e);
        }
    }

    public String decrypt(String encryptedEmail) {
        byte[] storedValue = Base64.getDecoder().decode(encryptedEmail);
        if (storedValue.length < IV_BYTES + TAG_BITS / Byte.SIZE) {
            throw new IllegalArgumentException("Encrypted email is too short");
        }

        ByteBuffer buffer = ByteBuffer.wrap(storedValue);
        byte[] iv = new byte[IV_BYTES];
        buffer.get(iv);
        byte[] ciphertextWithTag = new byte[buffer.remaining()];
        buffer.get(ciphertextWithTag);

        try {
            Cipher cipher = Cipher.getInstance(ENCRYPTION_ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(ciphertextWithTag), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Could not authenticate or decrypt email", e);
        }
    }

    public String hashForLookup(String email) {
        return hmac(normalize(email));
    }

    public String hashMobileForLookup(String mobile) {
        return hmac("mobile-login:" + mobile);
    }

    public String hashMobileCode(UUID accountId, String purpose, String code) {
        return hmac("mobile-auth-otp:" + accountId + ":" + purpose + ":" + code);
    }

    public String hashSignupCode(java.util.UUID accountId, String code) {
        return hmac("signup-otp:" + accountId + ":" + code);
    }

    public String hashLoginCode(java.util.UUID accountId, String code) {
        return hmac("login-otp:" + accountId + ":" + code);
    }

    public String hashPhoneCode(java.util.UUID accountId, String phone, String code) {
        return hmac("phone-otp:" + accountId + ":" + phone + ":" + code);
    }

    public String signPhotoLink(String value) {
        return hmac("photo-link:" + value);
    }

    private String hmac(String input) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(hmacKey);
            byte[] hash = mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not compute email HMAC", e);
        }
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static byte[] decodeKey(String base64, String name) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(name + " must be valid Base64");
        }

        if (bytes.length != KEY_BYTES) {
            throw new IllegalArgumentException(name + " must decode to exactly 32 bytes");
        }
        return bytes;
    }
}