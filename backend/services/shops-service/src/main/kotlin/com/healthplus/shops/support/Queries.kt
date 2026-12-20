package com.healthplus.shops.support

import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Component
import javax.persistence.EntityManager
import javax.persistence.criteria.CriteriaBuilder
import javax.persistence.criteria.CriteriaQuery
import javax.persistence.criteria.Expression
import javax.persistence.criteria.Order
import javax.persistence.criteria.Predicate
import javax.persistence.criteria.Root

/** Builds WHERE predicates for one entity; every value is bound as a parameter (no SQL built from input). */
typealias Where<T> = (root: Root<T>, query: CriteriaQuery<*>, cb: CriteriaBuilder) -> List<Predicate>

/**
 * One ORDER BY term. [nullsLast] puts NULLs last whatever the direction (Oracle's default puts them first on DESC).
 * [fallback]: order by COALESCE(attribute, fallback).
 */
data class SortBy(val attribute: String, val ascending: Boolean, val nullsLast: Boolean = false, val fallback: String? = null)

/**
 * Paged and grouped queries through the Criteria API. Spring Data's Specification sorting ignores NULLS LAST and has
 * no GROUP BY, which the app's sort orders and tab counts need.
 */
@Component
class Queries(private val em: EntityManager) {

    fun <T> page(type: Class<T>, where: Where<T>, sort: List<SortBy>, pageable: Pageable): Page<T> {
        val cb = em.criteriaBuilder
        val q = cb.createQuery(type)
        val root = q.from(type)
        q.select(root).where(*where(root, q, cb).toTypedArray())
        q.orderBy(sort.flatMap { orders(cb, root, it) })
        val items = em.createQuery(q).setFirstResult(pageable.offset.toInt()).setMaxResults(pageable.pageSize).resultList
        val total = if (items.size < pageable.pageSize && pageable.offset == 0L) items.size.toLong() else count(type, where)
        return PageImpl(items, pageable, total)
    }

    fun <T> count(type: Class<T>, where: Where<T>): Long {
        val cb = em.criteriaBuilder
        val q = cb.createQuery(Long::class.javaObjectType)
        val root = q.from(type)
        q.select(cb.count(root)).where(*where(root, q, cb).toTypedArray())
        return em.createQuery(q).singleResult
    }

    /** COUNT(*) GROUP BY [attribute] under [where]; keys are the attribute values (enums as their name). */
    fun <T> countBy(type: Class<T>, attribute: String, where: Where<T>): Map<String, Long> {
        val cb = em.criteriaBuilder
        val q = cb.createTupleQuery()
        val root = q.from(type)
        val key = root.get<Any>(attribute)
        q.multiselect(key, cb.count(root)).where(*where(root, q, cb).toTypedArray()).groupBy(key)
        return em.createQuery(q).resultList.associate { (it.get(0)?.let { k -> (k as? Enum<*>)?.name ?: k.toString() } ?: "") to (it.get(1) as Long) }
    }

    private fun <T> orders(cb: CriteriaBuilder, root: Root<T>, s: SortBy): List<Order> {
        val path: Expression<Any> = s.fallback?.let { cb.coalesce(root.get<Any>(s.attribute), root.get<Any>(it)) } ?: root.get(s.attribute)
        val main = if (s.ascending) cb.asc(path) else cb.desc(path)
        if (!s.nullsLast) return listOf(main)
        val nullFirstFlag: Expression<Int> = cb.selectCase<Int>().`when`(cb.isNull(path), 1).otherwise(0)
        return listOf(cb.asc(nullFirstFlag), main)
    }
}

/** LIKE over several attributes, case-insensitive, wildcards in [text] escaped. */
fun <T> CriteriaBuilder.containsAny(root: Root<T>, text: String, vararg attributes: String): Predicate {
    val pattern = likePattern(text)
    return or(*attributes.map { like(lower(root.get(it)), pattern, '\\') }.toTypedArray())
}
