CREATE TABLE matching_settings (
    profile_id UUID PRIMARY KEY REFERENCES profiles(id) ON DELETE CASCADE,
    birth_star SMALLINT CHECK (birth_star BETWEEN 1 AND 27),
    birth_pada SMALLINT CHECK (birth_pada BETWEEN 1 AND 4),
    share_visits BOOLEAN NOT NULL DEFAULT false,
    CHECK ((birth_star IS NULL) = (birth_pada IS NULL))
);

CREATE TABLE shortlisted_profiles (
    owner_profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    target_profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    saved_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (owner_profile_id, target_profile_id),
    CHECK (owner_profile_id <> target_profile_id)
);

CREATE INDEX shortlist_by_target ON shortlisted_profiles (target_profile_id);

CREATE TABLE saved_profile_searches (
    id UUID PRIMARY KEY,
    account_id UUID NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    name VARCHAR(80) NOT NULL CHECK (length(btrim(name)) > 0),
    filters JSONB NOT NULL CHECK (jsonb_typeof(filters) = 'object'),
    saved_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (account_id, name)
);

CREATE TABLE profile_visits (
    visitor_profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    visited_profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    viewed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (visitor_profile_id, visited_profile_id),
    CHECK (visitor_profile_id <> visited_profile_id)
);

CREATE INDEX profile_visits_by_visited ON profile_visits (visited_profile_id, viewed_at DESC);
