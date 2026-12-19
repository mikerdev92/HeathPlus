package com.healthplus.kit

import com.healthplus.common.api.PageResult
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort

/** Pages count from 1 in the API (the app and admin both show page numbers). Size is capped at 100. */
fun pageRequest(page: Int, size: Int, sort: Sort = Sort.unsorted()): PageRequest =
    PageRequest.of((page - 1).coerceAtLeast(0), size.coerceIn(1, MAX_PAGE_SIZE), sort)

fun <E, V> Page<E>.toResult(map: (E) -> V): PageResult<V> =
    PageResult(content.map(map), totalElements, number + 1, size)

/** Map from GROUP BY rows; missing keys count 0. */
fun <K> counts(keys: Iterable<K>, rows: List<KeyCount>, name: (K) -> String): Map<K, Long> {
    val byKey = rows.associate { it.key to it.count }
    return keys.associateWith { byKey[name(it)] ?: 0L }
}

/** Escapes LIKE wildcards in user input, so "%" and "_" are matched literally. */
fun likePattern(text: String): String =
    "%" + text.trim().lowercase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

const val MAX_PAGE_SIZE = 100

/** A GROUP BY row: key and count. */
interface KeyCount {
    val key: String?
    val count: Long
}
