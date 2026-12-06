package com.rabi.matrimony.entity;

import com.rabi.matrimony.constants.Gender;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "partner_preferences")
public class PartnerPreferencesEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "profile_id", nullable = false, unique = true)
    private ProfileEntity profile;

    @Enumerated(EnumType.STRING)
    @Column(name = "preferred_gender", length = 30)
    private Gender preferredGender;

    @Column(name = "min_age")
    private Integer minAge;

    @Column(name = "max_age")
    private Integer maxAge;

    @Column(name = "min_height_cm")
    private Integer minHeightCm;

    @Column(name = "max_height_cm")
    private Integer maxHeightCm;

    @Column(name = "preferred_city", length = 100)
    private String preferredCity;

    @Column(name = "preferred_education", length = 150)
    private String preferredEducation;

    @Column(name = "preferred_marital_status", length = 50)
    private String preferredMaritalStatus;

    protected PartnerPreferencesEntity() {}

    public PartnerPreferencesEntity(ProfileEntity profile) {
        this.profile = profile;
    }

    public void update(Gender gender, Integer minAge, Integer maxAge, Integer minHeightCm, Integer maxHeightCm,
                       String city, String education, String maritalStatus) {
        this.preferredGender = gender;
        this.minAge = minAge;
        this.maxAge = maxAge;
        this.minHeightCm = minHeightCm;
        this.maxHeightCm = maxHeightCm;
        this.preferredCity = city;
        this.preferredEducation = education;
        this.preferredMaritalStatus = maritalStatus;
    }

    public Gender getPreferredGender() { return preferredGender; }
    public Integer getMinAge() { return minAge; }
    public Integer getMaxAge() { return maxAge; }
    public Integer getMinHeightCm() { return minHeightCm; }
    public Integer getMaxHeightCm() { return maxHeightCm; }
    public String getPreferredCity() { return preferredCity; }
    public String getPreferredEducation() { return preferredEducation; }
    public String getPreferredMaritalStatus() { return preferredMaritalStatus; }
}
