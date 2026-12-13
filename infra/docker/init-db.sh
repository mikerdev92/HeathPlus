#!/bin/bash
# Runs once, when the Oracle container creates its database (gvenzl/oracle-free init hook).
# One schema (user) per service, so each microservice owns its data.
set -e
sqlplus -s / as sysdba <<SQL
ALTER SESSION SET CONTAINER = FREEPDB1;
CREATE USER healthplus_auth IDENTIFIED BY "${APP_DB_PASSWORD}" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_users IDENTIFIED BY "${APP_DB_PASSWORD}" QUOTA UNLIMITED ON USERS;
CREATE USER healthplus_notices IDENTIFIED BY "${APP_DB_PASSWORD}" QUOTA UNLIMITED ON USERS;
GRANT CREATE SESSION, CREATE TABLE, CREATE SEQUENCE, CREATE VIEW TO healthplus_auth, healthplus_users, healthplus_notices;
EXIT;
SQL
