package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.dto.response.BillingResponse;

import com.rabi.matrimony.dto.response.OrderResponse;

import com.rabi.matrimony.constants.OrderStatus;
import com.rabi.matrimony.constants.PaymentMode;
import com.rabi.matrimony.constants.PlaceOfSupply;
import com.rabi.matrimony.entity.BillingOrderEntity;
import com.rabi.matrimony.exception.Conflict;
import com.rabi.matrimony.exception.NotFound;
import com.rabi.matrimony.exception.TrustFailure;
import com.rabi.matrimony.repository.AccountRepository;
import com.rabi.matrimony.repository.BillingOrderRepository;
import com.rabi.matrimony.integration.RazorpayTestGateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import com.rabi.matrimony.repository.NativeQueries;

import static com.rabi.matrimony.repository.NativeQueries.params;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class BillingService {

    static final int SUBTOTAL = 29_900;
    static final int TAX_BASIS_POINTS = 1_800;
    static final int TAX = SUBTOTAL * TAX_BASIS_POINTS / 10_000;
    static final int DAYS = 30;
    private static final String ACTIVE = "state IN ('PAID','REFUND_PENDING','REFUND_FAILED') AND access_until > now()";
    private final NativeQueries queries;
    private final AccountRepository accounts;
    private final BillingOrderRepository orders;
    private final ApprovedMemberProfiles profiles;
    private final RazorpayTestGateway gateway;
    private final PaymentMode mode;
    private final ApplicationEventPublisher events;

    BillingService(NativeQueries queries, AccountRepository accounts, BillingOrderRepository orders,
                   ApprovedMemberProfiles profiles, RazorpayTestGateway gateway,
                   TrustVerificationService trust, ApplicationEventPublisher events, @Value("${app.payments.mode:}") String configuredMode) {
        this.queries = queries;
        this.accounts = accounts;
        this.orders = orders;
        this.profiles = profiles;
        this.gateway = gateway;
        this.events = events;
        this.mode = configuredMode.isBlank() ? (trust.demoEnabled() ? PaymentMode.DEMO : PaymentMode.DISABLED)
                : PaymentMode.valueOf(configuredMode.strip().toUpperCase(Locale.ROOT).replace('-', '_'));
    }

    @Transactional(readOnly = true)
    public BillingResponse dashboard() {
        UUID account = SecurityUtil.getCurrentAccountId();
        var history = orders.findTop50ByAccountIdOrderByCreatedAtDesc(account).stream()
                .map(BillingService::view).toList();
        var plusUntil = plusUntil(account);
        return new BillingResponse(mode, mode != PaymentMode.DISABLED && (mode != PaymentMode.RAZORPAY_TEST || gateway.available()),
                plusUntil != null, plusUntil, SUBTOTAL, TAX, DAYS, history);
    }

    public boolean hasPlus(UUID account) {
        return plusUntil(account) != null;
    }

    public String provider() {
        return mode.name();
    }

    public static String activePlus(String accountExpression) {
        return "EXISTS (SELECT 1 FROM billing_orders WHERE account_id = " + accountExpression
                + " AND provider = :plusProvider AND " + ACTIVE + ")";
    }

    public static TrustFailure plusRequired(String message) {
        return new TrustFailure(HttpStatus.FORBIDDEN, "PLUS_REQUIRED", message);
    }

    private OffsetDateTime plusUntil(UUID account) {
        if (mode == PaymentMode.DISABLED) return null;
        return orders.findPlusUntil(account, mode.name()).map(until -> until.atOffset(ZoneOffset.UTC)).orElse(null);
    }

    @Transactional
    public OrderResponse create(PlaceOfSupply place) {
        UUID account = SecurityUtil.getCurrentAccountId();
        requireCheckout();
        profiles.requireViewer(account);
        lockAccount(account);
        if (hasPlus(account)) throw conflict("Plus is already active.");
        cleanupDemoOrders(account);
        var existing = orders.findByAccountIdAndProviderAndState(account, mode, OrderStatus.PENDING);
        if (existing.isPresent()) return view(existing.orElseThrow());

        boolean localTax = place == PlaceOfSupply.TAMIL_NADU;
        var order = new BillingOrderEntity(accounts.getReferenceById(account), mode, place, SUBTOTAL,
                localTax ? TAX / 2 : 0, localTax ? 0 : TAX, now().plusDays(1));
        return view(orders.saveAndFlush(order));
    }

    @Transactional
    public OrderResponse checkout(UUID id) {
        UUID account = SecurityUtil.getCurrentAccountId();
        var order = owned(account, id, true);
        if (order.state() != OrderStatus.PENDING) return view(order);
        requireMode(order.provider());
        if (order.provider() == PaymentMode.DEMO || order.gatewayLinkId() != null) return view(order);
        // Allow a recovered link to be checked even after its original checkout window.
        var link = gateway.checkout(id, order.totalPaise(), order.checkoutExpiresAt());
        if (link == null) {
            close(order);
            return view(owned(account, id, false));
        }
        order.link(link.id(), link.url());
        return view(owned(account, id, false));
    }

    @Transactional
    public OrderResponse demoPayment(UUID id, boolean success) {
        UUID account = SecurityUtil.getCurrentAccountId();
        var order = owned(account, id, true);
        if (order.provider() != PaymentMode.DEMO) throw conflict("This order uses hosted checkout.");
        requireMode(PaymentMode.DEMO);
        if (order.state() != OrderStatus.PENDING) return view(order);
        if (!now().isBefore(order.checkoutExpiresAt())) {
            close(order);
        } else if (!success) {
            order.fail();
        } else {
            paid(order, null);
        }
        return view(owned(account, id, false));
    }

    @Transactional
    public OrderResponse refresh(UUID id) {
        UUID account = SecurityUtil.getCurrentAccountId();
        var order = owned(account, id, true);
        if (order.provider() == PaymentMode.DEMO) {
            cleanupDemoOrders(account);
            return view(owned(account, id, false));
        }
        if (order.state() == OrderStatus.REFUNDED || order.state() == OrderStatus.EXPIRED) return view(order);
        requireMode(PaymentMode.RAZORPAY_TEST);
        if (order.state() == OrderStatus.PENDING && order.gatewayLinkId() != null) {
            var result = gateway.checkOrder(order.gatewayLinkId(), id, order.totalPaise());
            if (result.expired()) close(order);
            if (result.paymentId() != null) {
                paid(order, result.paymentId());
                order = owned(account, id, false);
            }
        }
        if (order.gatewayPaymentId() != null) checkRefund(account, order);
        return view(owned(account, id, false));
    }

    @Transactional
    public OrderResponse refund(UUID id) {
        UUID account = SecurityUtil.getCurrentAccountId();
        var order = owned(account, id, true);
        if (order.state() == OrderStatus.REFUNDED || order.state() == OrderStatus.REFUND_PENDING) return view(order);
        if (order.state() != OrderStatus.PAID && order.state() != OrderStatus.REFUND_FAILED) {
            throw conflict("A captured payment is required for a refund.");
        }
        requireMode(order.provider());
        if (order.provider() == PaymentMode.DEMO) {
            refunded(account, order, null);
        } else {
            var existing = gateway.findProcessedRefund(order.gatewayPaymentId(), order.totalPaise());
            if (existing != null) refunded(account, order, existing.id());
            else {
                String key = id + "-" + order.refundAttempt();
                applyRefund(account, order, gateway.requestRefund(order.gatewayPaymentId(), order.totalPaise(), key));
            }
        }
        return view(owned(account, id, false));
    }

    public Order invoice(UUID id, boolean credit) {
        UUID account = SecurityUtil.getCurrentAccountId();
        var order = owned(account, id, false);
        if (order.paidAt() == null || credit && order.refundedAt() == null) throw missing();
        return invoiceOrder(order);
    }

    private void checkRefund(UUID account, BillingOrderEntity order) {
        var result = order.state() == OrderStatus.REFUND_PENDING
                ? gateway.checkRefund(order.gatewayRefundId(), order.gatewayPaymentId(), order.totalPaise())
                : gateway.findProcessedRefund(order.gatewayPaymentId(), order.totalPaise());
        if (result != null) applyRefund(account, order, result);
    }

    private void applyRefund(UUID account, BillingOrderEntity order, RazorpayTestGateway.Refund refund) {
        switch (refund.status()) {
            case "processed" -> refunded(account, order, refund.id());
            case "pending" -> order.markRefundPending(refund.id());
            case "failed" -> order.markRefundFailed(refund.id());
            default -> throw new IllegalStateException("Unknown refund state");
        }
    }

    private void paid(BillingOrderEntity order, String paymentId) {
        var timestamp = now();
        order.pay(timestamp, timestamp.plusDays(DAYS), paymentId);
    }

    private void refunded(UUID account, BillingOrderEntity order, String refundId) {
        order.refund(now(), refundId);
        orders.flush();
        if (!hasPlus(account)) events.publishEvent(new PlusRevoked(account));
    }

    private void close(BillingOrderEntity order) {
        order.expire();
    }

    private void cleanupDemoOrders(UUID account) {
        orders.expireDemoOrders(account);
    }

    private void lockAccount(UUID account) {
        queries.one(UUID.class, "SELECT id FROM accounts WHERE id = :id FOR UPDATE",
                params("id", account)).orElseThrow(BillingService::missing);
    }

    private BillingOrderEntity owned(UUID account, UUID id, boolean lock) {
        if (lock) {
            lockAccount(account);
            return orders.lockOwned(account, id).orElseThrow(BillingService::missing);
        }
        return orders.findByAccountIdAndId(account, id).orElseThrow(BillingService::missing);
    }

    private static OrderResponse view(BillingOrderEntity order) {
        return new OrderResponse(order.id(), order.provider(), order.state(), order.placeOfSupply(), order.totalPaise(),
                order.createdAt(), order.paidAt(), order.accessUntil(), order.refundedAt(),
                order.state() == OrderStatus.PENDING ? order.gatewayCheckoutUrl() : null,
                !now().isBefore(order.checkoutExpiresAt()));
    }

    private static Order invoiceOrder(BillingOrderEntity order) {
        return new Order(order.id(), order.provider(), order.state(), order.placeOfSupply(), order.subtotalPaise(),
                order.cgstPaise(), order.sgstPaise(), order.igstPaise(), order.totalPaise(), order.createdAt(),
                order.checkoutExpiresAt(), order.paidAt(), order.accessUntil(), order.refundedAt(), order.gatewayLinkId(),
                order.gatewayCheckoutUrl(), order.gatewayPaymentId(), order.gatewayRefundId(), order.refundAttempt());
    }

    private void requireMode(PaymentMode expected) {
        requireCheckout();
        if (mode != expected) throw conflict("That test billing mode is currently unavailable.");
    }

    private void requireCheckout() {
        if (mode == PaymentMode.DISABLED || mode == PaymentMode.RAZORPAY_TEST && !gateway.available()) {
            throw new TrustFailure(HttpStatus.SERVICE_UNAVAILABLE, "CHECKOUT_UNAVAILABLE", "Test checkout is unavailable.");
        }
    }

    private static Conflict conflict(String message) {
        return new Conflict("BILLING_CONFLICT", message);
    }

    private static NotFound missing() {
        return new NotFound("BILLING_ORDER_NOT_FOUND", "This billing record is unavailable.");
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }



    public record Order(UUID id, PaymentMode provider, OrderStatus state, PlaceOfSupply placeOfSupply, int subtotalPaise, int cgstPaise, int sgstPaise,
                 int igstPaise, int totalPaise, OffsetDateTime createdAt, OffsetDateTime checkoutExpiresAt,
                 OffsetDateTime paidAt, OffsetDateTime accessUntil, OffsetDateTime refundedAt,
                 String gatewayLinkId, String gatewayCheckoutUrl, String gatewayPaymentId, String gatewayRefundId,
                 int refundAttempt) {
    }
    public record PlusRevoked(UUID accountId) {}
}
