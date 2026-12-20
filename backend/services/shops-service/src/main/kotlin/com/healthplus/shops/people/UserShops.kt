package com.healthplus.shops.people

import com.healthplus.common.error.ApiException
import com.healthplus.shops.domain.ShopRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * A user's place in a shop ("company"), for the admin Users page: the shop they own, or a shop whose staff list has
 * their Net ID as the username (that account then works for the shop; staff live in staff-service).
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
    private val staff: com.healthplus.shops.staff.StaffDirectory,
) {
    @Transactional(readOnly = true)
    fun links(userIds: Collection<Long>, netIds: Collection<String>): List<UserShopLink> {
        if (userIds.size > MAX || netIds.size > MAX) throw ApiException.badRequest("VALIDATION_FAILED", "At most $MAX ids / netIds")
        val owned = if (userIds.isEmpty()) emptyList() else shops.findByOwnerUserIdIn(userIds).map {
            UserShopLink(it.ownerUserId, null, it.id!!, it.name, it.status.name, "OWNER")
        }
        val names = netIds.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val members = staff.byUsernames(names).mapNotNull { s ->
            val shop = shops.findById(s.shopId).orElse(null) ?: return@mapNotNull null
            UserShopLink(null, s.username.lowercase(), shop.id!!, shop.name, shop.status.name, "STAFF", s.kind, s.roleName, s.status, s.builtIn)
        }
        return owned + members
    }

    @Transactional(readOnly = true)
    fun people(shopId: Long): ShopPeople {
        val shop = shops.findById(shopId).orElseThrow { ApiException.notFound("Shop") }
        return ShopPeople(shopId, shop.ownerUserId, staff.ofShop(shopId).map { it.username.lowercase() }.distinct())
    }

    companion object {
        const val MAX = 500
    }
}

