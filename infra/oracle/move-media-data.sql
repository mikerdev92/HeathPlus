-- Fills media-service's schema once, when it is first deployed on a database that already has data. Run as SYS
-- after media-service has started once (its Flyway migrations create the tables):
--   sqlplus / as sysdba, then ALTER SESSION SET CONTAINER = FREEPDB1; @infra/oracle/move-media-data.sql
-- Copies every file (pictures and PDFs, with their review state) from shops-service's schema; keys stay the same, so
-- the picture URLs products and ads keep (/api/shop/media/<key>) still work. Files uploaded to media-service before
-- this runs are kept. shops-service's media_files is no longer read afterwards (its History reads the FILE_ADD audit
-- entries its V31 migration wrote for these files).
-- It refuses to run twice (a file deleted in media-service since then would come back).
-- Local development does not need it: seed.ps1 fills it.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET SERVEROUTPUT ON
DECLARE
    n NUMBER;
BEGIN
    SELECT COUNT(*) INTO n FROM healthplus_media.media_files m
    WHERE EXISTS (SELECT 1 FROM healthplus_shop.media_files s WHERE s.media_key = m.media_key);
    IF n > 0 THEN
        RAISE_APPLICATION_ERROR(-20001, 'healthplus_media already has shops-service''s files; nothing copied');
    END IF;

    INSERT INTO healthplus_media.media_files (media_key, content_type, byte_size, content, uploaded_by, created_at, shop_id,
            file_name, uploader_name, review_status, reject_reason)
    SELECT media_key, content_type, byte_size, content, uploaded_by, created_at, shop_id, file_name, uploader_name,
           NVL(review_status, 'APPROVED'), reject_reason
    FROM healthplus_shop.media_files;
    DBMS_OUTPUT.PUT_LINE('Copied ' || SQL%ROWCOUNT || ' media_files');
    COMMIT;
END;
/
EXIT;
