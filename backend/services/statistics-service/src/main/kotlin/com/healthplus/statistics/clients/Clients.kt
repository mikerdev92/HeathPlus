package com.healthplus.statistics.clients

import com.healthplus.common.error.ApiException
import org.slf4j.LoggerFactory
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import java.io.Serializable
import java.time.Instant

// The services statistics-service asks live (not routed by the gateway): who works in a shop, how many people use
// the app, and what waits for the Administration Department.

data class StaffDto(
    val id: Long,
    val kind: String,
    val name: String,
    val phones: List<String> = emptyList(),
    val affiliation: String? = null,
) : Serializable

@FeignClient(name = "staff-service", url = "\${healthplus.services.staff-service}", primary = false)
interface StaffClient {
    @GetMapping("/internal/staff")
    fun ofShop(@RequestParam shopId: Long, @RequestParam(required = false) kind: String?, @RequestParam all: Boolean = false): List<StaffDto>

    /** How many staff records the given shops have (all shops when [shopIds] is null). */
    @PostMapping("/internal/staff/count")
    fun count(@RequestBody shopIds: List<Long>?): Long
}

data class UserStatsDto(val total: Long, val active: Long, val inactive: Long, val newInPeriod: Long)

@FeignClient(name = "user-service", url = "\${healthplus.services.user-service}", primary = false)
interface UserClient {
    @GetMapping("/internal/user-stats")
    fun stats(@RequestParam from: Instant, @RequestParam to: Instant): UserStatsDto
}

/** Suggestion Box messages and shop change requests waiting for review. */
data class PendingCounts(val messages: Long, val changes: Long)

@FeignClient(name = "shops-service", url = "\${healthplus.services.shops-service}", primary = false)
interface ShopClient {
    /** One shop's, or all shops' when [shopId] is null. */
    @GetMapping("/internal/admin/pending")
    fun pending(@RequestParam(required = false) shopId: Long?): PendingCounts
}

@Component
class Staff(private val client: StaffClient) {
    /** Everyone of the shop, disabled ones included (their past work still counts). */
    fun ofShop(shopId: Long): List<StaffDto> = try {
        client.ofShop(shopId, null, true)
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw ApiException(503, "STAFF_SERVICE_UNAVAILABLE", "Staff cannot be read right now; try again")
    }

    fun count(shopIds: List<Long>?): Long = if (shopIds != null && shopIds.isEmpty()) 0 else client.count(shopIds)
}

@Component
class Users(private val client: UserClient) {
    fun stats(from: Instant, to: Instant): UserStatsDto = client.stats(from, to)
}

@Component
class Shops(private val client: ShopClient) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Null while shops-service cannot answer. */
    fun pending(shopId: Long?): PendingCounts? = try {
        client.pending(shopId)
    } catch (e: Exception) {
        log.debug("shops-service pending counts unavailable", e)
        null
    }
}
