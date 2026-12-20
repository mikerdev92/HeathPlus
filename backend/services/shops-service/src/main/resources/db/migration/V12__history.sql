-- History (app sidebar): who did it, by name, kept with each audit entry (staff may later leave the shop);
-- uploaded files are kept per shop with their original name.
ALTER TABLE audit_log ADD (actor_name NVARCHAR2(100));
CREATE INDEX ix_audit_shop ON audit_log (shop_id, created_at);

ALTER TABLE media_files ADD (
    shop_id       NUMBER(19),
    file_name     NVARCHAR2(200),
    uploader_name NVARCHAR2(100)
);
CREATE INDEX ix_media_shop ON media_files (shop_id, created_at);
