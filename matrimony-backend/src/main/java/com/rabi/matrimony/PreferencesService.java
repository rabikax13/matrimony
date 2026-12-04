package com.rabi.matrimony;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
class PreferencesService {

    private static final String FIELDS = """
            preferred_gender, min_age, max_age, min_height_cm, max_height_cm,
            preferred_city, preferred_education, preferred_marital_status
            """;

    private final JdbcClient jdbc;
    private final AutomaticProfileModeration automaticModeration;

    PreferencesService(JdbcClient jdbc, AutomaticProfileModeration automaticModeration) {
        this.jdbc = jdbc;
        this.automaticModeration = automaticModeration;
    }

    PartnerPreferences get(UUID accountId) {
        return find(accountId).orElseThrow(() -> new ProfileService.ProfileFailure(HttpStatus.NOT_FOUND,
                new ApiError("PREFERENCES_NOT_FOUND", "You have no saved preferences yet.", Map.of())));
    }

    Optional<PartnerPreferences> find(UUID accountId) {
        return jdbc.sql("SELECT " + FIELDS + """
                FROM partner_preferences p JOIN profiles f ON p.profile_id = f.id
                WHERE f.account_id = :accountId
                """)
                .param("accountId", accountId)
                .query(PartnerPreferences.class)
                .optional();
    }

    @Transactional
    public PartnerPreferences save(UUID accountId, PartnerPreferences preferences) {
        Map<String, List<String>> errors = new LinkedHashMap<>();
        checkRange(errors, "maxAge", preferences.minAge(), preferences.maxAge());
        checkRange(errors, "maxHeightCm", preferences.minHeightCm(), preferences.maxHeightCm());
        if (!errors.isEmpty()) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                    new ApiError("VALIDATION_FAILED", "Check the submitted fields.", errors));
        }

        var profile = jdbc.sql("SELECT id, review_confirmed FROM profiles WHERE account_id = :accountId FOR UPDATE")
                .param("accountId", accountId).query(PreferenceOwner.class).optional()
                .orElseThrow(() -> new ProfileService.ProfileFailure(HttpStatus.NOT_FOUND,
                        new ApiError("PROFILE_NOT_FOUND", "Create your profile before saving preferences.", Map.of())));
        if (!profile.reviewConfirmed()) {
            throw new ProfileService.ProfileFailure(HttpStatus.CONFLICT, new ApiError("PROFILE_REVIEW_REQUIRED",
                    "Submit your profile for review and select Save profile before setting preferences.", Map.of()));
        }

        var saved = jdbc.sql("INSERT INTO partner_preferences (id, profile_id, " + FIELDS + ") " + """
                VALUES (:id, :profileId, :gender, :minAge, :maxAge, :minHeight, :maxHeight, :city, :education, :maritalStatus)
                ON CONFLICT (profile_id) DO UPDATE SET
                    preferred_gender = EXCLUDED.preferred_gender,
                    min_age = EXCLUDED.min_age, max_age = EXCLUDED.max_age,
                    min_height_cm = EXCLUDED.min_height_cm, max_height_cm = EXCLUDED.max_height_cm,
                    preferred_city = EXCLUDED.preferred_city, preferred_education = EXCLUDED.preferred_education,
                    preferred_marital_status = EXCLUDED.preferred_marital_status
                RETURNING
                """ + FIELDS)
                .param("id", UUID.randomUUID())
                .param("profileId", profile.id())
                .param("gender", preferences.preferredGender() == null ? null : preferences.preferredGender().name())
                .param("minAge", preferences.minAge())
                .param("maxAge", preferences.maxAge())
                .param("minHeight", preferences.minHeightCm())
                .param("maxHeight", preferences.maxHeightCm())
                .param("city", normalize(preferences.preferredCity()))
                .param("education", normalize(preferences.preferredEducation()))
                .param("maritalStatus", normalize(preferences.preferredMaritalStatus()))
                .query(PartnerPreferences.class).single();
        automaticModeration.evaluate(profile.id());
        return saved;
    }

    private record PreferenceOwner(UUID id, boolean reviewConfirmed) {}

    private void checkRange(Map<String, List<String>> errors, String field, Integer minimum, Integer maximum) {
        if (minimum != null && maximum != null && maximum < minimum) {
            errors.put(field, List.of("The maximum must be at least the minimum."));
        }
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
