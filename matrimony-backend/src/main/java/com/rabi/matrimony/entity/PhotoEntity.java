package com.rabi.matrimony.entity;

import com.rabi.matrimony.constants.PhotoStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "photos")
public class PhotoEntity {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "profile_id")
    private ProfileEntity profile;

    @Column(name = "storage_key", nullable = false)
    private String storageKey;

    @Column(name = "photo_type", length = 30, nullable = false)
    private String contentType;

    @Column(name = "approval_status", length = 30, nullable = false)
    @Enumerated(EnumType.STRING)
    private PhotoStatus approvalStatus;

    @Column(name = "variants_ready", nullable = false)
    private boolean variantsReady;

    @Column(name = "content_sha256", length = 64)
    private String digest;

    @Generated(event = EventType.INSERT)
    @Column(name = "uploaded_at", insertable = false, updatable = false)
    private OffsetDateTime uploadedAt;

    protected PhotoEntity() {}

    public PhotoEntity(UUID id, ProfileEntity profile, String key, String contentType, String digest) {
        this.id = id;
        this.profile = profile;
        this.storageKey = key;
        this.contentType = contentType;
        this.digest = digest;
        this.approvalStatus = PhotoStatus.PENDING;
        this.variantsReady = true;
    }

    public UUID id() { return id; }
    public String contentType() { return contentType; }
    public PhotoStatus approvalStatus() { return approvalStatus; }
    public OffsetDateTime uploadedAt() { return uploadedAt; }
}
