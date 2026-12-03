package com.rabi.matrimony;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
class AdminTotp {

    private static final Logger log = LoggerFactory.getLogger(AdminTotp.class);
    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private final Map<UUID, byte[]> secrets;
    private final JdbcClient jdbc;
    private final AdminAudit audit;

    AdminTotp(@Value("${app.admin.totp-secrets:}") String configuration, JdbcClient jdbc, AdminAudit audit) {
        this.jdbc = jdbc;
        this.audit = audit;
        secrets = loadSecrets(configuration);
    }

    private Map<UUID, byte[]> loadSecrets(String configuration) {
        try {
            return parseSecrets(configuration);
        } catch (IllegalArgumentException invalid) {
            log.warn("Invalid ADMIN_TOTP_SECRETS. Admin sign-in is unavailable until it is corrected.");
            return Map.of();
        }
    }

    private Map<UUID, byte[]> parseSecrets(String configuration) {
        if (configuration.isBlank()) return Map.of();
        Map<UUID, byte[]> parsed = new HashMap<>();
        for (String entry : configuration.split(",", -1)) {
            String[] pair = entry.strip().split("=", -1);
            if (pair.length != 2 || !pair[0].matches("[0-9a-fA-F-]{36}")
                    || !pair[1].matches("[A-Z2-7]{32}")) {
                throw new IllegalArgumentException("Invalid administrator TOTP configuration");
            }
            UUID id = UUID.fromString(pair[0]);
            byte[] key = decode(pair[1]);
            if (parsed.containsKey(id) || parsed.values().stream().anyMatch(other -> Arrays.equals(key, other))) {
                throw new IllegalArgumentException("Each administrator requires a distinct TOTP secret");
            }
            parsed.put(id, key);
        }
        return Map.copyOf(parsed);
    }

    boolean configured(UUID accountId) {
        return secrets.containsKey(accountId);
    }

    @Transactional
    public boolean verify(UUID accountId, String code) {
        if (!audit.isActiveAdmin(accountId)) {
            return false;
        }
        byte[] key = secrets.get(accountId);
        if (key != null) {
            long currentStep = Instant.now().getEpochSecond() / 30;
            for (long step : new long[] {currentStep, currentStep - 1, currentStep + 1}) {
                if (!MessageDigest.isEqual(code.getBytes(StandardCharsets.US_ASCII),
                        codeForStep(key, step).getBytes(StandardCharsets.US_ASCII))) {
                    continue;
                }
                int updated = jdbc.sql("""
                        INSERT INTO admin_totp_usage (account_id, last_used_step) VALUES (:id, :step)
                        ON CONFLICT (account_id) DO UPDATE SET last_used_step = EXCLUDED.last_used_step
                        WHERE admin_totp_usage.last_used_step < EXCLUDED.last_used_step
                        """).param("id", accountId).param("step", step).update();
                if (updated == 1) {
                    audit.record(accountId, "ADMIN_LOGIN_VERIFIED", null, null);
                    return true;
                }
                break;
            }
        }
        audit.record(accountId, "ADMIN_LOGIN_REJECTED", null, null);
        return false;
    }

    static String codeForStep(byte[] key, long step) {
        try {
            var mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] digest = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(step).array());
            int offset = digest[digest.length - 1] & 15;
            int code = (ByteBuffer.wrap(digest, offset, 4).getInt() & Integer.MAX_VALUE) % 1_000_000;
            return String.format(Locale.ROOT, "%06d", code);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("TOTP is unavailable", e);
        }
    }

    private static byte[] decode(String value) {
        byte[] bytes = new byte[20];
        int buffer = 0;
        int bits = 0;
        int index = 0;
        for (int i = 0; i < value.length(); i++) {
            buffer = (buffer << 5) | BASE32.indexOf(value.charAt(i));
            bits += 5;
            if (bits >= 8) {
                bits -= 8;
                bytes[index++] = (byte) (buffer >>> bits);
            }
        }
        return bytes;
    }
}
