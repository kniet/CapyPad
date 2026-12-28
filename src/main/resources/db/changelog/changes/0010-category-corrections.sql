--liquibase formatted sql

--changeset capypad:0010-category-corrections
-- The categories a pair chose by hand for an item content, per note type: the first layer of categorizing, ahead of
-- the dictionary. A correction is written for both people of a pair, and a pair reads the rows of both, newest first.
CREATE TABLE category_corrections (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    note_type VARCHAR(20) NOT NULL,
    content_key VARCHAR(100) NOT NULL,
    category VARCHAR(40) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (user_id, note_type, content_key)
);
