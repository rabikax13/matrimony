package com.rabi.matrimony;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
class PhotoDelivery {

    static final String CONTENT_PATH = "/api/photo-content";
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
            """.formatted(ApprovedMemberProfiles.APPROVED_ACTIVE_MEMBER,
                ApprovedMemberProfiles.APPROVED_ACTIVE_MEMBER, MemberSafetyService.visiblePair("v.id", "p.id"));

    private final JdbcClient jdbc;
    private final EmailCryptoService crypto;
    private final PhotoObjectStorage storage;
    private final PhotoVariants variants;
    private final AdminAudit audit;
    private final BillingService billing;

    PhotoDelivery(JdbcClient jdbc, EmailCryptoService crypto, PhotoObjectStorage storage,
                  PhotoVariants variants, AdminAudit audit, BillingService billing) {
        this.jdbc = jdbc;
        this.crypto = crypto;
        this.storage = storage;
        this.variants = variants;
        this.audit = audit;
        this.billing = billing;
    }

    List<Preview> memberPhotos(UUID owner) {
        return jdbc.sql("""
                SELECT p.id, p.photo_type AS content_type, p.approval_status, p.uploaded_at
                FROM photos p JOIN profiles f ON f.id = p.profile_id
                WHERE f.account_id = :owner
                ORDER BY p.uploaded_at DESC, p.id DESC
                """).param("owner", owner).query(PhotoResponse.class).list().stream()
                .map(photo -> new Preview(photo, link(owner, photo.id(), PhotoVariants.Variant.BLURRED)))
                .toList();
    }

    String link(UUID viewer, UUID photo, PhotoVariants.Variant variant) {
        long expiry = Instant.now().getEpochSecond() + LINK_SECONDS;
        return CONTENT_PATH + "/" + photo + "?variant=" + variant + "&expires=" + expiry
                + "&signature=" + signature(viewer, photo, variant, expiry);
    }

    byte[] read(UUID viewer, boolean admin, UUID photo, PhotoVariants.Variant variant, long expiry, String signature) {
        long now = Instant.now().getEpochSecond();
        if (expiry <= now || expiry > now + LINK_SECONDS || !signature.matches("[0-9a-f]{64}")
                || !MessageDigest.isEqual(signature.getBytes(StandardCharsets.US_ASCII),
                        signature(viewer, photo, variant, expiry).getBytes(StandardCharsets.US_ASCII))) {
            throw new PhotoUploadException(HttpStatus.FORBIDDEN, "PHOTO_LINK_INVALID",
                    "This photo link has expired or is invalid.", false);
        }
        if (admin) audit.requireAdmin(viewer);
        if (!admin && variant != PhotoVariants.Variant.BLURRED) {
            throw new PhotoUploadException(HttpStatus.FORBIDDEN, "PHOTO_LINK_INVALID", "This photo link is invalid.", false);
        }

        var key = jdbc.sql(READ_PHOTO).param("photo", photo).param("viewer", viewer).param("admin", admin)
                .query(StoredPhoto.class).optional().orElseThrow(() ->
                        new PhotoUploadException(HttpStatus.NOT_FOUND, "PHOTO_NOT_FOUND", "Photo unavailable.", false));
        if (!admin && !key.ownsPhoto() && !billing.hasPlus(viewer)) {
            throw BillingService.plusRequired("Matrimony Plus is required to view other members’ photos.");
        }
        return key.variantsReady() ? storage.read(variant.key(key.storageKey()))
                : variants.render(storage.read(key.storageKey()), variant).content();
    }

    private String signature(UUID viewer, UUID photo, PhotoVariants.Variant variant, long expiry) {
        return crypto.signPhotoLink(viewer + ":" + photo + ":" + variant + ":" + expiry);
    }

    record Preview(PhotoResponse photo, String previewUrl) {}
    record StoredPhoto(String storageKey, boolean variantsReady, boolean ownsPhoto) {}
}
