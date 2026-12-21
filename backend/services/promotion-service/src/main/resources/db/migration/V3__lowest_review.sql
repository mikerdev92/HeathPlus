-- Recommended service ("Lowest service" in the code): each request now waits for the platform's review.
-- Requests made before this step never had one: those already over count as approved, the rest wait for review.
ALTER TABLE lowest_requests ADD (
    review        VARCHAR2(20)   DEFAULT 'PENDING' NOT NULL,
    reject_reason VARCHAR2(500),
    decided_at    TIMESTAMP,
    CONSTRAINT ck_lowest_review CHECK (review IN ('PENDING', 'APPROVED', 'REJECTED'))
);

UPDATE lowest_requests SET review = 'APPROVED', decided_at = SYSTIMESTAMP WHERE end_day < TRUNC(SYSDATE);

CREATE INDEX ix_lowest_review ON lowest_requests (review, id);
