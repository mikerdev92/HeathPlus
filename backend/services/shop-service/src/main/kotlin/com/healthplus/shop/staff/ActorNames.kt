package com.healthplus.shop.staff

import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.StaffRepository
import org.springframework.stereotype.Component

/**
 * The name to show for [userId] acting on shop [shopId]: the owner's name, or the staff member's name in that shop.
 * Null when neither (a buyer, the platform) or when user-service cannot be reached; never throws.
 */
@Component
class ActorNames(
    private val shops: ShopRepository,
    private val staff: StaffRepository,
    private val memberships: StaffMemberships,
) {
    fun of(userId: Long?, shopId: Long?): String? {
        if (userId == null || shopId == null) return null
        return try {
            val shop = shops.findById(shopId).orElse(null) ?: return null
            if (shop.ownerUserId == userId) return shop.ownerName
            val m = memberships.of(userId).firstOrNull { it.shopId == shopId } ?: return null
            staff.findById(m.staffId).map { it.name }.orElse(null)
        } catch (e: Exception) {
            null
        }
    }
}
