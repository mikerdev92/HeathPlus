-- For a database created before notification-service existed: adds its schema only (create-schemas.sql has it for new
-- databases). Run once as SYS, like create-schemas.sql, with the schemas' password as the first argument:
--   sqlplus / as sysdba, then ALTER SESSION SET CONTAINER = FREEPDB1; @infra/oracle/add-notification-schema.sql "<DB_PASSWORD>"
WHENEVER SQLERROR EXIT FAILURE
SET VERIFY OFF
DEFINE app_password = "&1"
CREATE USER healthplus_notification IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
GRANT CREATE SESSION, CREATE TABLE, CREATE SEQUENCE, CREATE VIEW TO healthplus_notification;
EXIT;
