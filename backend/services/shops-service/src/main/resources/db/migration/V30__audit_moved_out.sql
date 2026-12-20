-- The audit trail is admin-service's: each entry is also forwarded through the outbox, keyed 'audit-' + its event
-- id (up to 40 characters). platform_settings and faq_items are admin-service's too and no longer read here.
ALTER TABLE outbox_events MODIFY (event_id VARCHAR2(64));
