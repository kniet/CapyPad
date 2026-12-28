--liquibase formatted sql

--changeset capypad:0007-item-done-and-note-changes
-- Whether the item is ticked off; the note list counts what is left. Ticking itself arrives with the list screen.
ALTER TABLE items ADD COLUMN done BOOLEAN NOT NULL DEFAULT FALSE;

-- The last time each person changed an item of each list (added, edited, ticked or deleted one), which the change
-- badge compares against the other person's visit. A deletion leaves no item behind, hence its own table.
CREATE TABLE note_changes (
    note_id BIGINT NOT NULL REFERENCES notes(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES users(id),
    last_changed_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (note_id, user_id)
);
