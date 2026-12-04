ALTER TABLE account_private
    ALTER COLUMN email_encrypted DROP NOT NULL,
    ALTER COLUMN email_hash DROP NOT NULL,
    ADD COLUMN login_mobile_encrypted TEXT,
    ADD COLUMN login_mobile_hash VARCHAR(64),
    ADD COLUMN login_mobile_method VARCHAR(12) CHECK (login_mobile_method IN ('TWILIO', 'DEMO')),
    ADD CONSTRAINT account_private_email_pair CHECK ((email_encrypted IS NULL) = (email_hash IS NULL)),
    ADD CONSTRAINT account_private_mobile_fields CHECK (
        (login_mobile_encrypted IS NULL) = (login_mobile_hash IS NULL)
        AND (login_mobile_hash IS NULL) = (login_mobile_method IS NULL)
    ),
    ADD CONSTRAINT account_private_has_signin_contact CHECK (
        email_hash IS NOT NULL OR login_mobile_hash IS NOT NULL
    ),
    ADD CONSTRAINT account_private_login_mobile_unique UNIQUE (login_mobile_hash, login_mobile_method);

UPDATE accounts SET phone_verification_required = false WHERE phone_verification_required;

CREATE TABLE mobile_auth_challenges (
    account_id UUID PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
    purpose VARCHAR(10) NOT NULL CHECK (purpose IN ('SIGNUP', 'LOGIN')),
    proof VARCHAR(100) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    resend_after TIMESTAMPTZ NOT NULL,
    failed_attempts INTEGER NOT NULL DEFAULT 0 CHECK (failed_attempts BETWEEN 0 AND 5)
);
