--liquibase formatted sql

--changeset capypad:0006-pair-and-note-owner
-- A person has at most one partner, stored on both rows; UNIQUE keeps two people from claiming the same partner.
ALTER TABLE users ADD COLUMN partner_id BIGINT NULL REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE users ADD CONSTRAINT uq_users_partner_id UNIQUE (partner_id);
ALTER TABLE users ADD CONSTRAINT ck_users_partner_not_self CHECK (partner_id <> id);
ALTER TABLE users ADD COLUMN avatar VARCHAR(10) NOT NULL DEFAULT 'CAPY';

-- A list belongs to its owner; shared opens it to the owner's partner.
ALTER TABLE notes ADD COLUMN owner_id BIGINT NULL REFERENCES users(id);
ALTER TABLE notes ADD COLUMN shared BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE notes n SET owner_id = (
    SELECT m.user_id FROM note_members m WHERE m.note_id = n.id ORDER BY m.added_at, m.user_id LIMIT 1);
DELETE FROM notes WHERE owner_id IS NULL;
ALTER TABLE notes ALTER COLUMN owner_id SET NOT NULL;
CREATE INDEX idx_notes_owner_id ON notes (owner_id);

-- The last visit of each person to each list, which the change badge compares items against.
CREATE TABLE note_visits (
    note_id BIGINT NOT NULL REFERENCES notes(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES users(id),
    last_visited_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (note_id, user_id)
);
INSERT INTO note_visits (note_id, user_id, last_visited_at)
SELECT note_id, user_id, last_visited_at FROM note_members WHERE last_visited_at IS NOT NULL;

DROP TABLE note_members;
