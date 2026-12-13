package com.healthplus.app.data.local

import androidx.room.Entity

/** Cached translation, so repeated content is translated offline and without a network round trip. */
@Entity(tableName = "translations", primaryKeys = ["source", "targetLang"])
data class TranslationEntity(
    val source: String,
    val targetLang: String,
    val translated: String,
    val updatedAt: Long,
)
