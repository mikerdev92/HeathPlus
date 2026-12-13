-- Creates one schema (user) per service, so each microservice owns its data. Run it once on a new database,
-- as SYS, with the schemas' password as the first argument:
--   sqlplus "sys/<SYS password>@//localhost:1521/FREEPDB1 as sysdba" @infra/oracle/create-schemas.sql "<DB_PASSWORD>"
-- (Local: Oracle Database Free installed on Windows, pluggable database FREEPDB1. Azure: your Oracle PDB.)
WHENEVER SQLERROR EXIT FAILURE
DEFINE app_password = "&1"
CREATE USER healthplus_auth IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_users IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_notices IDENTIFIED BY "&app_password" QUOTA UNLIMITED ON USERS;
GRANT CREATE SESSION, CREATE TABLE, CREATE SEQUENCE, CREATE VIEW TO healthplus_auth, healthplus_users, healthplus_notices;
EXIT;
