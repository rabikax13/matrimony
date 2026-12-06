CREATE TABLE contact_sharing_consents (
    interest_id UUID NOT NULL REFERENCES interests(id) ON DELETE CASCADE,
    profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    phone_verified_at TIMESTAMPTZ NOT NULL,
    agreed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (interest_id, profile_id)
);

CREATE INDEX contact_sharing_consents_by_profile ON contact_sharing_consents (profile_id);
