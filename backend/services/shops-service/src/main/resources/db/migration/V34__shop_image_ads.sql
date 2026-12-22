-- My image ads: an image row of shop_notices is an image ad the shop wrote (title, text and one approved picture of
-- the shop, by its media key). Like notices it waits for the admin's approval before an Image ad request can use it.
-- The sample picture rows from the seeder have no picture yet: the shop adds one by editing them.
ALTER TABLE shop_notices ADD (image_key VARCHAR2(120));
