package com.healthplus.shop.people

import com.healthplus.common.error.ApiException
import com.healthplus.common.validation.Patterns
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.ShopRoleRepository
import com.healthplus.shop.domain.StaffRepository
import com.healthplus.shop.staff.StaffMemberships
import javax.validation.Valid
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Pattern
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.CacheEvict
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/**
 * A user's place in a shop ("company"), for the admin Users page: the shop they own, or a shop whose staff list has
 * their Net ID as the username (that account then works for the shop; see [StaffMemberships]).
 */
data class UserShopLink(
    /** Set for an owner. */
    val userId: Long?,
    /** Set for a staff member (the staff username, lower-case). */
    val netId: String?,
    val shopId: Long,
    val shopName: String,
    val shopStatus: String,
    /** OWNER or STAFF. */
    val kind: String,
    /** Staff only: EMPLOYEE / DELIVERER, the role's name (and built-in role, if one) and the staff record's status. */
    val staffKind: String? = null,
    val roleName: String? = null,
    val staffStatus: String? = null,
    val builtinRole: String? = null,
)

/** Everyone in one shop: its owner and its staff usernames (= their accounts' Net IDs). */
data class ShopPeople(val shopId: Long, val ownerUserId: Long, val staffNetIds: List<String>)

@Service
class UserShops(
    private val shops: ShopRepository,
    private val staff: StaffRepository,
    private val roles: ShopRoleRepository,
) {
    @Transactional(readOnly = true)
    fun links(userIds: Collection<Long>, netIds: Collection<String>): List<UserShopLink> {
        if (userIds.size > MAX || netIds.size > MAX) throw ApiException.badRequest("VALIDATION_FAILED", "At most $MAX ids / netIds")
        val owned = if (userIds.isEmpty()) emptyList() else shops.findByOwnerUserIdIn(userIds).map {
            UserShopLink(it.ownerUserId, null, it.id!!, it.name, it.status.name, "OWNER")
        }
        val names = netIds.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val members = if (names.isEmpty()) emptyList() else staff.findByUsernamesIgnoreCase(names).mapNotNull { s ->
            val shop = shops.findById(s.shopId).orElse(null) ?: return@mapNotNull null
            val role = roles.findByShopIdAndRoleNo(s.shopId, s.roleNo)
            UserShopLink(null, s.username.lowercase(), shop.id!!, shop.name, shop.status.name, "STAFF",
                s.kind.name, role?.name, s.status.name, role?.builtin?.name)
        }
        return owned + members
    }

    @Transactional(readOnly = true)
    fun people(shopId: Long): ShopPeople {
        val shop = shops.findById(shopId).orElseThrow { ApiException.notFound("Shop") }
        return ShopPeople(shopId, shop.ownerUserId, staff.findByShopId(shopId).map { it.username.lowercase() }.distinct())
    }

    companion object {
        const val MAX = 500
    }
}

data class StaffNetIdChange(
    @field:NotNull val userId: Long?,
    @field:NotBlank @field:Pattern(regexp = Patterns.NET_ID) val from: String,
    @field:NotBlank @field:Pattern(regexp = Patterns.NET_ID) val to: String,
)

/** Internal (user-service → shop-service; not routed by the gateway). */
@RestController
class InternalStaffController(private val staff: StaffRepository) {

    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * An admin changed a user's Net ID: staff records with the old one as username follow it, so the account keeps
     * its shop roles. Repeating the call is harmless. 409 when a staff record already uses the new Net ID.
     */
    @PutMapping("/internal/staff/net-id")
    @Transactional
    @CacheEvict(cacheNames = [StaffMemberships.CACHE], allEntries = true)
    fun changeNetId(@Valid @RequestBody req: StaffNetIdChange) {
        val to = req.to.lowercase()
        if (to == req.from.lowercase()) return
        if (staff.existsByUsernameIgnoreCase(to)) throw ApiException.conflict("NET_ID_TAKEN", "A shop staff record already uses this Net ID")
        val records = staff.findByUsernameIgnoreCase(req.from)
        records.forEach { it.username = to }
        staff.saveAll(records)
        staff.flush()
        if (records.isNotEmpty()) log.info("Net ID change of user {}: {} staff record(s) renamed", req.userId, records.size)
    }
}
