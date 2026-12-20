package com.healthplus.seeder

import java.sql.Connection

/**
 * media-service's schema. [Catalog.upload] writes the product pictures to healthplus_shop (the shop seed reads
 * their keys there); this copies every file, keys kept, so /api/shop/media/<key> serves them from media-service.
 */
object MediaSeed {
    private const val COLUMNS = "media_key, content_type, byte_size, content, uploaded_by, created_at, shop_id, file_name, uploader_name, review_status, reject_reason"

    fun wipe(m: Connection) {
        m.exec("DELETE FROM outbox_events")
        m.exec("DELETE FROM media_files")
        m.commit()
    }

    fun move(shop: Connection, m: Connection): Map<String, Long> {
        val n = COLUMNS.split(',').size
        m.prepareStatement("INSERT INTO media_files ($COLUMNS) VALUES (${List(n) { "?" }.joinToString(", ")})").use { ps ->
            shop.createStatement().use { st ->
                st.fetchSize = 100
                st.executeQuery("SELECT $COLUMNS FROM media_files").use { r ->
                    var pending = 0
                    while (r.next()) {
                        for (i in 1..n) {
                            // The picture's bytes, not a BLOB locator of the other connection.
                            if (i == 4) ps.setBytes(i, r.getBytes(i)) else ps.setObject(i, r.getObject(i), r.metaData.getColumnType(i))
                        }
                        ps.addBatch()
                        if (++pending == 50) { ps.executeBatch(); pending = 0 }
                    }
                    if (pending > 0) ps.executeBatch()
                }
            }
        }
        m.commit()
        return linkedMapOf("media_files (media)" to m.count("media_files"))
    }
}
