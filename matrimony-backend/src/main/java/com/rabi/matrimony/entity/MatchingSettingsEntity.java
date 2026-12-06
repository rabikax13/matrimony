package com.rabi.matrimony.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "matching_settings")
public class MatchingSettingsEntity {

    @Id
    @Column(name = "profile_id")
    private UUID profileId;

    @Column(name = "birth_star")
    private Short birthStar;

    @Column(name = "birth_pada")
    private Short birthPada;

    @Column(name = "share_visits", nullable = false)
    private boolean shareVisits;

    protected MatchingSettingsEntity() {}

}
