-- Oracle. Notifications and audit entries can arrive through Azure Service Bus, which may deliver a message
-- more than once: the event's id is stored and unique, so a repeat is skipped. NULL for rows written before.
ALTER TABLE notifications ADD (event_id VARCHAR2(40));
ALTER TABLE audit_log ADD (event_id VARCHAR2(40));
CREATE UNIQUE INDEX ux_notifications_event ON notifications (event_id);
CREATE UNIQUE INDEX ux_audit_event ON audit_log (event_id);
