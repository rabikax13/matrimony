CREATE TABLE auth_token_revocations (
    token_id UUID PRIMARY KEY,
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX auth_revocations_expiry ON auth_token_revocations (expires_at);

CREATE TABLE admin_login_challenges (
    token_hash VARCHAR(64) PRIMARY KEY,
    account_id UUID NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 5)
);

CREATE INDEX admin_login_challenges_account ON admin_login_challenges (account_id);
CREATE INDEX admin_login_challenges_expiry ON admin_login_challenges (expires_at);
