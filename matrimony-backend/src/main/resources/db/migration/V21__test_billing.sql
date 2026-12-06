CREATE TABLE billing_orders (
    id UUID PRIMARY KEY,
    account_id UUID NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    provider VARCHAR(20) NOT NULL CHECK (provider IN ('DEMO', 'RAZORPAY_TEST')),
    state VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (state IN ('PENDING', 'FAILED', 'EXPIRED', 'PAID', 'REFUND_PENDING', 'REFUND_FAILED', 'REFUNDED')),
    place_of_supply VARCHAR(20) NOT NULL CHECK (place_of_supply IN ('TAMIL_NADU', 'KARNATAKA')),
    subtotal_paise INTEGER NOT NULL CHECK (subtotal_paise > 0),
    cgst_paise INTEGER NOT NULL CHECK (cgst_paise >= 0),
    sgst_paise INTEGER NOT NULL CHECK (sgst_paise >= 0),
    igst_paise INTEGER NOT NULL CHECK (igst_paise >= 0),
    total_paise INTEGER GENERATED ALWAYS AS (subtotal_paise + cgst_paise + sgst_paise + igst_paise) STORED,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    checkout_expires_at TIMESTAMPTZ NOT NULL,
    paid_at TIMESTAMPTZ,
    access_until TIMESTAMPTZ,
    refunded_at TIMESTAMPTZ,
    gateway_link_id TEXT UNIQUE,
    gateway_checkout_url TEXT,
    gateway_payment_id TEXT UNIQUE,
    gateway_refund_id TEXT UNIQUE,
    refund_attempt INTEGER NOT NULL DEFAULT 0 CHECK (refund_attempt >= 0),
    CHECK ((paid_at IS NULL) = (access_until IS NULL)),
    CHECK ((state IN ('PENDING', 'FAILED', 'EXPIRED')) = (paid_at IS NULL)),
    CHECK ((state = 'REFUNDED') = (refunded_at IS NOT NULL)),
    CHECK ((gateway_link_id IS NULL) = (gateway_checkout_url IS NULL))
);
CREATE INDEX billing_orders_by_account ON billing_orders (account_id, created_at DESC);
CREATE UNIQUE INDEX billing_orders_one_pending ON billing_orders (account_id, provider) WHERE state = 'PENDING';
