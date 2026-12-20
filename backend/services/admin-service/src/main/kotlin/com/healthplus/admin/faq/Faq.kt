package com.healthplus.admin.faq

import com.healthplus.admin.audit.AuditService
import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.time.Clock
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.Table
import javax.persistence.Version
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

enum class FaqType { ORDERS, DELIVERY, PRODUCTS, STORAGE, PAYMENTS, ADVERTISING, EMPLOYEES, SUGGESTIONS, ACCOUNT }

/** The app page a question's "Go there" button opens. */
enum class FaqLink {
    ORDERS, NEW_PRODUCT, PRODUCTS, UNDER_REVIEW, LOWEST_PRICE, TRASH, DELIVERY_METHOD, DELIVERY_REGION, WALLET, BILLS,
    AD_CLASSIFICATION, EMPLOYEES, SUGGESTIONS, MANAGEMENT_INFO, SETTINGS,
}

@Entity
@Table(name = "faq_items")
class FaqItem(
    @Enumerated(EnumType.STRING) @Column(name = "faq_type") var type: FaqType,
    var question: String,
    var answer: String,
    @Enumerated(EnumType.STRING) var link: FaqLink,
    var position: Int = 0,
    @Column(name = "updated_at") var updatedAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

interface FaqRepository : JpaRepository<FaqItem, Long> {
    @Query("select f from FaqItem f order by f.type, f.position, f.id")
    fun allOrdered(): List<FaqItem>
}

data class FaqView(val id: Long, val type: FaqType, val question: String, val answer: String, val link: FaqLink, val position: Int = 0) : Serializable

data class FaqBody(
    @field:NotNull val type: FaqType?,
    @field:NotBlank @field:Size(max = 300) val question: String = "",
    @field:NotBlank @field:Size(max = 2000) val answer: String = "",
    @field:NotNull val link: FaqLink?,
    @field:Min(0) @field:Max(9999) val position: Int = 0,
)

/** Help centre questions; the same for every shop, cached and edited by the platform. */
@Service
class FaqService(private val faq: FaqRepository, private val audit: AuditService, private val clock: Clock) {
    @Cacheable(cacheNames = [CACHE], key = "'all'")
    @Transactional(readOnly = true)
    fun all(): List<FaqView> = faq.allOrdered().map { it.view() }

    @CacheEvict(cacheNames = [CACHE], allEntries = true)
    @Transactional
    fun save(caller: Caller, id: Long?, b: FaqBody): FaqView {
        val now = Instant.now(clock)
        val item = if (id == null) faq.save(FaqItem(b.type!!, b.question.trim(), b.answer.trim(), b.link!!, b.position, now))
        else faq.findById(id).orElseThrow { ApiException.notFound("FAQ item") }.apply {
            type = b.type!!; question = b.question.trim(); answer = b.answer.trim(); link = b.link!!; position = b.position; updatedAt = now
        }
        faq.flush()
        audit.record(caller, "FAQ_SAVE", "FaqItem", item.id, item.question.take(100))
        return item.view()
    }

    @CacheEvict(cacheNames = [CACHE], allEntries = true)
    @Transactional
    fun delete(caller: Caller, id: Long) {
        val item = faq.findById(id).orElseThrow { ApiException.notFound("FAQ item") }
        faq.delete(item)
        audit.record(caller, "FAQ_DELETE", "FaqItem", id, item.question.take(100))
    }

    companion object {
        const val CACHE = "faq"
    }
}

private fun FaqItem.view() = FaqView(id!!, type, question, answer, link, position)
