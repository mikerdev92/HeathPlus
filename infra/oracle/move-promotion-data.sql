-- Fills promotion-service's schema once, when it is first deployed on a database that already has data. Run as SYS
-- after promotion-service has started once (its Flyway migrations create the tables and the classification catalogue):
--   sqlplus / as sysdba, then ALTER SESSION SET CONTAINER = FREEPDB1; @infra/oracle/move-promotion-data.sql
-- Copies, ids kept, the classification catalogue (replacing the one the migration wrote, so the shops' entries keep
-- pointing at the same classifications), the shops' classification services and products, ads, bundles,
-- preferentials, price reductions and Lowest service requests from shops-service's schema. Bills in finance-service
-- keep their source ids, so a later payment still finds its ad. shops-service's copies are no longer read afterwards.
-- It refuses to run when promotion-service already has shop data (twice, or after shops started using it).
-- Local development does not need it: seed.ps1 fills it.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET SERVEROUTPUT ON
DECLARE
    n NUMBER;
BEGIN
    SELECT (SELECT COUNT(*) FROM healthplus_promotion.ads) + (SELECT COUNT(*) FROM healthplus_promotion.bundles)
         + (SELECT COUNT(*) FROM healthplus_promotion.preferentials) + (SELECT COUNT(*) FROM healthplus_promotion.price_reductions)
         + (SELECT COUNT(*) FROM healthplus_promotion.lowest_requests) + (SELECT COUNT(*) FROM healthplus_promotion.classification_products)
      INTO n FROM dual;
    IF n > 0 THEN
        RAISE_APPLICATION_ERROR(-20001, 'healthplus_promotion already has shop data; nothing copied');
    END IF;

    DELETE FROM healthplus_promotion.shop_classifications;
    DELETE FROM healthplus_promotion.class_theme_items;
    DELETE FROM healthplus_promotion.classifications;
    DELETE FROM healthplus_promotion.class_themes;
    INSERT INTO healthplus_promotion.class_themes (id, name, description, icon, position)
        SELECT id, name, description, icon, position FROM healthplus_shop.class_themes;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' class_themes');
    INSERT INTO healthplus_promotion.classifications (id, group_name, name, kind, position)
        SELECT id, group_name, name, kind, position FROM healthplus_shop.classifications;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' classifications');
    INSERT INTO healthplus_promotion.class_theme_items (theme_id, classification_id, position)
        SELECT theme_id, classification_id, position FROM healthplus_shop.class_theme_items;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' class_theme_items');
    INSERT INTO healthplus_promotion.shop_classifications (shop_id, classification_id, service_until)
        SELECT shop_id, classification_id, service_until FROM healthplus_shop.shop_classifications;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' shop_classifications');
    INSERT INTO healthplus_promotion.classification_products (id, shop_id, classification_id, product_id, status, reject_reason, added_at)
        SELECT id, shop_id, classification_id, product_id, status, reject_reason, added_at FROM healthplus_shop.classification_products;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' classification_products');
    INSERT INTO healthplus_promotion.lowest_requests (id, shop_id, position, days, start_day, end_day, product_nos, amount, requested_at)
        SELECT id, shop_id, position, days, start_day, end_day, product_nos, amount, requested_at FROM healthplus_shop.lowest_requests;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' lowest_requests');
    INSERT INTO healthplus_promotion.ads (id, shop_id, kind, title, content, status, requested_at, display_from, display_to, today_visitors, total_visitors, visitors_day, paid, classification, by_points, reject_reason, description, with_contact, with_images, additional_info, contact_info, version, image_url)
        SELECT id, shop_id, kind, title, content, status, requested_at, display_from, display_to, today_visitors, total_visitors, visitors_day, paid, classification, by_points, reject_reason, description, with_contact, with_images, additional_info, contact_info, version, image_url FROM healthplus_shop.ads;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' ads');
    INSERT INTO healthplus_promotion.bundles (id, shop_id, bundle_no, name, in_use, updated_at, version)
        SELECT id, shop_id, bundle_no, name, in_use, updated_at, version FROM healthplus_shop.bundles;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' bundles');
    INSERT INTO healthplus_promotion.bundle_items (id, bundle_id, product_id, item_count, reduction, display, position)
        SELECT id, bundle_id, product_id, item_count, reduction, display, position FROM healthplus_shop.bundle_items;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' bundle_items');
    INSERT INTO healthplus_promotion.preferentials (id, shop_id, product_id, pref_type, value, start_day, end_day, review, reject_reason, added_at, version)
        SELECT id, shop_id, product_id, pref_type, value, start_day, end_day, review, reject_reason, added_at, version FROM healthplus_shop.preferentials;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' preferentials');
    INSERT INTO healthplus_promotion.price_reductions (id, shop_id, product_id, reduced_price, start_day, end_day, created_at, version)
        SELECT id, shop_id, product_id, reduced_price, start_day, end_day, created_at, version FROM healthplus_shop.price_reductions;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' price_reductions');
    COMMIT;
    EXECUTE IMMEDIATE 'ALTER TABLE healthplus_promotion.class_themes MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH LIMIT VALUE)';
    EXECUTE IMMEDIATE 'ALTER TABLE healthplus_promotion.classifications MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH LIMIT VALUE)';
    EXECUTE IMMEDIATE 'ALTER TABLE healthplus_promotion.classification_products MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH LIMIT VALUE)';
    EXECUTE IMMEDIATE 'ALTER TABLE healthplus_promotion.lowest_requests MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH LIMIT VALUE)';
    EXECUTE IMMEDIATE 'ALTER TABLE healthplus_promotion.ads MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH LIMIT VALUE)';
    EXECUTE IMMEDIATE 'ALTER TABLE healthplus_promotion.bundles MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH LIMIT VALUE)';
    EXECUTE IMMEDIATE 'ALTER TABLE healthplus_promotion.bundle_items MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH LIMIT VALUE)';
    EXECUTE IMMEDIATE 'ALTER TABLE healthplus_promotion.preferentials MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH LIMIT VALUE)';
    EXECUTE IMMEDIATE 'ALTER TABLE healthplus_promotion.price_reductions MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH LIMIT VALUE)';
END;
/
EXIT;
