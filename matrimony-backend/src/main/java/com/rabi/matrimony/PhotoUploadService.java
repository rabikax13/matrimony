package com.rabi.matrimony;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.UUID;

@Service
class PhotoUploadService {

    private static final Logger log = LoggerFactory.getLogger(PhotoUploadService.class);

    private final JdbcClient jdbc;
    private final PhotoSanitizer sanitizer;
    private final PhotoObjectStorage storage;
    private final PhotoVariants variants;

    PhotoUploadService(JdbcClient jdbc, PhotoSanitizer sanitizer, PhotoObjectStorage storage,
                       PhotoVariants variants) {
        this.jdbc = jdbc;
        this.sanitizer = sanitizer;
        this.storage = storage;
        this.variants = variants;
    }

    @Transactional
    public PhotoResponse upload(UUID accountId, MultipartFile file) {
        var photo = sanitizer.sanitize(file);
        String digest = fingerprint(photo.content());
        UUID profileId = jdbc.sql("SELECT id FROM profiles WHERE account_id = :accountId FOR UPDATE")
                .param("accountId", accountId).query(UUID.class).optional()
                .orElseThrow(() -> new PhotoUploadException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND",
                        "Create a profile before uploading photos.", false));

        var existing = jdbc.sql("""
                SELECT id, photo_type AS content_type, approval_status, uploaded_at
                FROM photos WHERE profile_id = :profileId AND content_sha256 = :digest
                ORDER BY uploaded_at, id LIMIT 1
                """).param("profileId", profileId).param("digest", digest).query(PhotoResponse.class).optional();
        if (existing.isPresent()) {
            var prior = existing.orElseThrow();
            if ("REJECTED".equals(prior.approvalStatus())) {
                throw new PhotoUploadException(HttpStatus.CONFLICT, "PHOTO_ALREADY_REJECTED",
                        "This photo was previously rejected. Choose a different photo.", true);
            }
            return prior;
        }

        UUID photoId = UUID.randomUUID();
        String key = "profiles/" + profileId + "/" + photoId + photo.extension();
        var response = jdbc.sql("""
                INSERT INTO photos (id, profile_id, storage_key, photo_type, variants_ready, content_sha256)
                VALUES (:id, :profileId, :key, :type, true, :digest)
                RETURNING id, photo_type AS content_type, approval_status, uploaded_at
                """)
                .param("id", photoId).param("profileId", profileId).param("key", key)
                .param("type", photo.contentType()).param("digest", digest).query(PhotoResponse.class).single();

        var attemptedKeys = new ArrayList<String>();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    for (String attemptedKey : attemptedKeys) {
                        try {
                            storage.delete(attemptedKey);
                        } catch (RuntimeException exception) {
                            log.warn("Could not clean up an object for rolled-back photo {}", photoId);
                        }
                    }
                }
            }
        });
        attemptedKeys.add(key);
        storage.put(key, photo);
        for (var variant : PhotoVariants.Variant.values()) {
            String variantKey = variant.key(key);
            var derivative = variants.render(photo.content(), variant);
            attemptedKeys.add(variantKey);
            storage.put(variantKey, derivative);
        }
        return response;
    }

    private static String fingerprint(byte[] contents) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contents));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
