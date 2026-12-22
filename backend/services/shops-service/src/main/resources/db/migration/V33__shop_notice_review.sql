-- My notices: a notice the shop writes waits for the admin's approval before a News service request can use it.
-- It keeps when it was written and who wrote it (name and mobile at that time), shown with the notice.
ALTER TABLE shop_notices ADD (
    review        VARCHAR2(20)   DEFAULT 'PENDING' NOT NULL,
    reject_reason NVARCHAR2(500),
    created_at    TIMESTAMP      DEFAULT SYSTIMESTAMP NOT NULL,
    decided_at    TIMESTAMP,
    created_by    NUMBER(19),
    creator_name  NVARCHAR2(100),
    creator_phone VARCHAR2(20),
    CONSTRAINT ck_shopnotice_review CHECK (review IN ('PENDING', 'APPROVED', 'REJECTED'))
);

-- The notices there already were usable: they count as approved, written by the shop's owner.
UPDATE shop_notices n SET
    review = 'APPROVED',
    decided_at = SYSTIMESTAMP,
    created_by = (SELECT s.owner_user_id FROM shops s WHERE s.id = n.shop_id),
    creator_name = (SELECT s.owner_name FROM shops s WHERE s.id = n.shop_id),
    creator_phone = (SELECT s.phone FROM shops s WHERE s.id = n.shop_id);

CREATE INDEX ix_shopnotice_review ON shop_notices (review, id);
