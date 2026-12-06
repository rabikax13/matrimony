ALTER TABLE profiles
    ADD COLUMN normalized_full_name TEXT GENERATED ALWAYS AS (
        lower(btrim(regexp_replace(full_name, '[[:space:]]+', ' ', 'g')))
    ) STORED,
    ADD COLUMN moderation_reason VARCHAR(40),
    ADD COLUMN automatically_approved BOOLEAN NOT NULL DEFAULT false;

CREATE INDEX profiles_submitted_identity_idx
    ON profiles (normalized_full_name, date_of_birth)
    WHERE approval_status IN ('PENDING', 'APPROVED');

ALTER TABLE photos ADD COLUMN content_sha256 VARCHAR(64);

CREATE INDEX photos_content_sha256_idx
    ON photos (content_sha256) WHERE content_sha256 IS NOT NULL;
