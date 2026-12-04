package com.rabi.matrimony;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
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
class ProfileSearchService {

    private static final int DEFAULT_SIZE = 20;
    private static final String PROFILE_FIELDS = """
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

    private static final String PROFILE_FROM = """
            FROM profiles p JOIN accounts a ON a.id = p.account_id
            LEFT JOIN account_private verified_phone ON verified_phone.account_id = a.id
                AND verified_phone.verified_phone_encrypted IS NOT NULL
            LEFT JOIN LATERAL (
                SELECT status FROM identity_verifications
                WHERE account_id = a.id ORDER BY consented_at DESC, id DESC LIMIT 1
            ) identity_check ON true
            """;

    private final JdbcClient jdbc;
    private final PreferencesService preferences;
    private final MatchScoreService matchScores;
    private final ApprovedMemberProfiles approvedProfiles;
    private final InterestService interests;
    private final PhotoDelivery photos;
    private final MatchingService matching;
    private final PoruthamService porutham;
    private final TrustVerificationService trust;
    private final BillingService billing;

    ProfileSearchService(JdbcClient jdbc, PreferencesService preferences, MatchScoreService matchScores,
                         ApprovedMemberProfiles approvedProfiles, InterestService interests, PhotoDelivery photos,
                         MatchingService matching, PoruthamService porutham, TrustVerificationService trust, BillingService billing) {
        this.jdbc = jdbc;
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
    public ProfileSearchResponse find(UUID viewer, ProfileSearchRequest request) {
        UUID viewerProfile = approvedProfiles.requireViewer(viewer);

        Cursor cursor = validate(request);

        LocalDate today = LocalDate.now(ProfileService.AGE_ZONE);
        int size = request.size() == null ? DEFAULT_SIZE : request.size();
        var sql = new StringBuilder("SELECT ").append(PROFILE_FIELDS).append(", p.created_at ").append(PROFILE_FROM).append("""
                WHERE p.approval_status = 'APPROVED' AND a.status = 'ACTIVE' AND a.role = 'MEMBER'
                  AND p.id <> :viewerProfile
                """).append(" AND ").append(MemberSafetyService.visiblePair(":viewerProfile", "p.id"));
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("viewerProfile", viewerProfile);
        parameters.put("demo", trust.demoEnabled());

        addFilter(sql, parameters, "p.gender = :gender", "gender",
                request.gender() == null ? null : request.gender().name());
        addFilter(sql, parameters, "p.date_of_birth <= :oldEnough", "oldEnough",
                request.minAge() == null ? null : today.minusYears(request.minAge()));
        addFilter(sql, parameters, "p.date_of_birth > :tooOld", "tooOld",
                request.maxAge() == null ? null : today.minusYears(request.maxAge() + 1L));
        addFilter(sql, parameters, "p.height_cm >= :minHeight", "minHeight", request.minHeightCm());
        addFilter(sql, parameters, "p.height_cm <= :maxHeight", "maxHeight", request.maxHeightCm());
        addFilter(sql, parameters, "lower(p.city) = lower(:city)", "city", optionalText(request.city()));
        addFilter(sql, parameters, "lower(p.education) = lower(:education)", "education", optionalText(request.education()));
        addFilter(sql, parameters, "lower(p.marital_status) = lower(:maritalStatus)", "maritalStatus",
                optionalText(request.maritalStatus()));
        if (cursor != null) {
            sql.append(" AND (p.created_at, p.id) < (:beforeCreatedAt, :beforeId)");
            parameters.put("beforeCreatedAt", cursor.createdAt());
            parameters.put("beforeId", cursor.id());
        }
        sql.append(" ORDER BY p.created_at DESC, p.id DESC LIMIT :limit");
        parameters.put("limit", size + 1);

        var savedPreferences = preferences.find(viewer).orElse(null);
        boolean plus = billing.hasPlus(viewer);
        var rows = jdbc.sql(sql.toString()).params(parameters).query((rs, rowNum) ->
                new SearchRow(summary(rs, viewer, today, savedPreferences, plus), rs.getObject("created_at", OffsetDateTime.class))).list();

        String nextCursor = rows.size() > size ? encodeCursor(rows.get(size - 1)) : null;
        return new ProfileSearchResponse(rows.stream().limit(size).map(SearchRow::profile).toList(), nextCursor);
    }

    @Transactional
    public ProfileDetail detail(UUID accountId, UUID profileId) {
        UUID viewer = approvedProfiles.requireViewer(accountId);
        LocalDate today = LocalDate.now(ProfileService.AGE_ZONE);
        var savedPreferences = preferences.find(accountId).orElse(null);
        boolean plus = billing.hasPlus(accountId);
        var detail = jdbc.sql("SELECT " + PROFILE_FIELDS + ", p.about_me, p.account_id " + PROFILE_FROM + """
                WHERE p.id = :id AND p.id <> :viewer AND
                """ + ApprovedMemberProfiles.APPROVED_ACTIVE_MEMBER + " AND " + MemberSafetyService.visiblePair(":viewer", "p.id"))
                .param("id", profileId).param("viewer", viewer).param("demo", trust.demoEnabled())
                .query((rs, rowNum) -> new DetailRow(summary(rs, accountId, today, savedPreferences, plus), rs.getString("about_me"),
                        rs.getObject("account_id", UUID.class), candidate(rs, today)))
                .optional().orElseThrow(ApprovedMemberProfiles::unavailable);
        var viewerCandidate = jdbc.sql("""
                SELECT gender, date_of_birth, height_cm, city, education, marital_status
                FROM profiles WHERE id = :id
                """).param("id", viewer).query((rs, row) -> candidate(rs, today)).single();
        var compatibility = matchScores.compare(savedPreferences, detail.candidate(),
                preferences.find(detail.accountId()).orElse(null), viewerCandidate);
        var result = porutham.compare(viewerCandidate.gender(), matching.settings(viewer),
                detail.candidate().gender(), matching.settings(profileId));
        var response = new ProfileDetail(detail.profile(), detail.aboutMe(), interests.between(viewer, profileId),
                matching.isShortlisted(viewer, profileId), compatibility, result);
        matching.recordVisit(viewer, profileId);
        return response;
    }

    private ProfileSearchResponse.ProfileSummary summary(ResultSet rs, UUID viewer, LocalDate today, PartnerPreferences savedPreferences, boolean plus)
            throws SQLException {
        var candidate = candidate(rs, today);
        UUID photoId = rs.getObject("preview_photo_id", UUID.class);
        String previewUrl = !plus || photoId == null ? null : photos.link(viewer, photoId, PhotoVariants.Variant.BLURRED);
        return new ProfileSearchResponse.ProfileSummary(
                rs.getObject("id", UUID.class), rs.getString("full_name"), candidate.gender(), candidate.age(),
                candidate.maritalStatus(), candidate.heightCm(), candidate.city(), candidate.education(),
                rs.getString("occupation"), matchScores.score(savedPreferences, candidate), previewUrl, photoId != null,
                ProfileSearchResponse.VerificationBadge.valueOf(rs.getString("verification_badge")));
    }

    private static MatchScoreService.Candidate candidate(ResultSet rs, LocalDate today) throws SQLException {
        return new MatchScoreService.Candidate(
                ProfileRequest.Gender.valueOf(rs.getString("gender")),
                Period.between(rs.getObject("date_of_birth", LocalDate.class), today).getYears(),
                rs.getInt("height_cm"), rs.getString("city"), rs.getString("education"), rs.getString("marital_status"));
    }

    private record DetailRow(ProfileSearchResponse.ProfileSummary profile, String aboutMe, UUID accountId,
                             MatchScoreService.Candidate candidate) {}

    record ProfileDetail(ProfileSearchResponse.ProfileSummary profile, String aboutMe, InterestService.InterestLink interest,
                         boolean shortlisted, MatchScoreService.Comparison compatibility, PoruthamService.Result porutham) {}

    static Cursor validate(ProfileSearchRequest request) {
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

    private static void addFilter(StringBuilder sql, Map<String, Object> parameters,
                                  String condition, String parameter, Object value) {
        if (value != null) {
            sql.append(" AND ").append(condition);
            parameters.put(parameter, value);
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
