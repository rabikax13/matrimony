package com.rabi.matrimony.service;

import com.rabi.matrimony.constants.PhotoVariant;
import com.rabi.matrimony.dto.response.PhotoPreview;

import com.rabi.matrimony.dto.response.PhotoResponse;
import com.rabi.matrimony.mapper.PhotoMapper;
import com.rabi.matrimony.repository.PhotoRepository;
import com.rabi.matrimony.exception.PhotoUploadException;
import com.rabi.matrimony.integration.PhotoObjectStorage;
import com.rabi.matrimony.security.EmailCryptoService;
import com.rabi.matrimony.utils.SecurityUtil;

import com.rabi.matrimony.repository.ProfileRepository;

import org.springframework.http.HttpStatus;
import com.rabi.matrimony.repository.NativeQueries;

import static com.rabi.matrimony.repository.NativeQueries.params;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class PhotoDelivery {

    public static final String CONTENT_PATH = "/api/photo-content";
    static final long LINK_SECONDS = 120;

    private static final String READ_PHOTO = """
            WITH eligible_viewer AS (
                SELECT p.id FROM profiles p JOIN accounts a ON a.id = p.account_id
                WHERE p.account_id = :viewer AND %s
            )
            SELECT photo.storage_key, photo.variants_ready, p.account_id = :viewer AS owns_photo
            FROM photos photo JOIN profiles p ON p.id = photo.profile_id
            JOIN accounts a ON a.id = p.account_id
            WHERE photo.id = :photo AND a.status = 'ACTIVE' AND (
                p.account_id = :viewer OR :admin OR (
                    photo.approval_status = 'APPROVED' AND %s
                    AND EXISTS (SELECT 1 FROM eligible_viewer v WHERE %s)
                )
            )
            """.formatted(ProfileRepository.APPROVED_ACTIVE_MEMBER,
                ProfileRepository.APPROVED_ACTIVE_MEMBER, MemberSafetyService.visiblePair("v.id", "p.id"));

    private final NativeQueries queries;
    private final PhotoRepository photos;
    private final EmailCryptoService crypto;
    private final PhotoObjectStorage storage;
    private final PhotoVariants variants;
    private final AdminAudit audit;
    private final BillingService billing;

    PhotoDelivery(NativeQueries queries, PhotoRepository photos, EmailCryptoService crypto, PhotoObjectStorage storage,
                  PhotoVariants variants, AdminAudit audit, BillingService billing) {
        this.queries = queries;
        this.photos = photos;
        this.crypto = crypto;
        this.storage = storage;
        this.variants = variants;
        this.audit = audit;
        this.billing = billing;
    }

    public List<PhotoPreview> memberPhotos() {
        UUID owner = SecurityUtil.getCurrentAccountId();
        return photos.findByOwner(owner).stream()
                .map(PhotoMapper::response)
                .map(photo -> new PhotoPreview(photo, link(owner, photo.id(), PhotoVariant.BLURRED)))
                .toList();
    }

    public String link(UUID viewer, UUID photo, PhotoVariant variant) {
        long expiry = Instant.now().getEpochSecond() + LINK_SECONDS;
        return CONTENT_PATH + "/" + photo + "?variant=" + variant + "&expires=" + expiry
                + "&signature=" + signature(viewer, photo, variant, expiry);
    }

    public byte[] readCurrent(UUID photo, PhotoVariant variant, long expiry, String signature) {
        return read(SecurityUtil.getCurrentAccountId(), SecurityUtil.isAdmin(), photo, variant, expiry, signature);
    }

    public byte[] read(UUID viewer, boolean admin, UUID photo, PhotoVariant variant, long expiry, String signature) {
        long now = Instant.now().getEpochSecond();
        if (expiry <= now || expiry > now + LINK_SECONDS || !signature.matches("[0-9a-f]{64}")
                || !MessageDigest.isEqual(signature.getBytes(StandardCharsets.US_ASCII),
                        signature(viewer, photo, variant, expiry).getBytes(StandardCharsets.US_ASCII))) {
            throw new PhotoUploadException(HttpStatus.FORBIDDEN, "PHOTO_LINK_INVALID",
                    "This photo link has expired or is invalid.", false);
        }
        if (admin) audit.requireAdmin(viewer);
        if (!admin && variant != PhotoVariant.BLURRED) {
            throw new PhotoUploadException(HttpStatus.FORBIDDEN, "PHOTO_LINK_INVALID", "This photo link is invalid.", false);
        }

        var key = queries.one(StoredPhoto.class, READ_PHOTO,
                params("photo", photo, "viewer", viewer, "admin", admin)).orElseThrow(() ->
                        new PhotoUploadException(HttpStatus.NOT_FOUND, "PHOTO_NOT_FOUND", "Photo unavailable.", false));
        if (!admin && !key.ownsPhoto() && !billing.hasPlus(viewer)) {
            throw BillingService.plusRequired("Matrimony Plus is required to view other members’ photos.");
        }
        return key.variantsReady() ? storage.read(variant.key(key.storageKey()))
                : variants.render(storage.read(key.storageKey()), variant).content();
    }

    private String signature(UUID viewer, UUID photo, PhotoVariant variant, long expiry) {
        return crypto.signPhotoLink(viewer + ":" + photo + ":" + variant + ":" + expiry);
    }


    record StoredPhoto(String storageKey, boolean variantsReady, boolean ownsPhoto) {}
}
