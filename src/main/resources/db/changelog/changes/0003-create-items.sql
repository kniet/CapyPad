--liquibase formatted sql

--changeset capypad:0003-create-items
CREATE TABLE items (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    note_id BIGINT NOT NULL REFERENCES notes(id) ON DELETE CASCADE,
    content VARCHAR(100) NOT NULL,
    category VARCHAR(40) NOT NULL,
    category_set_by_user BOOLEAN NOT NULL,
    created_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_items_note_id ON items (note_id);
