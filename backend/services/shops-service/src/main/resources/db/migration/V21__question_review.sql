-- Product questions wait for Administration Department approval before the shop sees them
-- (same rule as Users ↔ Company messages). Existing rows stay visible to shops.
ALTER TABLE product_questions ADD (
    review            NVARCHAR2(20) DEFAULT 'APPROVED' NOT NULL,
    reject_reason     NVARCHAR2(500),
    thread_message_id NUMBER(19)
);
ALTER TABLE product_questions ADD CONSTRAINT ck_questions_review CHECK (review IN ('PENDING', 'APPROVED', 'REJECTED'));
CREATE INDEX ix_questions_review ON product_questions (review, asked_at);
CREATE INDEX ix_questions_message ON product_questions (thread_message_id);
