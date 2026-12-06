package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.PhotoEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PhotoRepository extends JpaRepository<PhotoEntity, UUID> {
    Optional<PhotoEntity> findFirstByProfileIdAndDigestOrderByUploadedAtAscIdAsc(UUID profileId, String digest);

    @Query(value = """
            SELECT photo.* FROM photos photo JOIN profiles profile ON profile.id = photo.profile_id
            WHERE profile.account_id = :owner
            ORDER BY photo.uploaded_at DESC, photo.id DESC
            """, nativeQuery = true)
    List<PhotoEntity> findByOwner(UUID owner);
}
