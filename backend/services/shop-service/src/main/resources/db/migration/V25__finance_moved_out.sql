-- Oracle. The shop wallet, bills and deposits moved to finance-service (schema healthplus_finance).
-- shops.balance and shops.wallet_usd stay as a copy, kept by finance-service's WALLET_CHANGED events; this is the
-- version of the wallet the copy reflects (events with an older version are ignored).
ALTER TABLE shops ADD (wallet_version NUMBER(19) DEFAULT 0 NOT NULL);
-- bills and wallet_deposits are no longer used here. They stay until infra/oracle/move-finance-data.sql has copied
-- them to healthplus_finance; a later migration drops them.
