-- Image ads have no display size (the shop did not want to choose one): drop what V4 added.
ALTER TABLE ads DROP CONSTRAINT ck_ads_display_size;
ALTER TABLE ads DROP COLUMN display_size;
