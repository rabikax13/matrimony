package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.ProfileEntity;
import jakarta.persistence.Tuple;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProfileSearchRepository extends Repository<ProfileEntity, UUID> {

    String PROFILE_FIELDS = """
            p.id, p.full_name, p.gender, p.date_of_birth, p.marital_status,
            p.height_cm, p.city, p.education, p.occupation,
            CASE
                WHEN identity_check.status = 'VERIFIED' THEN 'IDENTITY_VERIFIED'
                WHEN verified_phone.account_id IS NOT NULL AND a.phone_verification_method = 'TWILIO' THEN 'PHONE_VERIFIED'
                WHEN :demo AND identity_check.status = 'DEMO_VERIFIED' THEN 'DEMO_IDENTITY'
                WHEN :demo AND verified_phone.account_id IS NOT NULL AND a.phone_verification_method = 'DEMO' THEN 'DEMO_PHONE'
                ELSE 'NONE'
            END AS verification_badge,
            (SELECT photo.id FROM photos photo
             WHERE photo.profile_id = p.id AND photo.approval_status = 'APPROVED'
             ORDER BY photo.uploaded_at DESC, photo.id DESC LIMIT 1) AS preview_photo_id
            """;

    String PROFILE_FROM = """
            FROM profiles p JOIN accounts a ON a.id = p.account_id
            LEFT JOIN account_private verified_phone ON verified_phone.account_id = a.id
                AND verified_phone.verified_phone_encrypted IS NOT NULL
            LEFT JOIN LATERAL (
                SELECT status FROM identity_verifications
                WHERE account_id = a.id ORDER BY consented_at DESC, id DESC LIMIT 1
            ) identity_check ON true
            """;

    String VISIBLE_MEMBER = ProfileRepository.APPROVED_ACTIVE_MEMBER + """
               AND p.id <> :viewerProfile
               AND NOT EXISTS (
                   SELECT 1 FROM blocks b
                   WHERE (b.blocker_profile_id = :viewerProfile AND b.blocked_profile_id = p.id)
                      OR (b.blocker_profile_id = p.id AND b.blocked_profile_id = :viewerProfile)
               )
            """;

    @Query(value = "SELECT " + PROFILE_FIELDS + ", p.created_at " + PROFILE_FROM + " WHERE " + VISIBLE_MEMBER + """
              AND (CAST(:gender AS varchar) IS NULL OR p.gender = :gender)
              AND (CAST(:oldEnough AS date) IS NULL OR p.date_of_birth <= :oldEnough)
              AND (CAST(:tooOld AS date) IS NULL OR p.date_of_birth > :tooOld)
              AND (CAST(:minHeight AS integer) IS NULL OR p.height_cm >= :minHeight)
              AND (CAST(:maxHeight AS integer) IS NULL OR p.height_cm <= :maxHeight)
              AND (CAST(:city AS varchar) IS NULL OR lower(p.city) = lower(:city))
              AND (CAST(:education AS varchar) IS NULL OR lower(p.education) = lower(:education))
              AND (CAST(:maritalStatus AS varchar) IS NULL OR lower(p.marital_status) = lower(:maritalStatus))
              AND (CAST(:beforeCreatedAt AS timestamptz) IS NULL OR (p.created_at, p.id) < (:beforeCreatedAt, :beforeId))
            ORDER BY p.created_at DESC, p.id DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<Tuple> findVisibleProfiles(UUID viewerProfile, boolean demo, String gender, LocalDate oldEnough, LocalDate tooOld,
                                    Integer minHeight, Integer maxHeight, String city, String education, String maritalStatus,
                                    OffsetDateTime beforeCreatedAt, UUID beforeId, int limit);

    @Query(value = "SELECT " + PROFILE_FIELDS + ", p.about_me, p.account_id " + PROFILE_FROM
            + " WHERE p.id = :profileId AND " + VISIBLE_MEMBER, nativeQuery = true)
    Optional<Tuple> findVisibleProfile(UUID viewerProfile, UUID profileId, boolean demo);

    @Query(value = """
            SELECT gender, date_of_birth, height_cm, city, education, marital_status
            FROM profiles WHERE id = :profileId
            """, nativeQuery = true)
    Optional<Tuple> findCandidate(UUID profileId);
}
