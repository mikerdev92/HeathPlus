-- The photographer the Administration Department sends, recorded when a shoot request is accepted and shown to the shop.
ALTER TABLE photo_requests ADD photographer_name VARCHAR2(50);
ALTER TABLE photo_requests ADD photographer_phone VARCHAR2(20);
