CREATE TABLE interests (
    id UUID PRIMARY KEY,
    sender_profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    receiver_profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    responded_at TIMESTAMPTZ,
    CONSTRAINT interests_no_self CHECK (sender_profile_id <> receiver_profile_id),
    CONSTRAINT interests_valid_status CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED')),
    CONSTRAINT interests_response_time CHECK ((status = 'PENDING') = (responded_at IS NULL))
);

CREATE UNIQUE INDEX interests_unique_pair_idx ON interests
    (LEAST(sender_profile_id, receiver_profile_id), GREATEST(sender_profile_id, receiver_profile_id));
CREATE INDEX interests_sender_idx ON interests (sender_profile_id, created_at DESC, id DESC);
CREATE INDEX interests_receiver_idx ON interests (receiver_profile_id, created_at DESC, id DESC);
