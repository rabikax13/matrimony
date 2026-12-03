ALTER TABLE account_private
    DROP CONSTRAINT account_private_account_id_fkey,
    ADD CONSTRAINT account_private_account_id_fkey
        FOREIGN KEY (account_id) REFERENCES accounts(id) ON DELETE CASCADE;

CREATE TABLE photo_erasure_queue (
    profile_id UUID PRIMARY KEY,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX photo_erasure_due ON photo_erasure_queue (next_attempt_at, profile_id);
CREATE INDEX admin_audit_by_target ON admin_audit_log (target_id);
CREATE INDEX admin_audit_by_actor ON admin_audit_log (admin_account_id);
