package com.healthplus.shops.settings

import com.healthplus.common.error.ApiException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import java.io.Serializable
import java.time.Instant

/** The platform settings as admin-service keeps them. */
data class SettingsView(
    val defaultLocale: String = "zh-CN",
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String? = null,
    val lowStockThreshold: Int = 5,
    val productsPermittedDefault: Int = 500,
    val orderProcessHours: Int = 24,
    val updatedAt: Instant? = null,
    val updatedBy: Long? = null,
) : Serializable

@FeignClient(name = "admin-settings", url = "\${healthplus.services.admin-service}", primary = false)
interface SettingsClient {
    @GetMapping("/internal/settings")
    fun current(): SettingsView
}

/**
 * The platform settings, read from admin-service and kept for [cacheSeconds] (read on most shop requests). While
 * admin-service cannot answer, the last settings it gave are used; before it ever answered, the defaults (no
 * maintenance).
 */
@Service
class SettingsService(
    private val client: SettingsClient,
    @Value("\${healthplus.settings.cache-seconds:30}") private val cacheSeconds: Long,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Volatile private var known: SettingsView? = null
    @Volatile private var fetchedAt: Long = 0

    fun current(): SettingsView {
        val now = System.currentTimeMillis()
        known?.takeIf { now - fetchedAt < cacheSeconds * 1000 }?.let { return it }
        return try {
            client.current().also { known = it; fetchedAt = now }
        } catch (e: Exception) {
            log.warn("admin-service settings unavailable, using the last known: {}", e.message)
            known ?: SettingsView()
        }
    }

    /** Throws while the platform is in maintenance (shop changes only; reads keep working). */
    fun requireNotInMaintenance() {
        val s = current()
        if (s.maintenanceMode) throw ApiException(503, "MAINTENANCE", s.maintenanceMessage ?: "The platform is under maintenance. Please try again later.")
    }
}
