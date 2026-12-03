CREATE TABLE discovery_rate_limits (
    account_id UUID NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    action VARCHAR(16) NOT NULL CHECK (action IN ('SEARCH', 'PROFILE_VIEW')),
    expires_at TIMESTAMPTZ NOT NULL,
    request_count INTEGER NOT NULL CHECK (request_count > 0),
    PRIMARY KEY (account_id, action)
);
