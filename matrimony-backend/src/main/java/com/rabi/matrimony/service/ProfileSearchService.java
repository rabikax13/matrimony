package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.constants.PhotoVariant;
import com.rabi.matrimony.constants.Gender;
import com.rabi.matrimony.constants.VerificationBadge;
import com.rabi.matrimony.dto.response.PartnerPreferencesResponse;
import com.rabi.matrimony.dto.request.ProfileSearchRequest;
import com.rabi.matrimony.dto.response.ApiError;
import com.rabi.matrimony.dto.response.ProfileSearchResponse;
import com.rabi.matrimony.dto.response.ProfileDetail;
import com.rabi.matrimony.repository.NativeQueries;
import com.rabi.matrimony.repository.ProfileSearchRepository;
import jakarta.persistence.Tuple;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;

@Service
public class ProfileSearchService {

    private static final int DEFAULT_SIZE = 20;
    private final ProfileSearchRepository search;
    private final PreferencesService preferences;
    private final MatchScoreService matchScores;
    private final ApprovedMemberProfiles approvedProfiles;
    private final InterestService interests;
    private final PhotoDelivery photos;
    private final MatchingService matching;
    private final PoruthamService porutham;
    private final TrustVerificationService trust;
    private final BillingService billing;

    ProfileSearchService(ProfileSearchRepository search, PreferencesService preferences, MatchScoreService matchScores,
                         ApprovedMemberProfiles approvedProfiles, InterestService interests, PhotoDelivery photos,
                         MatchingService matching, PoruthamService porutham, TrustVerificationService trust, BillingService billing) {
        this.search = search;
        this.preferences = preferences;
        this.matchScores = matchScores;
        this.approvedProfiles = approvedProfiles;
        this.interests = interests;
        this.photos = photos;
        this.matching = matching;
        this.porutham = porutham;
        this.trust = trust;
        this.billing = billing;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProfileSearchResponse find(ProfileSearchRequest request) {
        UUID viewer = SecurityUtil.getCurrentAccountId();
        UUID viewerProfile = approvedProfiles.requireViewer(viewer);

        Cursor cursor = validate(request);

        LocalDate today = LocalDate.now(ProfileService.AGE_ZONE);
        int size = request.size() == null ? DEFAULT_SIZE : request.size();
        var savedPreferences = preferences.find(viewer).orElse(null);
        boolean plus = billing.hasPlus(viewer);
        var rows = search.findVisibleProfiles(
                        viewerProfile, trust.demoEnabled(), request.gender() == null ? null : request.gender().name(),
                        request.minAge() == null ? null : today.minusYears(request.minAge()),
                        request.maxAge() == null ? null : today.minusYears(request.maxAge() + 1L),
                        request.minHeightCm(), request.maxHeightCm(), optionalText(request.city()),
                        optionalText(request.education()), optionalText(request.maritalStatus()),
                        cursor == null ? null : cursor.createdAt(), cursor == null ? null : cursor.id(), size + 1)
                .stream()
                .map(row -> new SearchRow(summary(row, viewer, today, savedPreferences, plus),
                        NativeQueries.timestamp(row, "created_at")))
                .toList();

        String nextCursor = rows.size() > size ? encodeCursor(rows.get(size - 1)) : null;
        return new ProfileSearchResponse(rows.stream().limit(size).map(SearchRow::profile).toList(), nextCursor);
    }

    @Transactional
    public ProfileDetail detail(UUID profileId) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        UUID viewer = approvedProfiles.requireViewer(accountId);
        LocalDate today = LocalDate.now(ProfileService.AGE_ZONE);
        var savedPreferences = preferences.find(accountId).orElse(null);
        boolean plus = billing.hasPlus(accountId);
        var detail = search.findVisibleProfile(viewer, profileId, trust.demoEnabled())
                .map(row -> new DetailRow(summary(row, accountId, today, savedPreferences, plus),
                        row.get("about_me", String.class), row.get("account_id", UUID.class), candidate(row, today)))
                .orElseThrow(ApprovedMemberProfiles::unavailable);
        var viewerCandidate = search.findCandidate(viewer).map(row -> candidate(row, today)).orElseThrow();
        var compatibility = matchScores.compare(savedPreferences, detail.candidate(),
                preferences.find(detail.accountId()).orElse(null), viewerCandidate);
        var result = porutham.compare(viewerCandidate.gender(), matching.settings(viewer),
                detail.candidate().gender(), matching.settings(profileId));
        var response = new ProfileDetail(detail.profile(), detail.aboutMe(), interests.between(viewer, profileId),
                matching.isShortlisted(viewer, profileId), compatibility, result);
        matching.recordVisit(viewer, profileId);
        return response;
    }

    private ProfileSearchResponse.ProfileSummary summary(Tuple row, UUID viewer, LocalDate today, PartnerPreferencesResponse savedPreferences, boolean plus) {
        var candidate = candidate(row, today);
        UUID photoId = row.get("preview_photo_id", UUID.class);
        String previewUrl = !plus || photoId == null ? null : photos.link(viewer, photoId, PhotoVariant.BLURRED);
        return new ProfileSearchResponse.ProfileSummary(
                row.get("id", UUID.class), row.get("full_name", String.class), candidate.gender(), candidate.age(),
                candidate.maritalStatus(), candidate.heightCm(), candidate.city(), candidate.education(),
                row.get("occupation", String.class), matchScores.score(savedPreferences, candidate), previewUrl, photoId != null,
                VerificationBadge.valueOf(row.get("verification_badge", String.class)));
    }

    private static MatchScoreService.Candidate candidate(Tuple row, LocalDate today) {
        return new MatchScoreService.Candidate(
                Gender.valueOf(row.get("gender", String.class)),
                Period.between(NativeQueries.date(row, "date_of_birth"), today).getYears(),
                row.get("height_cm", Integer.class), row.get("city", String.class), row.get("education", String.class), row.get("marital_status", String.class));
    }

    private record DetailRow(ProfileSearchResponse.ProfileSummary profile, String aboutMe, UUID accountId,
                             MatchScoreService.Candidate candidate) {}


    public static Cursor validate(ProfileSearchRequest request) {
        Map<String, List<String>> errors = new LinkedHashMap<>();
        checkRange(errors, "maxAge", request.minAge(), request.maxAge());
        checkRange(errors, "maxHeightCm", request.minHeightCm(), request.maxHeightCm());
        Cursor cursor = decodeCursor(request.cursor(), errors);
        if (!errors.isEmpty()) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                    new ApiError("VALIDATION_FAILED", "Check the submitted fields.", errors));
        }

        return cursor;
    }

    private static void checkRange(Map<String, List<String>> errors, String field, Integer minimum, Integer maximum) {
        if (minimum != null && maximum != null && maximum < minimum) {
            errors.put(field, List.of("The maximum must be at least the minimum."));
        }
    }

    private static String optionalText(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String encodeCursor(SearchRow row) {
        String value = row.createdAt() + "|" + row.profile().id();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(UTF_8));
    }

    private static Cursor decodeCursor(String value, Map<String, List<String>> errors) {
        if (value == null) {
            return null;
        }
        try {
            var parts = new String(Base64.getUrlDecoder().decode(value), UTF_8).split("\\|", -1);
            if (parts.length == 2) {
                OffsetDateTime createdAt = OffsetDateTime.parse(parts[0]);
                if (createdAt.getYear() >= 1 && createdAt.getYear() <= 9999) {
                    return new Cursor(createdAt, UUID.fromString(parts[1]));
                }
            }
        } catch (IllegalArgumentException | DateTimeParseException ignored) {
            // Invalid encodings, dates, and IDs use the same field error.
        }
        errors.put("cursor", List.of("Use the cursor returned by the previous search page."));
        return null;
    }

    private record SearchRow(ProfileSearchResponse.ProfileSummary profile, OffsetDateTime createdAt) {
    }

    record Cursor(OffsetDateTime createdAt, UUID id) {
    }
}
