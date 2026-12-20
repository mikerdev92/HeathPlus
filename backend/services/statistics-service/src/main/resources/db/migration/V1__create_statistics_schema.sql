-- statistics-service: the shop's Analyze pages, the Home charts and the admin dashboard.
--
-- Copies (read-only here, written only by the /internal/*/sync endpoints): the services that own the data send their
-- changes through their outboxes. Only the columns the statistics read are kept; there are no foreign keys between
-- them because the copies arrive from different services in their own order.

CREATE TABLE shops (
    id             NUMBER(19)     PRIMARY KEY,
    owner_user_id  NUMBER(19)     NOT NULL,
    name           NVARCHAR2(100) NOT NULL,
    status         VARCHAR2(20)   NOT NULL,
    country        NVARCHAR2(80),
    province       NVARCHAR2(80),
    city           NVARCHAR2(80),
    district       NVARCHAR2(80),
    credit_level   NUMBER(3)      DEFAULT 1 NOT NULL,
    credit_score   NUMBER(5)      DEFAULT 60 NOT NULL,
    credit_updated DATE,
    created_at     TIMESTAMP      NOT NULL,
    version        NUMBER(19)     DEFAULT 0 NOT NULL
);

CREATE TABLE products (
    id                  NUMBER(19)      PRIMARY KEY,
    shop_id             NUMBER(19)      NOT NULL,
    product_no          VARCHAR2(20)    NOT NULL,
    name                NVARCHAR2(200)  NOT NULL,
    description         NVARCHAR2(1000),
    kind                VARCHAR2(20)    NOT NULL,
    image_url           VARCHAR2(500),
    review_status       VARCHAR2(20),
    listing_status      VARCHAR2(20),
    price               NUMBER(12,2),
    min_price           NUMBER(12,2),
    cost_price          NUMBER(12,2),
    stock               NUMBER(10),
    sales               NUMBER(10)      DEFAULT 0 NOT NULL,
    inventory_id        VARCHAR2(20)    NOT NULL,
    currency            VARCHAR2(3)     DEFAULT 'RMB' NOT NULL,
    price_no            VARCHAR2(40),
    price_approval_no   VARCHAR2(40),
    price_approval_date DATE,
    recommended         NUMBER(1)       DEFAULT 0 NOT NULL,
    ban_reason          NVARCHAR2(300),
    reject_reason       NVARCHAR2(300),
    scheduled_shipment  NUMBER(1)       DEFAULT 0 NOT NULL,
    trash_class_id      NUMBER(19),
    hints               NVARCHAR2(1000),
    submitted_at        TIMESTAMP       NOT NULL,
    approved_at         TIMESTAMP,
    version             NUMBER(19)      DEFAULT 0 NOT NULL
);
CREATE INDEX ix_products_shop ON products (shop_id, listing_status);
CREATE INDEX ix_products_name ON products (listing_status, name);

CREATE TABLE price_changes (
    id         NUMBER(19) PRIMARY KEY,
    shop_id    NUMBER(19) NOT NULL,
    product_id NUMBER(19) NOT NULL,
    created_at TIMESTAMP  NOT NULL
);
CREATE INDEX ix_price_changes_at ON price_changes (created_at, shop_id);

CREATE TABLE orders (
    id                  NUMBER(19)     PRIMARY KEY,
    shop_id             NUMBER(19)     NOT NULL,
    order_no            VARCHAR2(40)   NOT NULL,
    status              VARCHAR2(20)   NOT NULL,
    client_name         NVARCHAR2(100) NOT NULL,
    contact_phone       VARCHAR2(20)   NOT NULL,
    client_username     NVARCHAR2(100),
    address             NVARCHAR2(300) NOT NULL,
    region              NVARCHAR2(100),
    country             NVARCHAR2(80),
    province            NVARCHAR2(80),
    city                NVARCHAR2(80),
    district            NVARCHAR2(80),
    currency            VARCHAR2(3)    DEFAULT 'RMB' NOT NULL,
    sales_price         NUMBER(12,2)   NOT NULL,
    delivery_fee        NUMBER(12,2)   DEFAULT 0 NOT NULL,
    shipping_cost       NUMBER(12,2),
    refunded_amount     NUMBER(12,2)   DEFAULT 0 NOT NULL,
    item_count          NUMBER(10)     DEFAULT 0 NOT NULL,
    paid                NUMBER(1)      DEFAULT 0 NOT NULL,
    has_preferential    NUMBER(1)      DEFAULT 0 NOT NULL,
    buyer_user_id       NUMBER(19),
    deliverer_id        NUMBER(19),
    created_at          TIMESTAMP      NOT NULL,
    delivery_request_at TIMESTAMP      NOT NULL,
    arrived_at          TIMESTAMP,
    canceled_at         TIMESTAMP,
    version             NUMBER(19)     DEFAULT 0 NOT NULL
);
CREATE INDEX ix_orders_shop_created ON orders (shop_id, created_at);
CREATE INDEX ix_orders_created ON orders (created_at);
CREATE INDEX ix_orders_buyer ON orders (buyer_user_id);

CREATE TABLE order_items (
    id           NUMBER(19)     PRIMARY KEY,
    order_id     NUMBER(19)     NOT NULL,
    product_id   NUMBER(19),
    product_name NVARCHAR2(200) NOT NULL,
    inventory_id VARCHAR2(20),
    kind         VARCHAR2(20),
    quantity     NUMBER(10)     NOT NULL,
    unit_price   NUMBER(12,2)   NOT NULL
);
CREATE INDEX ix_order_items_order ON order_items (order_id);
CREATE INDEX ix_order_items_product ON order_items (product_id);

CREATE TABLE return_requests (
    id         NUMBER(19)   PRIMARY KEY,
    shop_id    NUMBER(19)   NOT NULL,
    order_id   NUMBER(19)   NOT NULL,
    status     VARCHAR2(20) NOT NULL,
    created_at TIMESTAMP    NOT NULL
);
CREATE INDEX ix_return_requests_order ON return_requests (order_id);

-- Reviews, for the dashboard's counts by moderation status.
CREATE TABLE feedback (
    id      NUMBER(19)   PRIMARY KEY,
    shop_id NUMBER(19)   NOT NULL,
    status  VARCHAR2(20) NOT NULL
);
CREATE INDEX ix_feedback_shop ON feedback (shop_id, status);

-- Shoppers' delivery addresses (store-service), for the dashboard's places.
CREATE TABLE buyer_addresses (
    id       NUMBER(19)    PRIMARY KEY,
    user_id  NUMBER(19)    NOT NULL,
    country  NVARCHAR2(80),
    province NVARCHAR2(80),
    city     NVARCHAR2(80),
    district NVARCHAR2(80)
);
CREATE INDEX ix_buyer_addresses_user ON buyer_addresses (user_id);

-- Statistics of its own (moved from shop-service): visitors, search words and employees' daily work.

CREATE TABLE shop_daily_visits (
    shop_id NUMBER(19) NOT NULL,
    day     DATE       NOT NULL,
    wired   NUMBER(10) DEFAULT 0 NOT NULL,
    mobile  NUMBER(10) DEFAULT 0 NOT NULL,
    CONSTRAINT pk_shop_daily_visits PRIMARY KEY (shop_id, day)
);

CREATE TABLE shop_hourly_visits (
    shop_id NUMBER(19) NOT NULL,
    hour_at TIMESTAMP  NOT NULL,
    wired   NUMBER(10) DEFAULT 0 NOT NULL,
    mobile  NUMBER(10) DEFAULT 0 NOT NULL,
    CONSTRAINT pk_shop_hourly_visits PRIMARY KEY (shop_id, hour_at)
);

CREATE TABLE product_daily_visits (
    product_id NUMBER(19) NOT NULL,
    day        DATE       NOT NULL,
    shop_id    NUMBER(19) NOT NULL,
    visitors   NUMBER(10) DEFAULT 0 NOT NULL,
    CONSTRAINT pk_product_visits PRIMARY KEY (product_id, day)
);
CREATE INDEX ix_pvisits_shop ON product_daily_visits (shop_id, day);

CREATE TABLE product_hourly_visits (
    product_id NUMBER(19) NOT NULL,
    hour_at    TIMESTAMP  NOT NULL,
    shop_id    NUMBER(19) NOT NULL,
    visitors   NUMBER(10) DEFAULT 0 NOT NULL,
    CONSTRAINT pk_product_hourly_visits PRIMARY KEY (product_id, hour_at)
);
CREATE INDEX ix_phvisits_shop ON product_hourly_visits (shop_id, hour_at);

CREATE TABLE search_words (
    shop_id NUMBER(19)    NOT NULL,
    day     DATE          NOT NULL,
    word    NVARCHAR2(60) NOT NULL,
    hits    NUMBER(10)    NOT NULL,
    CONSTRAINT pk_search_words PRIMARY KEY (shop_id, day, word)
);

CREATE TABLE staff_daily_work (
    staff_id      NUMBER(19)    NOT NULL,
    day           DATE          NOT NULL,
    shop_id       NUMBER(19)    NOT NULL,
    reviews       NUMBER(8)     DEFAULT 0 NOT NULL,
    inventory     NUMBER(8)     DEFAULT 0 NOT NULL,
    products      NUMBER(8)     DEFAULT 0 NOT NULL,
    kinds         VARCHAR2(100),
    look_success  NUMBER(8)     DEFAULT 0 NOT NULL,
    look_fail     NUMBER(8)     DEFAULT 0 NOT NULL,
    work_minutes  NUMBER(8)     DEFAULT 0 NOT NULL,
    refunds       NUMBER(8)     DEFAULT 0 NOT NULL,
    used_seconds  NUMBER(10)    DEFAULT 0 NOT NULL,
    packages      NUMBER(8)     DEFAULT 0 NOT NULL,
    check_success NUMBER(8)     DEFAULT 0 NOT NULL,
    check_fail    NUMBER(8)     DEFAULT 0 NOT NULL,
    CONSTRAINT pk_staff_daily_work PRIMARY KEY (staff_id, day)
);
CREATE INDEX ix_work_shop ON staff_daily_work (shop_id, day);
