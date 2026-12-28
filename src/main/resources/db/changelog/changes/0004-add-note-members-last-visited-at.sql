--liquibase formatted sql

--changeset capypad:0004-add-note-members-last-visited-at
ALTER TABLE note_members ADD COLUMN last_visited_at TIMESTAMPTZ NULL;
