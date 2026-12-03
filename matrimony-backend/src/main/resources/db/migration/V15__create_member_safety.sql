CREATE TABLE blocks (
    blocker_profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    blocked_profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (blocker_profile_id, blocked_profile_id),
    CHECK (blocker_profile_id <> blocked_profile_id)
);

CREATE INDEX blocks_by_blocked_profile ON blocks (blocked_profile_id, blocker_profile_id);

CREATE TABLE reports (
    id UUID PRIMARY KEY,
    reporter_profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    reported_profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    reason VARCHAR(32) NOT NULL CHECK (
        reason IN ('HARASSMENT', 'SPAM', 'INAPPROPRIATE_CONTENT', 'FAKE_PROFILE', 'OTHER')
    ),
    description VARCHAR(1000),
    status VARCHAR(12) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'REVIEWED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_at TIMESTAMPTZ,
    reviewed_by UUID REFERENCES accounts(id) ON DELETE SET NULL,
    CHECK (reporter_profile_id <> reported_profile_id),
    CHECK ((status = 'OPEN' AND reviewed_at IS NULL AND reviewed_by IS NULL)
        OR (status = 'REVIEWED' AND reviewed_at IS NOT NULL))
);

CREATE UNIQUE INDEX reports_one_open_per_direction ON reports (reporter_profile_id, reported_profile_id)
    WHERE status = 'OPEN';
CREATE INDEX reports_by_reporter ON reports (reporter_profile_id);
CREATE INDEX reports_by_reported ON reports (reported_profile_id);
CREATE INDEX reports_by_reviewer ON reports (reviewed_by) WHERE reviewed_by IS NOT NULL;
CREATE INDEX reports_queue ON reports (status, created_at, id);
