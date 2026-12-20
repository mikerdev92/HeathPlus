package com.healthplus.shops.staff

import com.fasterxml.jackson.databind.JsonNode
import com.healthplus.common.error.ApiException
import com.healthplus.kit.ActingShop
import com.healthplus.shops.domain.ShopRepository
import org.slf4j.LoggerFactory
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import java.io.Serializable
import java.math.BigDecimal
import java.time.Instant

/*
 * Shop staff live in staff-service (port 8086). The gateway asks it about every /api/shop call and passes the answer
 * on as X-Acting-* headers (see com.healthplus.kit.ActingShop); this package only reads that answer and looks up the
 * few staff facts shops-service still shows (deliverers on orders, who made a change).
 */

/** A shop the user works for, with their role's permissions (staff-service's MembershipView). */
data class MembershipView(
    val shopId: Long,
    val shopName: String,
    val shopStatus: String,
    val staffId: Long,
    val kind: String,
    val roleId: Long,
    val roleName: String,
    val builtIn: String?,
    val permissions: List<String>,
) : Serializable

/** A staff record as staff-service gives it. */
data class StaffDto(
    val id: Long,
    val kind: String,
    val name: String,
    val username: String,
    val roleId: Long,
    val status: String,
    val phones: List<String> = emptyList(),
    val deliveries: Int = 0,
    val score: BigDecimal = BigDecimal.ZERO,
    val lastJoinedAt: Instant? = null,
    val affiliation: String? = null,
) : Serializable {
    val isActiveDeliverer: Boolean get() = kind == "DELIVERER" && status != "DISABLED"
}

data class StaffLinkDto(
    val staffId: Long, val shopId: Long, val username: String, val name: String, val kind: String, val status: String,
    val roleId: Long? = null, val roleName: String? = null, val builtIn: String? = null,
)

data class ActorNameDto(val name: String?)

data class ApplyChangeDto(
    val shopId: Long, val kind: String, val entityId: Long?, val payload: JsonNode?, val actorId: Long?, val actorRoles: String?,
)

/** staff-service's internal API (not routed by the gateway). */
@FeignClient(name = "staff-service", url = "\${healthplus.services.staff-service}", primary = false)
interface StaffClient {
    @GetMapping("/internal/memberships")
    fun memberships(@RequestParam userId: Long): List<MembershipView>

    @GetMapping("/internal/staff/{id}")
    fun member(@PathVariable id: Long, @RequestParam shopId: Long): StaffDto

    @GetMapping("/internal/staff")
    fun ofShop(@RequestParam shopId: Long, @RequestParam(required = false) kind: String?, @RequestParam all: Boolean = false): List<StaffDto>

    @GetMapping("/internal/staff/by-usernames")
    fun byUsernames(@RequestParam usernames: List<String>): List<StaffLinkDto>

    /** How many staff records the given shops have (all shops when [shopIds] is null). */
    @PostMapping("/internal/staff/count")
    fun count(@RequestBody shopIds: List<Long>?): Long

    @GetMapping("/internal/actor-name")
    fun actorName(@RequestParam userId: Long, @RequestParam shopId: Long): ActorNameDto

    @PostMapping("/internal/changes/actions/apply")
    fun applyChange(@RequestBody req: ApplyChangeDto): JsonNode?

    @PostMapping("/internal/shops/{shopId}/changed")
    fun shopChanged(@PathVariable shopId: Long)

    /** Shop roles of a shop (for the admin Users page): roleNo → name / built-in. */
    @GetMapping("/internal/roles")
    fun roles(@RequestParam shopId: Long): List<RoleDto>
}

data class RoleDto(val id: Long, val name: String, val builtIn: String?) : Serializable

/** The staff facts shops-service needs, from staff-service. */
@Component
class StaffDirectory(private val client: StaffClient) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** The user's shop roles ("To my role page"); 503 when staff-service cannot be reached. */
    fun memberships(userId: Long): List<MembershipView> = call { client.memberships(userId) }

    /** The shop's deliverer [id] who can take orders, or 400 UNKNOWN_DELIVERER. */
    fun deliverer(shopId: Long, id: Long): StaffDto {
        val s = try {
            client.member(id, shopId)
        } catch (e: ApiException) {
            if (e.status == 404) null else throw e
        } catch (e: Exception) {
            throw unavailable()
        }
        return s?.takeIf { it.isActiveDeliverer } ?: throw ApiException.badRequest("UNKNOWN_DELIVERER", "Pick one of the shop's deliverers")
    }

    /** The shop's deliverers that can take orders. */
    fun deliverers(shopId: Long): List<StaffDto> = call { client.ofShop(shopId, "DELIVERER") }

    fun byUsernames(usernames: Collection<String>): List<StaffLinkDto> =
        if (usernames.isEmpty()) emptyList() else call { client.byUsernames(usernames.toList()) }

    fun ofShop(shopId: Long): List<StaffDto> = call { client.ofShop(shopId, null, true) }

    fun roles(shopId: Long): List<RoleDto> = call { client.roles(shopId) }

    fun count(shopIds: List<Long>?): Long = if (shopIds != null && shopIds.isEmpty()) 0 else call { client.count(shopIds) }

    /** Best effort: staff-service forgets its copy of the shop (name, status) at once instead of within a minute. */
    fun shopChanged(shopId: Long) {
        try {
            client.shopChanged(shopId)
        } catch (e: Exception) {
            log.debug("staff-service not told about shop {}: {}", shopId, e.message)
        }
    }

    /** [shopChanged] once the current transaction has committed (so staff-service reads the new values). */
    fun shopChangedAfterCommit(shopId: Long) {
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) return shopChanged(shopId)
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
            object : org.springframework.transaction.support.TransactionSynchronization {
                override fun afterCommit() = shopChanged(shopId)
            },
        )
    }

    fun applyChange(req: ApplyChangeDto): JsonNode? = call { client.applyChange(req) }

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw unavailable()
    }

    private fun unavailable() = ApiException(503, "STAFF_SERVICE_UNAVAILABLE", "Staff information is not available right now; try again")
}

/**
 * Finer checks inside one endpoint (a save that touches several areas, an action whose permission depends on the
 * order's state): the calling staff member's permissions as the gateway passed them, or null for the owner (who may
 * do everything).
 */
object ActingPermissions {
    fun current(): Set<String>? = ActingShop.permissions()

    /** Whether the caller holds any of [names] (the owner always does). */
    fun has(vararg names: String): Boolean = current()?.let { p -> names.any { it in p } } ?: true

    /** 403 PERMISSION_DENIED unless the caller holds one of [names]. */
    fun require(vararg names: String) {
        if (!has(*names)) throw ApiException(403, "PERMISSION_DENIED", "Your role does not allow this")
    }
}

/**
 * The name to show for [userId] acting on shop [shopId]: the owner's name, or the staff member's name in that shop
 * (asked of staff-service). Null when neither or when a service cannot be reached; never throws.
 */
@Component
class ActorNames(private val shops: ShopRepository, private val client: StaffClient) {
    fun of(userId: Long?, shopId: Long?): String? {
        if (userId == null || shopId == null) return null
        return try {
            val shop = shops.findById(shopId).orElse(null) ?: return null
            if (shop.ownerUserId == userId) return shop.ownerName
            if (ActingShop.current()?.id != shopId) return null
            client.actorName(userId, shopId).name
        } catch (e: Exception) {
            null
        }
    }
}
