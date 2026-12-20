-- Staff and shop roles moved to staff-service (its own schema, healthplus_staff). Staff ids are now staff-service's,
-- so the work statistics no longer point at this schema's staff table. The old staff and shop_roles tables stay
-- until the move is confirmed everywhere (infra/oracle/move-staff-data.sql copies them); nothing reads them now.
ALTER TABLE staff_daily_work DROP CONSTRAINT fk_work_staff;
