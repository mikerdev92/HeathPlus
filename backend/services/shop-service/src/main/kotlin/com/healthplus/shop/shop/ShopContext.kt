package com.healthplus.shop.shop

import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.BuiltinRole
import com.healthplus.shop.domain.Shop
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.ShopRole
import com.healthplus.shop.domain.ShopRoleRepository
import com.healthplus.shop.domain.ShopStatus
import com.healthplus.shop.staff.Permissions
import com.healthplus.shop.support.Caller
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.time.Clock
import java.time.Instant

/** The caller's shop, as every app endpoint needs it: id and whether it may change things. Cached per owner. */
data class ShopRef(val id: Long, val status: ShopStatus) : Serializable

@Service
class ShopContext(
    private val shops: ShopRepository,
    private val roles: ShopRoleRepository,
    private val users: UserClient,
    private val clock: Clock,
    private val settings: com.healthplus.shop.settings.SettingsService,
    /** This bean through its proxy, so [owned]'s cache applies when [of] calls it. */
    @org.springframework.context.annotation.Lazy private val self: ShopContext,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * The shop this call acts on: the one a staff member works for while on their role page (X-Shop-Id, checked by
     * StaffAccessInterceptor), otherwise the caller's own shop.
     */
    fun of(caller: Caller): ShopRef {
        val acting = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes()
            ?.getAttribute(com.healthplus.shop.staff.StaffAccessInterceptor.ACTING_SHOP, org.springframework.web.context.request.RequestAttributes.SCOPE_REQUEST)
        if (acting is ShopRef) return acting
        return self.owned(caller)
    }

    /**
     * The signed-in user's own shop. A user who has none yet gets one (named after their profile, fetched from
     * user-service over Feign), so a newly registered account opens on an empty dashboard instead of an error.
     */
    @Cacheable(cacheNames = [CACHE], key = "#caller.requireUser()")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun owned(caller: Caller): ShopRef {
        val userId = caller.requireUser()
        val shop = shops.findByOwnerUserId(userId) ?: provision(userId)
        if (shop.status == ShopStatus.CLOSED) throw ApiException(403, "SHOP_CLOSED", "This shop has been closed")
        return ShopRef(shop.id!!, shop.status)
    }

    /** For changes: a suspended shop can still read its data but not change it. */
    fun writable(caller: Caller): ShopRef = of(caller).also {
        if (it.status != ShopStatus.ACTIVE) throw ApiException(403, "SHOP_SUSPENDED", "This shop is suspended; changes are not allowed")
        settings.requireNotInMaintenance()
    }

    @CacheEvict(cacheNames = [CACHE], key = "#ownerUserId")
    fun evict(ownerUserId: Long) = Unit

    private fun provision(userId: Long): Shop {
        val profile = try {
            users.get(userId)
        } catch (e: Exception) {
            // user-service down: still give the user a shop; they can rename it later.
            log.warn("user-service unavailable while provisioning shop for user {}: {}", userId, e.message)
            null
        }
        val name = profile?.displayName?.takeIf { it.isNotBlank() } ?: "Shop $userId"
        val now = Instant.now(clock)
        val shop = shops.save(
            Shop(
                ownerUserId = userId, name = "$name's shop".take(100), ownerName = name.take(100),
                phone = profile?.mobile.orEmpty().ifEmpty { "-" }, address = "-", hours = "09:00-21:00",
                productsPermitted = settings.current().productsPermittedDefault, createdAt = now, updatedAt = now,
            ),
        )
        seedBuiltinRoles(shop.id!!)
        log.info("Provisioned shop {} for user {}", shop.id, userId)
        return shop
    }

    fun seedBuiltinRoles(shopId: Long) {
        roles.saveAll(BuiltinRole.values().map { ShopRole(shopId, it.roleNo, it, it.name, Permissions.defaultsFor(it).sorted().joinToString(",")) })
    }

    companion object {
        const val CACHE = "shopByOwner"
    }
}
