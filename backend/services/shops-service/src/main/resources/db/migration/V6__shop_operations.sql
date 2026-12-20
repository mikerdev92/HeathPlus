-- Oracle. Shop operations: a shop that leaves orders unprocessed too long is stopped automatically and returns
-- to operations itself once those orders are handled (Orders page: Return to Operations).
ALTER TABLE shops ADD (
    operation_stopped_at TIMESTAMP,
    operation_stop_orders NUMBER(10),
    operation_resumed_at TIMESTAMP
);
CREATE INDEX ix_shops_operation_stopped ON shops (operation_stopped_at);

-- Hours an order may stay unaccepted (Not processed / Paid) before it is overdue and stops the shop.
ALTER TABLE platform_settings ADD (
    order_process_hours NUMBER(4) DEFAULT 24 NOT NULL
);
