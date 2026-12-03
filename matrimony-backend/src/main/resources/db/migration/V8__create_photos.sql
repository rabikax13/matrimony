CREATE TABLE photos (
    id UUID PRIMARY KEY,
    profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    storage_key TEXT NOT NULL UNIQUE,
    photo_type VARCHAR(30) NOT NULL CHECK (photo_type IN ('image/jpeg', 'image/png')),
    approval_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    is_primary BOOLEAN NOT NULL DEFAULT false,
    uploaded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX photos_profile_id_idx ON photos (profile_id);
