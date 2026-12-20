-- Order details show an order's history only with ORDER_HISTORY; the built-in Pharmacist kept seeing it before, so
-- shops created earlier get it added to their Pharmacist role (new shops get it from Permissions.defaultsFor).
UPDATE shop_roles
SET permissions = permissions || ',ORDER_HISTORY'
WHERE builtin = 'PHARMACIST'
  AND INSTR(',' || permissions || ',', ',ORDER_HISTORY,') = 0;
