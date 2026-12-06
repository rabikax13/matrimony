package com.rabi.matrimony.repository;

import com.rabi.matrimony.dto.request.ProfileRequest;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.rabi.matrimony.repository.NativeQueries.nullable;
import static com.rabi.matrimony.repository.NativeQueries.params;

@Repository
public class ProfileWrites {

    private final NativeQueries queries;

    ProfileWrites(NativeQueries queries) {
        this.queries = queries;
    }

    public boolean insert(UUID accountId, ProfileRequest request) {
        var parameters = fields(accountId, request);
        parameters.put("id", UUID.randomUUID());
        return queries.update("""
                INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status, height_cm,
                                      city, education, occupation, annual_income, about_me)
                VALUES (:id, :accountId, :fullName, :gender, :dateOfBirth, :maritalStatus, :heightCm,
                        :city, :education, :occupation, :annualIncome, :aboutMe)
                ON CONFLICT (account_id) DO NOTHING
                """, parameters) == 1;
    }

    public boolean update(UUID accountId, ProfileRequest request) {
        return queries.update("""
                UPDATE profiles
                SET full_name = :fullName, gender = :gender, date_of_birth = :dateOfBirth,
                    marital_status = :maritalStatus, height_cm = :heightCm, city = :city,
                    education = :education, occupation = :occupation, annual_income = :annualIncome,
                    about_me = :aboutMe, approval_status = 'DRAFT', review_confirmed = false,
                    automatically_approved = false, moderation_reason = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE account_id = :accountId
                """, fields(accountId, request)) == 1;
    }

    public Optional<UUID> confirmReview(UUID accountId) {
        return queries.one(UUID.class, """
                UPDATE profiles p SET review_confirmed = true
                WHERE p.account_id = :accountId AND p.approval_status IN ('PENDING', 'APPROVED')
                  AND EXISTS (SELECT 1 FROM photos ph WHERE ph.profile_id = p.id
                              AND ph.approval_status IN ('PENDING', 'APPROVED'))
                RETURNING p.id
                """, params("accountId", accountId));
    }

    private static Map<String, Object> fields(UUID accountId, ProfileRequest request) {
        return params("accountId", accountId, "fullName", request.fullName().strip(), "gender", request.gender().name(),
                "dateOfBirth", request.dateOfBirth(), "maritalStatus", request.maritalStatus().strip(),
                "heightCm", request.heightCm(), "city", request.city().strip(), "education", request.education().strip(),
                "occupation", request.occupation().strip(), "annualIncome", nullable(request.annualIncome(), BigDecimal.class),
                "aboutMe", nullable(request.aboutMe(), String.class));
    }
}
