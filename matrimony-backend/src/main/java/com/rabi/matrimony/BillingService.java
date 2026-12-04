package com.rabi.matrimony;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
class BillingService {

    static final int SUBTOTAL = 29_900;
    static final int TAX_BASIS_POINTS = 1_800;
    static final int TAX = SUBTOTAL * TAX_BASIS_POINTS / 10_000;
    static final int DAYS = 30;
    private static final String ACTIVE = "state IN ('PAID','REFUND_PENDING','REFUND_FAILED') AND access_until > now()";
    private static final String COLUMNS = """
            id, provider, state, place_of_supply, subtotal_paise, cgst_paise, sgst_paise, igst_paise, total_paise,
            created_at, checkout_expires_at, paid_at, access_until, refunded_at, gateway_link_id,
            gateway_checkout_url, gateway_payment_id, gateway_refund_id, refund_attempt
            """;

    private final JdbcClient jdbc;
    private final ApprovedMemberProfiles profiles;
    private final RazorpayTestGateway gateway;
    private final Mode mode;
    private final ApplicationEventPublisher events;

    BillingService(JdbcClient jdbc, ApprovedMemberProfiles profiles, RazorpayTestGateway gateway,
                   TrustVerificationService trust, ApplicationEventPublisher events, @Value("${app.payments.mode:}") String configuredMode) {
        this.jdbc = jdbc;
        this.profiles = profiles;
        this.gateway = gateway;
        this.events = events;
        this.mode = configuredMode.isBlank() ? (trust.demoEnabled() ? Mode.DEMO : Mode.DISABLED)
                : Mode.valueOf(configuredMode.strip().toUpperCase(Locale.ROOT).replace('-', '_'));
    }

    @Transactional(readOnly = true)
    public Dashboard dashboard(UUID account) {
        var orders = jdbc.sql("SELECT " + COLUMNS + " FROM billing_orders WHERE account_id = :id ORDER BY created_at DESC LIMIT 50")
                .param("id", account).query(Order.class).list().stream().map(Order::view).toList();
        var plusUntil = plusUntil(account);
        return new Dashboard(mode, mode != Mode.DISABLED && (mode != Mode.RAZORPAY_TEST || gateway.available()),
                plusUntil != null, plusUntil, SUBTOTAL, TAX, DAYS, orders);
    }

    boolean hasPlus(UUID account) {
        return plusUntil(account) != null;
    }

    String provider() {
        return mode.name();
    }

    static String activePlus(String accountExpression) {
        return "EXISTS (SELECT 1 FROM billing_orders WHERE account_id = " + accountExpression
                + " AND provider = :plusProvider AND " + ACTIVE + ")";
    }

    static TrustFailure plusRequired(String message) {
        return new TrustFailure(HttpStatus.FORBIDDEN, "PLUS_REQUIRED", message);
    }

    private OffsetDateTime plusUntil(UUID account) {
        if (mode == Mode.DISABLED) return null;
        return jdbc.sql("SELECT access_until FROM billing_orders WHERE account_id = :id AND provider = :provider AND "
                + ACTIVE + " ORDER BY access_until DESC LIMIT 1").param("id", account).param("provider", mode.name())
                .query(OffsetDateTime.class).optional().orElse(null);
    }

    @Transactional
    public OrderView create(UUID account, Place place) {
        requireCheckout();
        profiles.requireViewer(account);
        lockAccount(account);
        if (hasPlus(account)) throw conflict("Plus is already active.");
        cleanupDemoOrders(account);
        var existing = jdbc.sql("SELECT " + COLUMNS + """
                FROM billing_orders WHERE account_id = :id AND provider = :provider AND state = 'PENDING'
                """).param("id", account).param("provider", mode.name()).query(Order.class).optional().orElse(null);
        if (existing != null) return existing.view();

        boolean localTax = place == Place.TAMIL_NADU;
        return jdbc.sql("""
                INSERT INTO billing_orders (id, account_id, provider, place_of_supply, subtotal_paise,
                    cgst_paise, sgst_paise, igst_paise, checkout_expires_at)
                VALUES (:id, :account, :provider, :place, :subtotal, :localTax, :localTax, :interstate, :expires)
                RETURNING
                """ + COLUMNS).param("id", UUID.randomUUID()).param("account", account).param("provider", mode.name())
                .param("place", place.name()).param("subtotal", SUBTOTAL).param("localTax", localTax ? TAX / 2 : 0)
                .param("interstate", localTax ? 0 : TAX).param("expires", now().plusDays(1))
                .query(Order.class).single().view();
    }

    @Transactional
    public OrderView checkout(UUID account, UUID id) {
        var order = owned(account, id, true);
        if (order.state() != State.PENDING) return order.view();
        requireMode(order.provider());
        if (order.provider() == Mode.DEMO || order.gatewayLinkId() != null) return order.view();
        // Allow a recovered link to be checked even after its original checkout window.
        var link = gateway.checkout(id, order.totalPaise(), order.checkoutExpiresAt());
        if (link == null) {
            close(order);
            return owned(account, id, false).view();
        }
        jdbc.sql("""
                UPDATE billing_orders SET gateway_link_id = :link, gateway_checkout_url = :url WHERE id = :id
                """).param("id", id).param("link", link.id()).param("url", link.url()).update();
        return owned(account, id, false).view();
    }

    @Transactional
    public OrderView demoPayment(UUID account, UUID id, boolean success) {
        var order = owned(account, id, true);
        if (order.provider() != Mode.DEMO) throw conflict("This order uses hosted checkout.");
        requireMode(Mode.DEMO);
        if (order.state() != State.PENDING) return order.view();
        if (!now().isBefore(order.checkoutExpiresAt())) {
            close(order);
        } else if (!success) {
            jdbc.sql("UPDATE billing_orders SET state = 'FAILED' WHERE id = :id").param("id", id).update();
        } else {
            paid(order, null);
        }
        return owned(account, id, false).view();
    }

    @Transactional
    public OrderView refresh(UUID account, UUID id) {
        var order = owned(account, id, true);
        if (order.provider() == Mode.DEMO) {
            cleanupDemoOrders(account);
            return owned(account, id, false).view();
        }
        if (order.state() == State.REFUNDED || order.state() == State.EXPIRED) return order.view();
        requireMode(Mode.RAZORPAY_TEST);
        if (order.state() == State.PENDING && order.gatewayLinkId() != null) {
            var result = gateway.checkOrder(order.gatewayLinkId(), id, order.totalPaise());
            if (result.expired()) close(order);
            if (result.paymentId() != null) {
                paid(order, result.paymentId());
                order = owned(account, id, false);
            }
        }
        if (order.gatewayPaymentId() != null) checkRefund(account, order);
        return owned(account, id, false).view();
    }

    @Transactional
    public OrderView refund(UUID account, UUID id) {
        var order = owned(account, id, true);
        if (order.state() == State.REFUNDED || order.state() == State.REFUND_PENDING) return order.view();
        if (order.state() != State.PAID && order.state() != State.REFUND_FAILED) {
            throw conflict("A captured payment is required for a refund.");
        }
        requireMode(order.provider());
        if (order.provider() == Mode.DEMO) {
            refunded(account, order, null);
        } else {
            var existing = gateway.findProcessedRefund(order.gatewayPaymentId(), order.totalPaise());
            if (existing != null) refunded(account, order, existing.id());
            else {
                String key = id + "-" + order.refundAttempt();
                applyRefund(account, order, gateway.requestRefund(order.gatewayPaymentId(), order.totalPaise(), key));
            }
        }
        return owned(account, id, false).view();
    }

    Order invoice(UUID account, UUID id, boolean credit) {
        var order = owned(account, id, false);
        if (order.paidAt() == null || credit && order.refundedAt() == null) throw missing();
        return order;
    }

    private void checkRefund(UUID account, Order order) {
        var result = order.state() == State.REFUND_PENDING
                ? gateway.checkRefund(order.gatewayRefundId(), order.gatewayPaymentId(), order.totalPaise())
                : gateway.findProcessedRefund(order.gatewayPaymentId(), order.totalPaise());
        if (result != null) applyRefund(account, order, result);
    }

    private void applyRefund(UUID account, Order order, RazorpayTestGateway.Refund refund) {
        switch (refund.status()) {
            case "processed" -> refunded(account, order, refund.id());
            case "pending" -> jdbc.sql("""
                    UPDATE billing_orders SET state = 'REFUND_PENDING', gateway_refund_id = :refund WHERE id = :id
                    """).param("id", order.id()).param("refund", refund.id()).update();
            case "failed" -> jdbc.sql("""
                    UPDATE billing_orders SET state = 'REFUND_FAILED', gateway_refund_id = :refund,
                        refund_attempt = refund_attempt + 1 WHERE id = :id
                    """).param("id", order.id()).param("refund", refund.id()).update();
            default -> throw new IllegalStateException("Unknown refund state");
        }
    }

    private void paid(Order order, String paymentId) {
        var timestamp = now();
        jdbc.sql("""
                UPDATE billing_orders SET state = 'PAID', paid_at = :now, access_until = :expires,
                    gateway_payment_id = :payment WHERE id = :id
                """).param("id", order.id()).param("now", timestamp).param("expires", timestamp.plusDays(DAYS))
                .param("payment", paymentId).update();
    }

    private void refunded(UUID account, Order order, String refundId) {
        jdbc.sql("""
                UPDATE billing_orders SET state = 'REFUNDED', refunded_at = now(), gateway_refund_id = :refund WHERE id = :id
                """).param("id", order.id()).param("refund", refundId).update();
        if (!hasPlus(account)) events.publishEvent(new PlusRevoked(account));
    }

    private void close(Order order) {
        jdbc.sql("UPDATE billing_orders SET state = 'EXPIRED' WHERE id = :id").param("id", order.id()).update();
    }

    private void cleanupDemoOrders(UUID account) {
        jdbc.sql("""
                UPDATE billing_orders SET state = 'EXPIRED'
                WHERE account_id = :id AND provider = 'DEMO' AND state = 'PENDING' AND checkout_expires_at <= now()
                """).param("id", account).update();
    }

    private void lockAccount(UUID account) {
        jdbc.sql("SELECT id FROM accounts WHERE id = :id FOR UPDATE").param("id", account)
                .query(UUID.class).optional().orElseThrow(BillingService::missing);
    }

    private Order owned(UUID account, UUID id, boolean lock) {
        if (lock) lockAccount(account);
        return jdbc.sql("SELECT " + COLUMNS + " FROM billing_orders WHERE account_id = :account AND id = :id"
                + (lock ? " FOR UPDATE" : "")).param("account", account).param("id", id)
                .query(Order.class).optional().orElseThrow(BillingService::missing);
    }

    private void requireMode(Mode expected) {
        requireCheckout();
        if (mode != expected) throw conflict("That test billing mode is currently unavailable.");
    }

    private void requireCheckout() {
        if (mode == Mode.DISABLED || mode == Mode.RAZORPAY_TEST && !gateway.available()) {
            throw new TrustFailure(HttpStatus.SERVICE_UNAVAILABLE, "CHECKOUT_UNAVAILABLE", "Test checkout is unavailable.");
        }
    }

    private static TrustFailure conflict(String message) {
        return new TrustFailure(HttpStatus.CONFLICT, "BILLING_CONFLICT", message);
    }

    private static TrustFailure missing() {
        return new TrustFailure(HttpStatus.NOT_FOUND, "BILLING_ORDER_NOT_FOUND", "This billing record is unavailable.");
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    enum Mode { DISABLED, DEMO, RAZORPAY_TEST }
    enum State { PENDING, FAILED, EXPIRED, PAID, REFUND_PENDING, REFUND_FAILED, REFUNDED }
    enum Place {
        TAMIL_NADU("Tamil Nadu (33)"), KARNATAKA("Karnataka (29)");
        final String label;
        Place(String label) { this.label = label; }
    }

    record Dashboard(Mode mode, boolean checkoutAvailable, boolean plusActive, OffsetDateTime plusUntil,
                     int subtotalPaise, int taxPaise, int planDays, List<OrderView> orders) {}
    record OrderView(UUID id, Mode provider, State state, Place placeOfSupply, int totalPaise,
                     OffsetDateTime createdAt, OffsetDateTime paidAt, OffsetDateTime accessUntil,
                     OffsetDateTime refundedAt, String checkoutUrl, boolean checkoutExpired) {}
    record Order(UUID id, Mode provider, State state, Place placeOfSupply, int subtotalPaise, int cgstPaise, int sgstPaise,
                 int igstPaise, int totalPaise, OffsetDateTime createdAt, OffsetDateTime checkoutExpiresAt,
                 OffsetDateTime paidAt, OffsetDateTime accessUntil, OffsetDateTime refundedAt,
                 String gatewayLinkId, String gatewayCheckoutUrl, String gatewayPaymentId, String gatewayRefundId,
                 int refundAttempt) {
        OrderView view() {
            return new OrderView(id, provider, state, placeOfSupply, totalPaise, createdAt, paidAt, accessUntil,
                    refundedAt, state == State.PENDING ? gatewayCheckoutUrl : null, !now().isBefore(checkoutExpiresAt));
        }
    }
    record PlusRevoked(UUID accountId) {}
}
