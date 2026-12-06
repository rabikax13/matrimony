package com.rabi.matrimony.entity;

import com.rabi.matrimony.constants.OrderStatus;
import com.rabi.matrimony.constants.PaymentMode;
import com.rabi.matrimony.constants.PlaceOfSupply;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "billing_orders")
public class BillingOrderEntity {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id")
    private AccountEntity account;
    @Enumerated(EnumType.STRING) private PaymentMode provider;
    @Enumerated(EnumType.STRING) private OrderStatus state;
    @Enumerated(EnumType.STRING) private PlaceOfSupply placeOfSupply;
    private int subtotalPaise;
    private int cgstPaise;
    private int sgstPaise;
    private int igstPaise;
    @Generated(event = EventType.INSERT)
    @Column(insertable = false, updatable = false)
    private int totalPaise;
    @Generated(event = EventType.INSERT)
    @Column(insertable = false, updatable = false)
    private OffsetDateTime createdAt;
    private OffsetDateTime checkoutExpiresAt;
    private OffsetDateTime paidAt;
    private OffsetDateTime accessUntil;
    private OffsetDateTime refundedAt;
    private String gatewayLinkId;
    private String gatewayCheckoutUrl;
    private String gatewayPaymentId;
    private String gatewayRefundId;
    private int refundAttempt;

    protected BillingOrderEntity() {}

    public BillingOrderEntity(AccountEntity account, PaymentMode provider, PlaceOfSupply placeOfSupply, int subtotalPaise,
                              int localTax, int interstateTax, OffsetDateTime checkoutExpiresAt) {
        this.id = UUID.randomUUID();
        this.account = account;
        this.provider = provider;
        this.state = OrderStatus.PENDING;
        this.placeOfSupply = placeOfSupply;
        this.subtotalPaise = subtotalPaise;
        this.cgstPaise = localTax;
        this.sgstPaise = localTax;
        this.igstPaise = interstateTax;
        this.checkoutExpiresAt = checkoutExpiresAt;
    }

    public UUID id() { return id; }
    public PaymentMode provider() { return provider; }
    public OrderStatus state() { return state; }
    public PlaceOfSupply placeOfSupply() { return placeOfSupply; }
    public int subtotalPaise() { return subtotalPaise; }
    public int cgstPaise() { return cgstPaise; }
    public int sgstPaise() { return sgstPaise; }
    public int igstPaise() { return igstPaise; }
    public int totalPaise() { return totalPaise; }
    public OffsetDateTime createdAt() { return createdAt; }
    public OffsetDateTime checkoutExpiresAt() { return checkoutExpiresAt; }
    public OffsetDateTime paidAt() { return paidAt; }
    public OffsetDateTime accessUntil() { return accessUntil; }
    public OffsetDateTime refundedAt() { return refundedAt; }
    public String gatewayLinkId() { return gatewayLinkId; }
    public String gatewayCheckoutUrl() { return gatewayCheckoutUrl; }
    public String gatewayPaymentId() { return gatewayPaymentId; }
    public String gatewayRefundId() { return gatewayRefundId; }
    public int refundAttempt() { return refundAttempt; }

    public void link(String id, String url) {
        gatewayLinkId = id;
        gatewayCheckoutUrl = url;
    }

    public void pay(OffsetDateTime timestamp, OffsetDateTime until, String paymentId) {
        state = OrderStatus.PAID;
        paidAt = timestamp;
        accessUntil = until;
        gatewayPaymentId = paymentId;
    }

    public void refund(OffsetDateTime timestamp, String refundId) {
        state = OrderStatus.REFUNDED;
        refundedAt = timestamp;
        gatewayRefundId = refundId;
    }

    public void fail() { state = OrderStatus.FAILED; }
    public void expire() { state = OrderStatus.EXPIRED; }

    public void markRefundPending(String refundId) {
        state = OrderStatus.REFUND_PENDING;
        gatewayRefundId = refundId;
    }

    public void markRefundFailed(String refundId) {
        state = OrderStatus.REFUND_FAILED;
        gatewayRefundId = refundId;
        refundAttempt++;
    }
}
