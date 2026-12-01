-- Email OTP accounts can be created without a password.
ALTER TABLE account_private
    ALTER COLUMN password_hash DROP NOT NULL;
