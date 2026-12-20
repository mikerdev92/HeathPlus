-- Fills statistics-service's schema once, when it is first deployed on a database that already has data. Run as SYS
-- after statistics-service has started once (its Flyway migration creates the tables):
--   sqlplus / as sysdba, then ALTER SESSION SET CONTAINER = FREEPDB1; @infra/oracle/move-statistics-data.sql
-- The copies (shops, products, price changes, orders with items, reviews, return requests, addresses) come from the
-- services that own them; from then on their outboxes keep them current. The visitors, search words and employees'
-- daily work move from shops-service's schema, where they are no longer read.
-- It refuses to run if statistics-service already has visitors or work figures (it ran before). Local development does not need it: seed.ps1 fills it.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET SERVEROUTPUT ON
DECLARE
    n NUMBER;
    PROCEDURE done(what VARCHAR2) IS BEGIN DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' ' || what); END;
BEGIN
    SELECT (SELECT COUNT(*) FROM healthplus_statistics.shop_daily_visits) + (SELECT COUNT(*) FROM healthplus_statistics.staff_daily_work)
         + (SELECT COUNT(*) FROM healthplus_statistics.search_words) INTO n FROM dual;
    IF n > 0 THEN
        RAISE_APPLICATION_ERROR(-20001, 'healthplus_statistics already has data; nothing copied');
    END IF;
    -- Rows the outboxes may already have sent are replaced by the owners' current rows.
    DELETE FROM healthplus_statistics.shops;
    DELETE FROM healthplus_statistics.products;
    DELETE FROM healthplus_statistics.price_changes;
    DELETE FROM healthplus_statistics.orders;
    DELETE FROM healthplus_statistics.order_items;
    DELETE FROM healthplus_statistics.feedback;
    DELETE FROM healthplus_statistics.return_requests;
    DELETE FROM healthplus_statistics.buyer_addresses;

    INSERT INTO healthplus_statistics.shops (id, owner_user_id, name, status, country, province, city, district, credit_level, credit_score,
                                             credit_updated, created_at, version)
        SELECT id, owner_user_id, name, status, country, province, city, district, credit_level, credit_score, credit_updated, created_at, version
        FROM healthplus_shop.shops;
    done('shops');
    INSERT INTO healthplus_statistics.products (id, shop_id, product_no, name, description, kind, image_url, review_status, listing_status, price,
                                                min_price, cost_price, stock, sales, inventory_id, currency, price_no, price_approval_no,
                                                price_approval_date, recommended, ban_reason, reject_reason, scheduled_shipment, trash_class_id,
                                                hints, submitted_at, approved_at, version)
        SELECT id, shop_id, product_no, name, description, kind, image_url, review_status, listing_status, price, min_price, cost_price, stock,
               sales, inventory_id, currency, price_no, price_approval_no, price_approval_date, recommended, ban_reason, reject_reason,
               scheduled_shipment, trash_class_id, hints, submitted_at, approved_at, version
        FROM healthplus_products.products;
    done('products');
    INSERT INTO healthplus_statistics.price_changes (id, shop_id, product_id, created_at)
        SELECT id, shop_id, product_id, created_at FROM healthplus_products.price_changes;
    done('price_changes');
    INSERT INTO healthplus_statistics.orders (id, shop_id, order_no, status, client_name, contact_phone, client_username, address, region, country,
                                              province, city, district, currency, sales_price, delivery_fee, shipping_cost, refunded_amount,
                                              item_count, paid, has_preferential, buyer_user_id, deliverer_id, created_at, delivery_request_at,
                                              arrived_at, canceled_at, version)
        SELECT id, shop_id, order_no, status, client_name, contact_phone, client_username, address, region, country, province, city, district,
               currency, sales_price, delivery_fee, shipping_cost, refunded_amount, item_count, paid, has_preferential, buyer_user_id,
               deliverer_id, created_at, delivery_request_at, arrived_at, canceled_at, version
        FROM healthplus_orders.orders;
    done('orders');
    INSERT INTO healthplus_statistics.order_items (id, order_id, product_id, product_name, inventory_id, kind, quantity, unit_price)
        SELECT id, order_id, product_id, product_name, inventory_id, kind, quantity, unit_price FROM healthplus_orders.order_items;
    done('order_items');
    INSERT INTO healthplus_statistics.feedback (id, shop_id, status) SELECT id, shop_id, status FROM healthplus_orders.feedback;
    done('feedback');
    INSERT INTO healthplus_statistics.return_requests (id, shop_id, order_id, status, created_at)
        SELECT id, shop_id, order_id, status, created_at FROM healthplus_orders.return_requests;
    done('return_requests');
    INSERT INTO healthplus_statistics.buyer_addresses (id, user_id, country, province, city, district)
        SELECT id, user_id, country, province, city, district FROM healthplus_store.buyer_addresses;
    done('buyer_addresses');

    INSERT INTO healthplus_statistics.shop_daily_visits SELECT shop_id, day, wired, mobile FROM healthplus_shop.shop_daily_visits;
    done('shop_daily_visits');
    INSERT INTO healthplus_statistics.shop_hourly_visits SELECT shop_id, hour_at, wired, mobile FROM healthplus_shop.shop_hourly_visits;
    done('shop_hourly_visits');
    INSERT INTO healthplus_statistics.product_daily_visits SELECT product_id, day, shop_id, visitors FROM healthplus_shop.product_daily_visits;
    done('product_daily_visits');
    INSERT INTO healthplus_statistics.product_hourly_visits SELECT product_id, hour_at, shop_id, visitors FROM healthplus_shop.product_hourly_visits;
    done('product_hourly_visits');
    INSERT INTO healthplus_statistics.search_words SELECT shop_id, day, word, hits FROM healthplus_shop.search_words;
    done('search_words');
    INSERT INTO healthplus_statistics.staff_daily_work (staff_id, day, shop_id, reviews, inventory, products, kinds, look_success, look_fail,
                                                        work_minutes, refunds, used_seconds, packages, check_success, check_fail)
        SELECT staff_id, day, shop_id, reviews, inventory, products, kinds, look_success, look_fail, work_minutes, refunds, used_seconds, packages,
               check_success, check_fail
        FROM healthplus_shop.staff_daily_work;
    done('staff_daily_work');
    COMMIT;
END;
/
EXIT;
