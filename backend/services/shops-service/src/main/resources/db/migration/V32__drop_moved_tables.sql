-- The split of the old shop-service is finished (docs/service-split.md): these tables moved to the service that owns
-- them now, and nothing in shops-service reads or writes them. Before this ran on the local database, every row was
-- checked to be in its new home (by primary key) and the tables were copied to the locked schema HEALTHPLUS_SHOP_OLD.
--
-- Kept on purpose: the read copies History and statistics use (orders, order_items, order_events, order_refunds,
-- return_requests, products, product_variants, product_images, price_changes, inventory_changes, feedback,
-- buyer_addresses), and bills and wallet_deposits, which History -> Financial still reads.
--
-- CASCADE CONSTRAINTS also drops the foreign keys between these tables, so the order does not matter.

-- promotion-service
DROP TABLE bundle_items CASCADE CONSTRAINTS;
DROP TABLE bundles CASCADE CONSTRAINTS;
DROP TABLE class_theme_items CASCADE CONSTRAINTS;
DROP TABLE class_themes CASCADE CONSTRAINTS;
DROP TABLE classification_products CASCADE CONSTRAINTS;
DROP TABLE shop_classifications CASCADE CONSTRAINTS;
DROP TABLE classifications CASCADE CONSTRAINTS;
DROP TABLE lowest_requests CASCADE CONSTRAINTS;
DROP TABLE preferentials CASCADE CONSTRAINTS;
DROP TABLE price_reductions CASCADE CONSTRAINTS;
DROP TABLE ads CASCADE CONSTRAINTS;

-- store-service
DROP TABLE buyer_cart_items CASCADE CONSTRAINTS;
DROP TABLE buyer_favorites CASCADE CONSTRAINTS;

-- warehouse-service
DROP TABLE consign_entries CASCADE CONSTRAINTS;
DROP TABLE consign_requests CASCADE CONSTRAINTS;
DROP TABLE consignors CASCADE CONSTRAINTS;
DROP TABLE order_returns CASCADE CONSTRAINTS;
DROP TABLE stock_receipts CASCADE CONSTRAINTS;

-- admin-service
DROP TABLE faq_items CASCADE CONSTRAINTS;
DROP TABLE platform_settings CASCADE CONSTRAINTS;

-- media-service
DROP TABLE media_files CASCADE CONSTRAINTS;

-- notification-service
DROP TABLE notification_reads CASCADE CONSTRAINTS;
DROP TABLE notification_marks CASCADE CONSTRAINTS;
DROP TABLE notifications CASCADE CONSTRAINTS;
DROP TABLE thread_messages CASCADE CONSTRAINTS;
DROP TABLE threads CASCADE CONSTRAINTS;
DROP TABLE product_questions CASCADE CONSTRAINTS;

-- statistics-service
DROP TABLE product_daily_visits CASCADE CONSTRAINTS;
DROP TABLE product_hourly_visits CASCADE CONSTRAINTS;
DROP TABLE shop_daily_visits CASCADE CONSTRAINTS;
DROP TABLE shop_hourly_visits CASCADE CONSTRAINTS;
DROP TABLE staff_daily_work CASCADE CONSTRAINTS;

-- staff-service
DROP TABLE staff CASCADE CONSTRAINTS;
DROP TABLE shop_roles CASCADE CONSTRAINTS;

-- products-service
DROP TABLE min_price_requests CASCADE CONSTRAINTS;
DROP TABLE photo_requests CASCADE CONSTRAINTS;
DROP TABLE trash_classes CASCADE CONSTRAINTS;
