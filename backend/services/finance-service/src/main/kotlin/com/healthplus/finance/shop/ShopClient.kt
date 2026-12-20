package com.healthplus.finance.shop

import com.healthplus.common.error.ApiException
import com.healthplus.finance.support.Caller
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

/** shops-service's internal API (not routed by the gateway): who may act on which shop, the audit log, finance events. */
@FeignClient(name = "shops-service", url = "\${healthplus.services.shops-service}")
interface ShopClient {
    @PostMapping("/internal/audit")
    fun audit(@RequestBody entry: AuditRecord)

    @PostMapping("/internal/finance-events")
    fun financeEvent(@RequestBody event: Map<String, Any?>)
}

/** promotion-service's internal API: the bills of ads and the Lowest service were paid. */
@FeignClient(name = "promotion-service", url = "\${healthplus.services.promotion-service}", primary = false)
interface PromotionClient {
    @PostMapping("/internal/finance-events")
    fun financeEvent(@RequestBody event: Map<String, Any?>)
}

data class AuditRecord(
    val actorId: Long?,
    val actorRoles: String,
    val action: String,
    val entityType: String,
    val entityId: String?,
    val detail: String?,
    val shopId: Long?,
    val eventId: String?,
)

/**
 * The shop an /api/shop call acts on, as the gateway resolved it with staff-service (X-Acting-* headers): the staff
 * member's shop, checked against their role, or the caller's own. [write] also refuses a suspended shop and changes
 * during maintenance.
 */
@Component
class ShopAccessResolver {
    fun read(caller: Caller): Long {
        caller.requireUser()
        return com.healthplus.kit.ActingShop.require().id
    }

    fun write(caller: Caller): Long {
        caller.requireUser()
        return com.healthplus.kit.ActingShop.require().requireWritable().id
    }
}
