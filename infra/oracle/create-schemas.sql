-- Creates one schema (user) per service, so each microservice owns its data. Run it once on a new database,
-- as SYS, with the schemas' password as the first argument:
--   sqlplus "sys/<SYS password>@//localhost:1521/FREEPDB1 as sysdba" @infra/oracle/create-schemas.sql "<DB_PASSWORD>"
-- (Local: Oracle Database Free installed on Windows, pluggable database FREEPDB1. Azure: your Oracle PDB.)
-- If a remote SYS login fails with ORA-12637 on Windows, connect with OS authentication instead:
--   sqlplus / as sysdba, then ALTER SESSION SET CONTAINER = FREEPDB1; @infra/oracle/create-schemas.sql "<DB_PASSWORD>"
WHENEVER SQLERROR EXIT FAILURE
SET VERIFY OFF
DEFINE app_password = "&1"
CREATE USER healthplus_auth IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_users IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_notices IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_shop IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_finance IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_staff IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_products IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_orders IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_store IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_statistics IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_admin IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_media IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_promotion IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_warehouse IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_notification IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
GRANT CREATE SESSION, CREATE TABLE, CREATE SEQUENCE, CREATE VIEW TO healthplus_auth, healthplus_users, healthplus_notices, healthplus_shop, healthplus_finance, healthplus_staff, healthplus_products, healthplus_orders, healthplus_store, healthplus_statistics, healthplus_admin, healthplus_media, healthplus_promotion, healthplus_warehouse, healthplus_notification;
EXIT;
