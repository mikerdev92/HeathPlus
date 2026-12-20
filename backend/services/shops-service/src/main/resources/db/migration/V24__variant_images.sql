-- Each option can show its own picture (cover still lives on products.image_url).
ALTER TABLE product_variants ADD (image_url VARCHAR2(500));
