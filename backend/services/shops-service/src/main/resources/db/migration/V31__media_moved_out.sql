-- Files moved to media-service (its own schema). History → Files now lists uploads from the audit trail, so each
-- file still here gets the FILE_ADD entry media-service writes for new uploads: "<bytes> <content type> <name>".
-- media_files itself stays until media-service's copy is checked; nothing here reads it any more.
INSERT INTO audit_log (actor_id, actor_roles, action, entity_type, entity_id, detail, created_at, shop_id, actor_name)
SELECT m.uploaded_by, 'USER', 'FILE_ADD', 'File', SUBSTR(m.media_key, 1, 40),
       SUBSTR(m.byte_size || ' ' || m.content_type || ' ' || NVL(m.file_name, m.media_key), 1, 1000),
       m.created_at, m.shop_id, m.uploader_name
FROM media_files m
WHERE m.shop_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM audit_log a WHERE a.action = 'FILE_ADD' AND a.entity_id = SUBSTR(m.media_key, 1, 40) AND a.shop_id = m.shop_id);
