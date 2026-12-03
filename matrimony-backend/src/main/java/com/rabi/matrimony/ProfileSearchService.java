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
            p.height_cm, p.city, p.education, p.occupation
            """;

    private final JdbcClient jdbc;
    private final PreferencesService preferences;
    private final MatchScoreService matchScores;
    private final ApprovedMemberProfiles approvedProfiles;
    private final InterestService interests;

    ProfileSearchService(JdbcClient jdbc, PreferencesService preferences, MatchScoreService matchScores,
                         ApprovedMemberProfiles approvedProfiles, InterestService interests) {
        this.jdbc = jdbc;
        this.preferences = preferences;
        this.matchScores = matchScores;
        this.approvedProfiles = approvedProfiles;
        this.interests = interests;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProfileSearchResponse find(UUID viewer, ProfileSearchRequest request) {
        UUID viewerProfile = approvedProfiles.requireViewer(viewer);

        Map<String, List<String>> errors = new LinkedHashMap<>();
        checkRange(errors, "maxAge", request.minAge(), request.maxAge());
        checkRange(errors, "maxHeightCm", request.minHeightCm(), request.maxHeightCm());
        Cursor cursor = decodeCursor(request.cursor(), errors);
        if (!errors.isEmpty()) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                    new ApiError("VALIDATION_FAILED", "Check the submitted fields.", errors));
        }

        LocalDate today = LocalDate.now(ProfileService.AGE_ZONE);
        int size = request.size() == null ? DEFAULT_SIZE : request.size();
        var sql = new StringBuilder("SELECT ").append(PROFILE_FIELDS).append("""
                , p.created_at
                FROM profiles p JOIN accounts a ON a.id = p.account_id
                WHERE p.approval_status = 'APPROVED' AND a.status = 'ACTIVE' AND a.role = 'MEMBER'
                  AND p.id <> :viewerProfile
                """).append(" AND ").append(MemberSafetyService.visiblePair(":viewerProfile", "p.id"));
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("viewerProfile", viewerProfile);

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
        var rows = jdbc.sql(sql.toString()).params(parameters).query((rs, rowNum) ->
                new SearchRow(summary(rs, today, savedPreferences), rs.getObject("created_at", OffsetDateTime.class))).list();

        String nextCursor = rows.size() > size ? encodeCursor(rows.get(size - 1)) : null;
        return new ProfileSearchResponse(rows.stream().limit(size).map(SearchRow::profile).toList(), nextCursor);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProfileDetail detail(UUID accountId, UUID profileId) {
        UUID viewer = approvedProfiles.requireViewer(accountId);
        LocalDate today = LocalDate.now(ProfileService.AGE_ZONE);
        var savedPreferences = preferences.find(accountId).orElse(null);
        var detail = jdbc.sql("SELECT " + PROFILE_FIELDS + """
                , p.about_me
                FROM profiles p JOIN accounts a ON a.id = p.account_id
                WHERE p.id = :id AND p.id <> :viewer AND
                """ + ApprovedMemberProfiles.APPROVED_ACTIVE_MEMBER + " AND " + MemberSafetyService.visiblePair(":viewer", "p.id"))
                .param("id", profileId).param("viewer", viewer)
                .query((rs, rowNum) -> new ProfileDetail(summary(rs, today, savedPreferences), rs.getString("about_me"), null))
                .optional().orElseThrow(ApprovedMemberProfiles::unavailable);
        return new ProfileDetail(detail.profile(), detail.aboutMe(), interests.between(viewer, profileId));
    }

    private ProfileSearchResponse.ProfileSummary summary(ResultSet rs, LocalDate today, PartnerPreferences savedPreferences)
            throws SQLException {
        var candidate = new MatchScoreService.Candidate(
                ProfileRequest.Gender.valueOf(rs.getString("gender")),
                Period.between(rs.getObject("date_of_birth", LocalDate.class), today).getYears(),
                rs.getInt("height_cm"), rs.getString("city"), rs.getString("education"), rs.getString("marital_status"));
        return new ProfileSearchResponse.ProfileSummary(
                rs.getObject("id", UUID.class), rs.getString("full_name"), candidate.gender(), candidate.age(),
                candidate.maritalStatus(), candidate.heightCm(), candidate.city(), candidate.education(),
                rs.getString("occupation"), matchScores.score(savedPreferences, candidate));
    }

    record ProfileDetail(ProfileSearchResponse.ProfileSummary profile, String aboutMe, InterestService.InterestLink interest) {}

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

    private record Cursor(OffsetDateTime createdAt, UUID id) {
    }
}
