--liquibase formatted sql

--changeset capypad:0009-note-version
-- Moves forward with every change of a list or its items, so the app polling an open list learns cheaply that
-- nothing changed (ETag, 304).
ALTER TABLE notes ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
