package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.constants.PhotoVariant;
import com.rabi.matrimony.dto.response.PhotoResponse;
import com.rabi.matrimony.entity.PhotoEntity;
import com.rabi.matrimony.mapper.PhotoMapper;
import com.rabi.matrimony.repository.PhotoRepository;
import com.rabi.matrimony.repository.ProfileRepository;
import com.rabi.matrimony.exception.PhotoUploadException;
import com.rabi.matrimony.integration.PhotoObjectStorage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import com.rabi.matrimony.repository.NativeQueries;

import static com.rabi.matrimony.repository.NativeQueries.params;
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
public class PhotoUploadService {

    private static final Logger log = LoggerFactory.getLogger(PhotoUploadService.class);

    private final NativeQueries queries;
    private final ProfileRepository profiles;
    private final PhotoRepository photos;
    private final PhotoSanitizer sanitizer;
    private final PhotoObjectStorage storage;
    private final PhotoVariants variants;

    PhotoUploadService(NativeQueries queries, ProfileRepository profiles, PhotoRepository photos,
                       PhotoSanitizer sanitizer, PhotoObjectStorage storage,
                       PhotoVariants variants) {
        this.queries = queries;
        this.profiles = profiles;
        this.photos = photos;
        this.sanitizer = sanitizer;
        this.storage = storage;
        this.variants = variants;
    }

    @Transactional
    public PhotoResponse upload(MultipartFile file) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        var photo = sanitizer.sanitize(file);
        String digest = fingerprint(photo.content());
        UUID profileId = queries.one(UUID.class, "SELECT id FROM profiles WHERE account_id = :accountId FOR UPDATE",
                params("accountId", accountId))
                .orElseThrow(() -> new PhotoUploadException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND",
                        "Create a profile before uploading photos.", false));

        var existing = photos.findFirstByProfileIdAndDigestOrderByUploadedAtAscIdAsc(profileId, digest)
                .map(PhotoMapper::response);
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
        var entity = new PhotoEntity(photoId, profiles.getReferenceById(profileId),
                key, photo.contentType(), digest);
        var response = PhotoMapper.response(photos.saveAndFlush(entity));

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
        for (var variant : PhotoVariant.values()) {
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
