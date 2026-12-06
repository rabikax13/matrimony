package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.AccountPrivateEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface AccountPrivateRepository extends JpaRepository<AccountPrivateEntity, UUID> {

    @Modifying
    @Query(value = """
            INSERT INTO account_private (account_id, email_encrypted, email_hash)
            VALUES (:id, :encrypted, :hash) ON CONFLICT (email_hash) DO NOTHING
            """, nativeQuery = true)
    int insertEmailCredential(UUID id, String encrypted, String hash);

    @Modifying
    @Query(value = """
            INSERT INTO account_private (account_id, login_mobile_encrypted, login_mobile_hash, login_mobile_method)
            VALUES (:id, :encrypted, :hash, :method) ON CONFLICT (login_mobile_hash, login_mobile_method) DO NOTHING
            """, nativeQuery = true)
    int insertMobileCredential(UUID id, String encrypted, String hash, String method);
    @Query("select (p.contactNumberEncrypted is not null) from AccountPrivateEntity p where p.accountId = :id")
    Optional<Boolean> hasContactNumber(UUID id);

    @Modifying
    @Query("update AccountPrivateEntity p set p.contactNumberEncrypted = :encrypted where p.accountId = :id")
    int updateContactNumber(UUID id, String encrypted);
}
