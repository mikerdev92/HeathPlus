-- Uploaded pictures (product photos). Served at GET /api/shop/media/{media_key}; products.image_url holds that path.
CREATE TABLE media_files (
    media_key     VARCHAR2(120)   PRIMARY KEY,
    content_type  VARCHAR2(40)    NOT NULL,
    byte_size     NUMBER(10)      NOT NULL,
    content       BLOB            NOT NULL,
    uploaded_by   NUMBER(19),
    created_at    TIMESTAMP       NOT NULL
);
