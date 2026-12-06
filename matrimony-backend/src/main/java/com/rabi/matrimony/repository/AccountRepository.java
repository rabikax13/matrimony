package com.rabi.matrimony.repository;

import com.rabi.matrimony.constants.AccountRole;
import com.rabi.matrimony.entity.AccountEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<AccountEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AccountEntity a where a.id = :id")
    Optional<AccountEntity> lockById(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select a from AccountEntity a where a.status = :status and a.id in
              (select p.accountId from AccountPrivateEntity p where p.emailHash = :hash)
            """)
    Optional<AccountEntity> lockByEmailHash(String hash, String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select a from AccountEntity a where a.status = :status and a.id in
              (select p.accountId from AccountPrivateEntity p where p.loginMobileHash = :hash
                  and p.loginMobileMethod = :method)
            """)
    Optional<AccountEntity> lockByMobileHash(String hash, String method, String status);
    @Query("""
            select a.phoneVerificationRequired as phoneVerificationRequired,
                   a.phoneVerifiedAt as phoneVerifiedAt, a.phoneVerificationMethod as phoneVerificationMethod
            from AccountEntity a
            where a.id = :accountId and a.status = 'ACTIVE' and a.role = :role
              and not exists (select r.tokenId from AuthTokenRevocationEntity r where r.tokenId = :tokenId)
            """)
    Optional<AccessState> activeAccess(UUID accountId, AccountRole role, UUID tokenId);

    interface AccessState {
        boolean getPhoneVerificationRequired();
        OffsetDateTime getPhoneVerifiedAt();
        String getPhoneVerificationMethod();
    }
}
