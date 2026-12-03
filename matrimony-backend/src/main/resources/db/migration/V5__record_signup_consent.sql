ALTER TABLE accounts ADD COLUMN signup_ip INET;

CREATE TABLE consents (
    account_id UUID PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
    consent_version VARCHAR(32) NOT NULL,
    consent_accepted BOOLEAN NOT NULL CHECK (consent_accepted),
    marriage_intent_confirmed BOOLEAN NOT NULL CHECK (marriage_intent_confirmed),
    accepted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
