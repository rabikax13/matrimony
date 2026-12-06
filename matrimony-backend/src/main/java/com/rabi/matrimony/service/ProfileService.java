package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.dto.response.ApiError;
import com.rabi.matrimony.dto.request.ProfileRequest;
import com.rabi.matrimony.dto.response.ProfileResponse;
import com.rabi.matrimony.repository.ProfileRepository;
import com.rabi.matrimony.repository.ProfileWrites;
import com.rabi.matrimony.security.ContactNumberFilter;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ProfileService {

    static final ZoneId AGE_ZONE = ZoneId.of("Asia/Kolkata");

    private final ProfileRepository profiles;
    private final ProfileWrites writes;
    private final ContactNumberFilter contactFilter;
    private final AutomaticProfileModeration automaticModeration;

    ProfileService(ProfileRepository profiles, ProfileWrites writes, ContactNumberFilter contactFilter,
                   AutomaticProfileModeration automaticModeration) {
        this.profiles = profiles;
        this.writes = writes;
        this.contactFilter = contactFilter;
        this.automaticModeration = automaticModeration;
    }

    public ProfileResponse get() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        return getByAccount(accountId);
    }

    private ProfileResponse getByAccount(UUID accountId) {
        return profiles.findByAccountId(accountId).orElseThrow(this::profileNotFound);
    }

    @Transactional
    public ProfileResponse create(ProfileRequest request) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        validate(request);
        if (!writes.insert(accountId, request)) {
            throw new ProfileFailure(HttpStatus.CONFLICT,
                    new ApiError("PROFILE_ALREADY_EXISTS", "You already have a profile.", Map.of()));
        }
        return getByAccount(accountId);
    }

    @Transactional
    public ProfileResponse update(ProfileRequest request) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        validate(request);
        if (!writes.update(accountId, request)) throw profileNotFound();
        return getByAccount(accountId);
    }

    @Transactional
    public void confirmReview() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        var confirmed = writes.confirmReview(accountId);
        if (confirmed.isEmpty()) {
            if (profiles.existsByAccountIdAndApprovalStatusIn(accountId, List.of("PENDING", "APPROVED"))) {
                throw new ProfileFailure(HttpStatus.CONFLICT, new ApiError("PROFILE_PHOTO_REQUIRED",
                        "Upload a profile photo before saving.", Map.of()));
            }
            throw new ProfileFailure(HttpStatus.CONFLICT, new ApiError("PROFILE_REVIEW_REQUIRED",
                    "Submit your profile for review before saving it.", Map.of()));
        }
        automaticModeration.evaluate(confirmed.orElseThrow());
    }

    private void validate(ProfileRequest request) {
        Map<String, List<String>> errors = new LinkedHashMap<>();
        int minimumAge = request.gender().minimumAge();
        if (request.dateOfBirth().isAfter(LocalDate.now(AGE_ZONE).minusYears(minimumAge))) {
            errors.put("dateOfBirth", List.of("You must be at least " + minimumAge + " years old."));
        }
        checkContact(errors, "fullName", request.fullName());
        checkContact(errors, "maritalStatus", request.maritalStatus());
        checkContact(errors, "city", request.city());
        checkContact(errors, "education", request.education());
        checkContact(errors, "occupation", request.occupation());
        checkContact(errors, "aboutMe", request.aboutMe());
        if (!errors.isEmpty()) {
            throw new ProfileFailure(HttpStatus.BAD_REQUEST,
                    new ApiError("VALIDATION_FAILED", "Check the submitted fields.", errors));
        }
    }

    private void checkContact(Map<String, List<String>> errors, String field, String value) {
        if (contactFilter.containsContact(value)) {
            errors.put(field, List.of("Remove phone numbers, email addresses, links, or social handles."));
        }
    }

    private ProfileFailure profileNotFound() {
        return new ProfileFailure(HttpStatus.NOT_FOUND,
                new ApiError("PROFILE_NOT_FOUND", "You do not have a profile yet.", Map.of()));
    }

    public static final class ProfileFailure extends RuntimeException {

        public final HttpStatus status;
        public final ApiError error;

        public ProfileFailure(HttpStatus status, ApiError error) {
            super(error.message());
            this.status = status;
            this.error = error;
        }
    }
}
