-- Image ads: several approved pictures shown as a slideshow, in the order the shop picked them (one URL per line;
-- image_url stays the first), and the size the ad shows at.
ALTER TABLE ads ADD (
    image_urls   NVARCHAR2(2000),
    display_size VARCHAR2(10),
    CONSTRAINT ck_ads_display_size CHECK (display_size IN ('SMALL', 'MIDDLE', 'LARGE'))
);
UPDATE ads SET image_urls = image_url WHERE image_url IS NOT NULL;
UPDATE ads SET display_size = 'MIDDLE' WHERE kind = 'IMAGE';
