package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.dto.request.PartnerPreferencesRequest;
import com.rabi.matrimony.dto.response.PartnerPreferencesResponse;
import com.rabi.matrimony.dto.response.ApiError;
import com.rabi.matrimony.entity.PartnerPreferencesEntity;
import com.rabi.matrimony.repository.NativeQueries;
import com.rabi.matrimony.repository.PartnerPreferencesRepository;
import com.rabi.matrimony.repository.ProfileRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.rabi.matrimony.repository.NativeQueries.params;

@Service
public class PreferencesService {

    private final NativeQueries queries;
    private final ProfileRepository profiles;
    private final PartnerPreferencesRepository storedPreferences;
    private final AutomaticProfileModeration automaticModeration;

    PreferencesService(NativeQueries queries, ProfileRepository profiles, PartnerPreferencesRepository storedPreferences,
                       AutomaticProfileModeration automaticModeration) {
        this.queries = queries;
        this.profiles = profiles;
        this.storedPreferences = storedPreferences;
        this.automaticModeration = automaticModeration;
    }

    public PartnerPreferencesResponse get() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        return find(accountId).orElseThrow(() -> new ProfileService.ProfileFailure(HttpStatus.NOT_FOUND,
                new ApiError("PREFERENCES_NOT_FOUND", "You have no saved preferences yet.", Map.of())));
    }

    Optional<PartnerPreferencesResponse> find(UUID accountId) {
        return storedPreferences.findByProfileAccountId(accountId).map(PreferencesService::response);
    }

    @Transactional
    public PartnerPreferencesResponse save(PartnerPreferencesRequest preferences) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        Map<String, List<String>> errors = new LinkedHashMap<>();
        checkRange(errors, "maxAge", preferences.minAge(), preferences.maxAge());
        checkRange(errors, "maxHeightCm", preferences.minHeightCm(), preferences.maxHeightCm());
        if (!errors.isEmpty()) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                    new ApiError("VALIDATION_FAILED", "Check the submitted fields.", errors));
        }

        var profile = queries.one(PreferenceOwner.class, "SELECT id, review_confirmed FROM profiles WHERE account_id = :accountId FOR UPDATE", params("accountId", accountId))
                .orElseThrow(() -> new ProfileService.ProfileFailure(HttpStatus.NOT_FOUND,
                        new ApiError("PROFILE_NOT_FOUND", "Create your profile before saving preferences.", Map.of())));
        if (!profile.reviewConfirmed()) {
            throw new ProfileService.ProfileFailure(HttpStatus.CONFLICT, new ApiError("PROFILE_REVIEW_REQUIRED",
                    "Submit your profile for review and select Save profile before setting preferences.", Map.of()));
        }

        // Locking the owning profile serializes every preferences save for this account.
        var stored = storedPreferences.findByProfileId(profile.id())
                .orElseGet(() -> new PartnerPreferencesEntity(profiles.getReferenceById(profile.id())));
        stored.update(preferences.preferredGender(), preferences.minAge(), preferences.maxAge(),
                preferences.minHeightCm(), preferences.maxHeightCm(), normalize(preferences.preferredCity()),
                normalize(preferences.preferredEducation()), normalize(preferences.preferredMaritalStatus()));
        storedPreferences.saveAndFlush(stored);
        automaticModeration.evaluate(profile.id());
        return response(stored);
    }

    private static PartnerPreferencesResponse response(PartnerPreferencesEntity stored) {
        return new PartnerPreferencesResponse(stored.getPreferredGender(), stored.getMinAge(), stored.getMaxAge(),
                stored.getMinHeightCm(), stored.getMaxHeightCm(), stored.getPreferredCity(),
                stored.getPreferredEducation(), stored.getPreferredMaritalStatus());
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
