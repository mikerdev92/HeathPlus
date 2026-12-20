package com.healthplus.seeder

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shops.domain.ProductKind
import java.sql.Connection
import java.sql.Timestamp
import java.time.Instant

/**
 * Real products (brand, name, description, typical price in RMB) from `resources/catalog/catalog.json`.
 * Pictures were downloaded from Open Food / Beauty / Products Facts and Wikimedia Commons (see
 * `catalog/CREDITS.md`); [upload] stores them in shops-service's `media_files` (copied to media-service's by [MediaSeed]), and seeded products point at them.
 */
object Catalog {
    class Item(val kind: ProductKind, val brand: String, val name: String, val price: Int, val description: String, val image: String?) {
        val imageUrl: String? get() = image?.let { MEDIA_PATH + it }
    }

    private const val MEDIA_PATH = "/api/shop/media/"

    val items: List<Item> by lazy {
        val text = Catalog::class.java.getResourceAsStream("/catalog/catalog.json")!!.use { it.readBytes().toString(Charsets.UTF_8) }
        ObjectMapper().readTree(text).map { node: JsonNode ->
            val image = node.get("image")
            Item(
                ProductKind.valueOf(node.get("kind").asText()), node.get("brand").asText(), node.get("name").asText(),
                node.get("price").asInt(), node.get("description").asText(), if (image == null || image.isNull) null else image.asText(),
            )
        }
    }

    val byKind: Map<ProductKind, List<Item>> by lazy { items.groupBy { it.kind } }

    /** Uploads every catalog picture into media_files (replacing an earlier copy). Returns how many. */
    fun upload(c: Connection): Int {
        c.prepareStatement("DELETE FROM media_files WHERE media_key = ?").use { del ->
            c.prepareStatement(
                "INSERT INTO media_files (media_key, content_type, byte_size, content, uploaded_by, created_at) VALUES (?, 'image/jpeg', ?, ?, NULL, ?)",
            ).use { ins ->
                val now = Timestamp.from(Instant.now())
                items.mapNotNull { it.image }.distinct().forEach { key ->
                    val bytes = Catalog::class.java.getResourceAsStream("/catalog/images/$key")!!.use { it.readBytes() }
                    del.setString(1, key); del.executeUpdate()
                    ins.setString(1, key); ins.setInt(2, bytes.size); ins.setBytes(3, bytes); ins.setTimestamp(4, now); ins.executeUpdate()
                }
            }
        }
        c.commit()
        return items.count { it.image != null }
    }
}
