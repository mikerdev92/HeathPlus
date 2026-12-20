-- Each option (size, count, colour…) is its own stock unit: its own unique Inventory ID, not the parent listing's.
ALTER TABLE product_variants ADD (
    inventory_id VARCHAR2(20) DEFAULT 'INV0' NOT NULL
);
-- Backfill existing options from the same sequence as product inventory ids, so IDs stay unique across both.
UPDATE product_variants SET inventory_id = 'INV' || CAST(90000000 + id AS VARCHAR(20)) WHERE inventory_id = 'INV0';
CREATE UNIQUE INDEX ux_variant_inventory ON product_variants (inventory_id);
CREATE UNIQUE INDEX ux_product_inventory ON products (inventory_id);
