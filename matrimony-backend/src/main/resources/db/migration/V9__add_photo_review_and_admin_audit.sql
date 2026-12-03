ALTER TABLE photos ADD COLUMN variants_ready BOOLEAN NOT NULL DEFAULT false;

CREATE TABLE admin_totp_usage (
    account_id UUID PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
    last_used_step BIGINT NOT NULL
);

CREATE TABLE admin_audit_log (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    admin_account_id UUID REFERENCES accounts(id) ON DELETE SET NULL,
    action VARCHAR(50) NOT NULL,
    target_id UUID,
    reason VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
