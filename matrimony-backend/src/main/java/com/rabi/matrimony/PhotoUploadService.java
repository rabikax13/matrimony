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

import java.util.ArrayList;
import java.util.UUID;

@Service
class PhotoUploadService {

    private static final Logger log = LoggerFactory.getLogger(PhotoUploadService.class);

    private final JdbcClient jdbc;
    private final PhotoSanitizer sanitizer;
    private final PhotoObjectStorage storage;
    private final PhotoVariants variants;

    PhotoUploadService(JdbcClient jdbc, PhotoSanitizer sanitizer, PhotoObjectStorage storage, PhotoVariants variants) {
        this.jdbc = jdbc;
        this.sanitizer = sanitizer;
        this.storage = storage;
        this.variants = variants;
    }

    @Transactional
    public PhotoResponse upload(UUID accountId, MultipartFile file) {
        UUID profileId = jdbc.sql("SELECT id FROM profiles WHERE account_id = :accountId")
                .param("accountId", accountId).query(UUID.class).optional()
                .orElseThrow(() -> new PhotoUploadException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND",
                        "Create a profile before uploading photos.", false));

        var photo = sanitizer.sanitize(file);
        UUID photoId = UUID.randomUUID();
        String key = "profiles/" + profileId + "/" + photoId + photo.extension();
        var response = jdbc.sql("""
                INSERT INTO photos (id, profile_id, storage_key, photo_type, variants_ready)
                VALUES (:id, :profileId, :key, :type, true)
                RETURNING id, photo_type AS content_type, approval_status, uploaded_at
                """)
                .param("id", photoId).param("profileId", profileId).param("key", key)
                .param("type", photo.contentType()).query(PhotoResponse.class).single();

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
}
