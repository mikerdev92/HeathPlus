package com.healthplus.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Cached notice. Read state lives in [NoticeReadEntity] so a refresh never resets it. */
@Entity(tableName = "notices")
data class NoticeEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val body: String,
    val important: Boolean,
    val publishedAt: String,
)

@Entity(tableName = "notice_reads")
data class NoticeReadEntity(@PrimaryKey val noticeId: Long, val readAt: Long)

data class NoticeRow(
    val id: Long,
    val title: String,
    val body: String,
    val important: Boolean,
    val publishedAt: String,
    val isRead: Boolean,
)

@Dao
interface NoticeDao {
    /** Board order: important notices first, then newest first. Previous/Next follow this order. */
    @Query(
        """
        SELECT n.id, n.title, n.body, n.important, n.publishedAt, (r.noticeId IS NOT NULL) AS isRead
        FROM notices n LEFT JOIN notice_reads r ON r.noticeId = n.id
        ORDER BY n.important DESC, n.publishedAt DESC, n.id DESC
        """,
    )
    fun observeAll(): Flow<List<NoticeRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(items: List<NoticeEntity>)

    @Query("DELETE FROM notices WHERE id NOT IN (:keep)")
    suspend fun deleteOthers(keep: List<Long>)

    /** Replaces the cache with the server's current list (withdrawn notices disappear). */
    @Transaction
    suspend fun replaceAll(items: List<NoticeEntity>) {
        deleteOthers(items.map { it.id })
        upsert(items)
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markRead(read: NoticeReadEntity)
}
