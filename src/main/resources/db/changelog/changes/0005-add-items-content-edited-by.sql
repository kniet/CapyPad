--liquibase formatted sql

--changeset capypad:0005-add-items-content-edited-by
ALTER TABLE items ADD COLUMN content_edited_by BIGINT NULL REFERENCES users(id);
