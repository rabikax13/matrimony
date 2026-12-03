CREATE TABLE chat_messages (
    id UUID PRIMARY KEY,
    interest_id UUID NOT NULL REFERENCES interests(id) ON DELETE CASCADE,
    sender_profile_id UUID NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    message_text VARCHAR(1000) NOT NULL CHECK (length(btrim(message_text)) > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX chat_messages_history_idx ON chat_messages (interest_id, created_at DESC, id DESC);
CREATE INDEX chat_messages_sender_idx ON chat_messages (sender_profile_id);
