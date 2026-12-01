ALTER TABLE signup_otps RENAME TO email_otps;

ALTER TABLE email_otps
    ADD COLUMN purpose VARCHAR(10) NOT NULL DEFAULT 'SIGNUP',
    ADD CONSTRAINT email_otps_purpose_check CHECK (purpose IN ('SIGNUP', 'LOGIN'));
