package com.rabi.matrimony.repository;

import com.rabi.matrimony.constants.OrderStatus;
import com.rabi.matrimony.constants.PaymentMode;
import com.rabi.matrimony.entity.BillingOrderEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BillingOrderRepository extends JpaRepository<BillingOrderEntity, UUID> {
    List<BillingOrderEntity> findTop50ByAccountIdOrderByCreatedAtDesc(UUID accountId);

    Optional<BillingOrderEntity> findByAccountIdAndProviderAndState(UUID accountId, PaymentMode provider, OrderStatus state);

    Optional<BillingOrderEntity> findByAccountIdAndId(UUID accountId, UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from BillingOrderEntity o where o.account.id = :accountId and o.id = :id")
    Optional<BillingOrderEntity> lockOwned(UUID accountId, UUID id);

    @Query(value = """
            SELECT max(access_until) FROM billing_orders
            WHERE account_id = :accountId AND provider = :provider
              AND state IN ('PAID','REFUND_PENDING','REFUND_FAILED') AND access_until > now()
            """, nativeQuery = true)
    Optional<Instant> findPlusUntil(UUID accountId, String provider);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE billing_orders SET state = 'EXPIRED'
            WHERE account_id = :accountId AND provider = 'DEMO' AND state = 'PENDING' AND checkout_expires_at <= now()
            """, nativeQuery = true)
    void expireDemoOrders(UUID accountId);
}
