package com.healthplus.shop.settings

import com.healthplus.common.error.ApiException
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.time.Clock
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Id
import javax.persistence.Table
import javax.persistence.Version
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.NotNull
import javax.validation.constraints.Pattern
import javax.validation.constraints.Size

@Entity
@Table(name = "platform_settings")
class PlatformSettings(
    @Id val id: Int = 1,
    @Column(name = "default_locale") var defaultLocale: String = "zh-CN",
    @Column(name = "maintenance_mode") var maintenanceMode: Boolean = false,
    @Column(name = "maintenance_message") var maintenanceMessage: String? = null,
    @Column(name = "low_stock_threshold") var lowStockThreshold: Int = 5,
    @Column(name = "products_permitted_default") var productsPermittedDefault: Int = 500,
    /** Hours an order may stay unaccepted before it is overdue and stops its shop. */
    @Column(name = "order_process_hours") var orderProcessHours: Int = 24,
    @Column(name = "updated_at") var updatedAt: Instant = Instant.now(),
    @Column(name = "updated_by") var updatedBy: Long? = null,
    @Version var version: Long = 0,
)

interface PlatformSettingsRepository : JpaRepository<PlatformSettings, Int>

data class SettingsView(
    val defaultLocale: String,
    val maintenanceMode: Boolean,
    val maintenanceMessage: String?,
    val lowStockThreshold: Int,
    val productsPermittedDefault: Int,
    val orderProcessHours: Int,
    val updatedAt: Instant,
    val updatedBy: Long?,
) : Serializable

/** What the app needs at start: language default and whether the platform is in maintenance. */
data class AppConfigView(val defaultLocale: String, val maintenanceMode: Boolean, val maintenanceMessage: String?) : Serializable

data class SettingsRequest(
    @field:NotNull @field:Pattern(regexp = "en|zh-CN") val defaultLocale: String?,
    @field:NotNull val maintenanceMode: Boolean?,
    @field:Size(max = 300) val maintenanceMessage: String? = null,
    @field:NotNull @field:Min(0) @field:Max(10000) val lowStockThreshold: Int?,
    @field:NotNull @field:Min(0) @field:Max(100000) val productsPermittedDefault: Int?,
    /** Optional so older clients keep working; null keeps the current value. */
    @field:Min(1) @field:Max(720) val orderProcessHours: Int? = null,
)

@Service
class SettingsService(
    private val repository: PlatformSettingsRepository,
    private val audit: Auditor,
    private val clock: Clock,
) {
    /** Read on most shop requests, so cached (evicted on save; ~60 s TTL across instances). */
    @Cacheable(cacheNames = [CACHE], key = "'current'")
    @Transactional(readOnly = true)
    fun current(): SettingsView = load().view()

    fun appConfig(): AppConfigView = current().let { AppConfigView(it.defaultLocale, it.maintenanceMode, it.maintenanceMessage) }

    @CacheEvict(cacheNames = [CACHE], allEntries = true)
    @Transactional
    fun update(caller: Caller, req: SettingsRequest): SettingsView {
        val s = load()
        s.defaultLocale = req.defaultLocale!!
        s.maintenanceMode = req.maintenanceMode!!
        s.maintenanceMessage = req.maintenanceMessage?.trim()?.ifEmpty { null }
        s.lowStockThreshold = req.lowStockThreshold!!
        s.productsPermittedDefault = req.productsPermittedDefault!!
        req.orderProcessHours?.let { s.orderProcessHours = it }
        s.updatedAt = Instant.now(clock)
        s.updatedBy = caller.userId
        audit.record(caller, "SETTINGS_UPDATE", "Settings", 1, null, "maintenance=${s.maintenanceMode}, lowStock=${s.lowStockThreshold}, orderHours=${s.orderProcessHours}")
        return s.view()
    }

    /** Throws while the platform is in maintenance (shop changes only; reads keep working). */
    fun requireNotInMaintenance() {
        val s = current()
        if (s.maintenanceMode) throw ApiException(503, "MAINTENANCE", s.maintenanceMessage ?: "The platform is under maintenance. Please try again later.")
    }

    private fun load(): PlatformSettings = repository.findById(1).orElseGet { repository.save(PlatformSettings()) }

    private fun PlatformSettings.view() =
        SettingsView(defaultLocale, maintenanceMode, maintenanceMessage, lowStockThreshold, productsPermittedDefault, orderProcessHours, updatedAt, updatedBy)

    companion object {
        const val CACHE = "platformSettings"
    }
}
