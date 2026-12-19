-- products-service owns products now (its own schema). The products, product_variants, product_images,
-- inventory_changes and price_changes tables here stay as shop-service's read copy, which products-service keeps
-- current (orders, the store, statistics and the warehouse read it). A picture key in the copy was checked by
-- products-service when it was set; the copy must take whatever products-service sends, so it no longer checks it.
ALTER TABLE product_images DROP CONSTRAINT fk_product_images_media;
