package com.rabi.matrimony;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
class ProfileService {

    static final ZoneId AGE_ZONE = ZoneId.of("Asia/Kolkata");

    private static final String PROFILE_FIELDS = """
            id, full_name, gender, date_of_birth, marital_status, height_cm, city, education,
            occupation, annual_income, about_me, approval_status, review_confirmed, moderation_reason, created_at, updated_at
            """;

    private final JdbcClient jdbc;

    private final ContactNumberFilter contactFilter;
    private final AutomaticProfileModeration automaticModeration;

    ProfileService(JdbcClient jdbc, ContactNumberFilter contactFilter, AutomaticProfileModeration automaticModeration) {
        this.jdbc = jdbc;
        this.contactFilter = contactFilter;
        this.automaticModeration = automaticModeration;
    }

    ProfileResponse get(UUID accountId) {
        return jdbc.sql("SELECT " + PROFILE_FIELDS + " FROM profiles WHERE account_id = :accountId")
                .param("accountId", accountId)
                .query(ProfileResponse.class)
                .optional()
                .orElseThrow(this::profileNotFound);
    }

    ProfileResponse create(UUID accountId, ProfileRequest request) {
        var insert = jdbc.sql("""
                INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status, height_cm,
                                      city, education, occupation, annual_income, about_me)
                VALUES (:id, :accountId, :fullName, :gender, :dateOfBirth, :maritalStatus, :heightCm,
                        :city, :education, :occupation, :annualIncome, :aboutMe)
                ON CONFLICT (account_id) DO NOTHING
                RETURNING
                """ + PROFILE_FIELDS).param("id", UUID.randomUUID());
        return save(insert, accountId, request).optional()
                .orElseThrow(() -> new ProfileFailure(HttpStatus.CONFLICT,
                        new ApiError("PROFILE_ALREADY_EXISTS", "You already have a profile.", Map.of())));
    }

    ProfileResponse update(UUID accountId, ProfileRequest request) {
        var update = jdbc.sql("""
                UPDATE profiles
                SET full_name = :fullName, gender = :gender, date_of_birth = :dateOfBirth,
                    marital_status = :maritalStatus, height_cm = :heightCm, city = :city,
                    education = :education, occupation = :occupation, annual_income = :annualIncome,
                    about_me = :aboutMe, approval_status = 'DRAFT', review_confirmed = false,
                    automatically_approved = false, moderation_reason = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE account_id = :accountId
                RETURNING
                """ + PROFILE_FIELDS);
        return save(update, accountId, request).optional().orElseThrow(this::profileNotFound);
    }

    @Transactional
    public void confirmReview(UUID accountId) {
        var confirmed = jdbc.sql("""
                UPDATE profiles p SET review_confirmed = true
                WHERE p.account_id = :accountId AND p.approval_status IN ('PENDING', 'APPROVED')
                  AND EXISTS (SELECT 1 FROM photos ph WHERE ph.profile_id = p.id
                              AND ph.approval_status IN ('PENDING', 'APPROVED'))
                RETURNING p.id
                """).param("accountId", accountId).query(UUID.class).optional();
        if (confirmed.isEmpty()) {
            boolean submitted = jdbc.sql("""
                    SELECT EXISTS (SELECT 1 FROM profiles
                    WHERE account_id = :accountId AND approval_status IN ('PENDING', 'APPROVED'))
                    """).param("accountId", accountId).query(Boolean.class).single();
            if (submitted) {
                throw new ProfileFailure(HttpStatus.CONFLICT, new ApiError("PROFILE_PHOTO_REQUIRED",
                        "Upload a profile photo before saving.", Map.of()));
            }
            throw new ProfileFailure(HttpStatus.CONFLICT, new ApiError("PROFILE_REVIEW_REQUIRED",
                    "Submit your profile for review before saving it.", Map.of()));
        }
        automaticModeration.evaluate(confirmed.orElseThrow());
    }

    private JdbcClient.MappedQuerySpec<ProfileResponse> save(
            JdbcClient.StatementSpec statement, UUID accountId, ProfileRequest request) {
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

        return statement.param("accountId", accountId)
                .param("fullName", request.fullName().strip())
                .param("gender", request.gender().name())
                .param("dateOfBirth", request.dateOfBirth())
                .param("maritalStatus", request.maritalStatus().strip())
                .param("heightCm", request.heightCm())
                .param("city", request.city().strip())
                .param("education", request.education().strip())
                .param("occupation", request.occupation().strip())
                .param("annualIncome", request.annualIncome())
                .param("aboutMe", request.aboutMe())
                .query(ProfileResponse.class);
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

    static final class ProfileFailure extends RuntimeException {

        final HttpStatus status;
        final ApiError error;

        ProfileFailure(HttpStatus status, ApiError error) {
            super(error.message());
            this.status = status;
            this.error = error;
        }
    }
}
