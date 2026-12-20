-- order-service owns orders now (its own schema). The orders, order_items, order_events, order_refunds,
-- return_requests and feedback tables here stay as shop-service's read copy, which order-service keeps current
-- (statistics, Home, History, notifications and the admin dashboard read it). The copy takes whatever order-service
-- sends: an order line or review may name a product the products copy no longer has.
ALTER TABLE order_items DROP CONSTRAINT fk_items_product;
ALTER TABLE feedback DROP CONSTRAINT fk_feedback_product;

-- What order changes meant for the shop (score, consignment, warehouse returns, notifications), applied once each.
CREATE TABLE applied_order_effects (
    event_id    VARCHAR2(36)  PRIMARY KEY,
    kind        VARCHAR2(30)  NOT NULL,
    applied_at  TIMESTAMP     NOT NULL
);
