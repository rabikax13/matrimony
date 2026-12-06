package com.rabi.matrimony.repository;

import com.rabi.matrimony.dto.response.ProfileResponse;
import com.rabi.matrimony.entity.ProfileEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface ProfileRepository extends JpaRepository<ProfileEntity, UUID> {

    String APPROVED_ACTIVE_MEMBER = "p.approval_status = 'APPROVED' AND a.status = 'ACTIVE' AND a.role = 'MEMBER'";

    @Query("""
            SELECT new com.rabi.matrimony.dto.response.ProfileResponse(
                p.id, p.fullName, p.gender, p.dateOfBirth, p.maritalStatus, p.heightCm,
                p.city, p.education, p.occupation, p.annualIncome, p.aboutMe, p.approvalStatus,
                p.reviewConfirmed, p.moderationReason, p.createdAt, p.updatedAt)
            FROM ProfileEntity p WHERE p.accountId = :accountId
            """)
    Optional<ProfileResponse> findByAccountId(UUID accountId);

    @Query(value = """
            SELECT p.id FROM profiles p JOIN accounts a ON a.id = p.account_id
            WHERE p.account_id = :accountId AND
            """ + APPROVED_ACTIVE_MEMBER, nativeQuery = true)
    Optional<UUID> findApprovedIdByAccount(UUID accountId);

    boolean existsByAccountIdAndApprovalStatusIn(UUID accountId, Collection<String> approvalStatuses);
}
