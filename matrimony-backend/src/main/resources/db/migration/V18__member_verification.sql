ALTER TABLE accounts
    ADD COLUMN phone_verification_required BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN phone_verified_at TIMESTAMPTZ,
    ADD COLUMN phone_verification_method VARCHAR(12)
        CHECK (phone_verification_method IN ('TWILIO', 'DEMO')),
    ADD CONSTRAINT phone_verification_record CHECK (
        (phone_verified_at IS NULL) = (phone_verification_method IS NULL)
    );

UPDATE accounts SET phone_verification_required = true WHERE role = 'MEMBER' AND status = 'PENDING';

ALTER TABLE account_private ADD COLUMN verified_phone_encrypted TEXT;

CREATE TABLE phone_verification_challenges (
    account_id UUID PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
    phone_encrypted TEXT NOT NULL,
    method VARCHAR(12) NOT NULL CHECK (method IN ('TWILIO', 'DEMO')),
    proof VARCHAR(100) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    resend_at TIMESTAMPTZ NOT NULL,
    failed_attempts INTEGER NOT NULL DEFAULT 0 CHECK (failed_attempts BETWEEN 0 AND 5)
);

CREATE TABLE identity_verifications (
    id UUID PRIMARY KEY,
    account_id UUID NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    provider_session_id UUID UNIQUE,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'VERIFIED', 'DECLINED', 'EXPIRED', 'DEMO_VERIFIED')),
    consent_version VARCHAR(32) NOT NULL,
    consented_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    decided_at TIMESTAMPTZ
);

CREATE INDEX identity_verifications_by_account ON identity_verifications (account_id, consented_at DESC, id DESC);

CREATE TABLE identity_erasure_queue (
    session_id UUID PRIMARY KEY,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX identity_erasure_due ON identity_erasure_queue (next_attempt_at, session_id);
