ALTER TABLE contact_sharing_consents
    ADD COLUMN channel VARCHAR(5) NOT NULL DEFAULT 'PHONE',
    ADD COLUMN email_hash VARCHAR(255),
    ALTER COLUMN phone_verified_at DROP NOT NULL,
    DROP CONSTRAINT contact_sharing_consents_pkey,
    ADD PRIMARY KEY (interest_id, profile_id, channel),
    ADD CONSTRAINT contact_sharing_consents_channel_matches_credential CHECK (
        (channel = 'PHONE' AND phone_verified_at IS NOT NULL AND email_hash IS NULL) OR
        (channel = 'EMAIL' AND phone_verified_at IS NULL AND email_hash IS NOT NULL)
    );
