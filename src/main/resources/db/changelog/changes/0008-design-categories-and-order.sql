--liquibase formatted sql

--changeset capypad:0008-design-categories-and-order
-- The categories of the design: renamed ones keep their items, dropped ones hand them to OTHER ("Inne").
UPDATE items SET category = CASE category
    WHEN 'PANTRY' THEN 'DRY_GOODS'
    WHEN 'TOILETRIES' THEN 'COSMETICS'
    WHEN 'DOCUMENTS_MONEY' THEN 'DOCUMENTS'
    WHEN 'HOME_OTHER' THEN 'OTHER'
    WHEN 'TRAVEL_FOOD' THEN 'OTHER'
    WHEN 'UNCATEGORIZED' THEN 'OTHER'
    ELSE category
END;

-- The order of the category groups a person sees, per note type: the category names joined by commas. A change is
-- written for both people of a pair, and a pair reads the row of its lower user id, so both see one order.
CREATE TABLE category_orders (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    note_type VARCHAR(20) NOT NULL,
    categories VARCHAR(1000) NOT NULL,
    PRIMARY KEY (user_id, note_type)
);
