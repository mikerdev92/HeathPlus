package com.healthplus.staff.access

import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.kit.access.Permissions
import com.healthplus.kit.access.StaffRules
import com.healthplus.staff.clients.ShopClient
import com.healthplus.staff.clients.ShopInfo
import com.healthplus.staff.clients.UserClient
import com.healthplus.kit.access.BuiltinRole
import com.healthplus.staff.domain.ShopRole
import com.healthplus.staff.domain.ShopRoleRepository
import com.healthplus.staff.domain.StaffKind
import com.healthplus.staff.domain.StaffRepository
import com.healthplus.staff.domain.StaffStatus
import org.springframework.cache.annotation.Cacheable
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable

/*
 * Shop staff in the app. Every app account is a Normal user (the store); a shop's employee or deliverer is the
 * account whose Net ID is the staff member's username (Net IDs are unique). Such a user sees "To my role page" and,
 * while on that side, the app sends X-Shop-Id: the shop's pages then answer for that shop, limited to what the
 * staff member's role permits (StaffRules). Without the header the call acts on the caller's own shop.
 *
 * The gateway asks [ShopAccessService] about every /api/shop call and passes the answer on as X-Acting-* headers,
 * so every service sees the same decision.
 */

/** A shop the user works for, with their role's permissions (what the app shows and allows). */
data class MembershipView(
    val shopId: Long,
    val shopName: String,
    val shopStatus: String,
    val staffId: Long,
    val kind: StaffKind,
    val roleId: Long,
    val roleName: String,
    val builtIn: BuiltinRole?,
    val permissions: List<String>,
) : Serializable

/** What the gateway passes on: the shop, its status, the staff member's permissions (null = owner) and maintenance. */
data class ShopAccessView(val shopId: Long, val status: String, val permissions: List<String>?, val maintenance: Boolean)

@Service
class StaffMemberships(
    private val staff: StaffRepository,
    private val roles: ShopRoles,
    private val shops: ShopLookup,
    private val users: UserClient,
) {
    /** Memberships of [userId] the shop has not switched off (at most one today: staff usernames are unique). Cached; staff changes evict. */
    // Not @Transactional: a failure here (user-service down) must not mark the caller's transaction rollback-only.
    @Cacheable(cacheNames = [CACHE], key = "#userId")
    fun of(userId: Long): ArrayList<MembershipView> {
        val netId = try {
            users.get(userId).netId
        } catch (e: Exception) {
            throw ApiException(503, "USER_SERVICE_UNAVAILABLE", "Cannot check your shop role right now; try again")
        }
        if (netId.isNullOrBlank()) return ArrayList()
        val out = ArrayList<MembershipView>()
        staff.findByUsernameIgnoreCase(netId).filter { it.status != StaffStatus.DISABLED }.forEach { s ->
            val shop = shops.find(s.shopId) ?: return@forEach
            if (shop.status == "CLOSED") return@forEach
            val role = roles.of(s.shopId).firstOrNull { it.roleNo == s.roleNo } ?: return@forEach
            out += MembershipView(shop.id, shop.name, shop.status, s.id!!, s.kind, role.roleNo, role.name, role.builtin, role.permissionSet.sorted())
        }
        return out
    }

    companion object {
        const val CACHE = "staffMemberships"
    }
}

/** Shops, from shops-service (cached briefly: names and statuses change rarely, and changes evict). */
@Service
class ShopLookup(private val shops: ShopClient, private val admin: com.healthplus.staff.clients.AdminClient) {
    @Cacheable(cacheNames = [CACHE], key = "#id", unless = "#result == null")
    fun find(id: Long): ShopInfo? = try {
        shops.shop(id)
    } catch (e: ApiException) {
        if (e.status == 404) null else throw e
    } catch (e: Exception) {
        throw ApiException(503, "SHOP_SERVICE_UNAVAILABLE", "Cannot check the shop right now; try again")
    }

    /** The caller's own shop (shops-service opens one for a new user). */
    @Cacheable(cacheNames = [OWNED], key = "#userId")
    fun owned(userId: Long): ShopInfo = call { shops.owned(userId) }

    /** From admin-service; while it cannot answer, the platform counts as not in maintenance. */
    fun maintenance(): Boolean = try {
        admin.maintenance()
    } catch (e: Exception) {
        false
    }

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw ApiException(503, "SHOP_SERVICE_UNAVAILABLE", "Cannot check the shop right now; try again")
    }

    companion object {
        const val CACHE = "shopInfo"
        const val OWNED = "shopByOwner"
    }
}

/** A shop's roles; the built-in ones are created the first time a shop's roles are needed. */
@Service
class ShopRoles(private val roles: ShopRoleRepository, @Lazy private val self: ShopRoles) {
    fun of(shopId: Long): List<ShopRole> = roles.findByShopIdOrderByRoleNo(shopId).ifEmpty {
        self.seedBuiltins(shopId)
        roles.findByShopIdOrderByRoleNo(shopId)
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun seedBuiltins(shopId: Long) {
        if (roles.existsByShopId(shopId)) return
        try {
            roles.saveAllAndFlush(BuiltinRole.values().map { ShopRole(shopId, it.roleNo, it, it.name, Permissions.defaultsFor(it).sorted().joinToString(",")) })
        } catch (e: org.springframework.dao.DataIntegrityViolationException) {
            // Another request created them at the same moment.
        }
    }
}

/**
 * Which shop an /api/shop call acts on, and whether the caller may make it: the staff member's shop ([shopId], the
 * app's X-Shop-Id, limited by [StaffRules] for [method] [path], the path under /api/shop) or the caller's own shop.
 */
@Service
class ShopAccessService(private val memberships: StaffMemberships, private val shops: ShopLookup) {
    fun resolve(userId: Long, shopId: Long?, method: String, path: String): ShopAccessView {
        val maintenance = shops.maintenance()
        if (shopId == null) {
            val own = shops.owned(userId)
            return ShopAccessView(own.id, own.status, null, maintenance)
        }
        shops.find(shopId)?.takeIf { it.ownerUserId == userId }?.let { own ->
            if (own.status == "CLOSED") throw ApiException(403, "SHOP_CLOSED", "This shop has been closed")
            return ShopAccessView(own.id, own.status, null, maintenance)
        }
        val member = memberships.of(userId).firstOrNull { it.shopId == shopId }
            ?: throw ApiException(403, "NOT_STAFF", "You do not work for this shop")
        if (!StaffRules.allows(method, path, member.permissions)) throw ApiException(403, "PERMISSION_DENIED", "Your role does not allow this")
        return ShopAccessView(member.shopId, member.shopStatus, member.permissions, maintenance)
    }
}

/**
 * The name to show for [userId] acting on shop [shopId]: the owner's name, or the staff member's name in that shop.
 * Null when neither (a buyer, the platform) or when a service cannot be reached; never throws.
 */
@Service
class ActorNames(private val shops: ShopLookup, private val staff: StaffRepository, private val memberships: StaffMemberships) {
    fun of(userId: Long?, shopId: Long?): String? {
        if (userId == null || shopId == null) return null
        return try {
            val shop = shops.find(shopId) ?: return null
            if (shop.ownerUserId == userId) return shop.ownerName
            val m = memberships.of(userId).firstOrNull { it.shopId == shopId } ?: return null
            staff.findById(m.staffId).map { it.name }.orElse(null)
        } catch (e: Exception) {
            null
        }
    }
}

/** The caller's shop for staff-service's own /api/shop endpoints, as the gateway resolved it. */
fun Caller.actingShop(): com.healthplus.kit.ActingShop = com.healthplus.kit.ActingShop.require()
