-- Oracle. Platform-wide settings edited on the admin website (one row, id = 1).
CREATE TABLE platform_settings (
    id                         NUMBER(1)       NOT NULL PRIMARY KEY,
    default_locale             VARCHAR2(10)    DEFAULT 'zh-CN' NOT NULL,
    maintenance_mode           NUMBER(1)       DEFAULT 0 NOT NULL,
    maintenance_message        NVARCHAR2(300),
    low_stock_threshold        NUMBER(5)       DEFAULT 5 NOT NULL,
    products_permitted_default NUMBER(10)      DEFAULT 500 NOT NULL,
    updated_at                 TIMESTAMP       NOT NULL,
    updated_by                 NUMBER(19),
    version                    NUMBER(19)      DEFAULT 0 NOT NULL,
    CONSTRAINT ck_settings_single CHECK (id = 1),
    CONSTRAINT ck_settings_locale CHECK (default_locale IN ('en', 'zh-CN'))
);
INSERT INTO platform_settings (id, updated_at) VALUES (1, CURRENT_TIMESTAMP);
