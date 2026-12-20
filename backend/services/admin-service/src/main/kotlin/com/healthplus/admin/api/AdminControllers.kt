package com.healthplus.admin.api

import com.healthplus.admin.audit.AuditBatch
import com.healthplus.admin.audit.AuditService
import com.healthplus.admin.audit.AuditView
import com.healthplus.admin.faq.FaqBody
import com.healthplus.admin.faq.FaqService
import com.healthplus.admin.faq.FaqView
import com.healthplus.admin.settings.AppConfigView
import com.healthplus.admin.settings.SettingsRequest
import com.healthplus.admin.settings.SettingsService
import com.healthplus.admin.settings.SettingsView
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.kit.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ResponseStatus

/** Admin panel: platform settings, the help centre's FAQ and the audit trail. ADMIN / OPERATOR only. */
@RestController
@RequestMapping("/api/admin")
@Validated
@Tag(name = "Administration", description = "Platform settings, FAQ, audit trail")
class AdminController(private val settings: SettingsService, private val faq: FaqService, private val audit: AuditService) {
    @GetMapping("/settings")
    fun settings(caller: Caller): ApiResponse<SettingsView> {
        caller.requireStaff()
        return ApiResponse.ok(settings.current())
    }

    @PutMapping("/settings")
    @Operation(summary = "Change platform settings (ADMIN only)")
    fun updateSettings(caller: Caller, @Valid @RequestBody req: SettingsRequest): ApiResponse<SettingsView> =
        ApiResponse.ok(settings.update(caller.requireAdmin(), req))

    @GetMapping("/faq")
    fun faq(caller: Caller): ApiResponse<List<FaqView>> {
        caller.requireStaff()
        return ApiResponse.ok(faq.all())
    }

    @PostMapping("/faq")
    @ResponseStatus(HttpStatus.CREATED)
    fun addFaq(caller: Caller, @Valid @RequestBody req: FaqBody): ApiResponse<FaqView> = ApiResponse.ok(faq.save(caller.requireStaff(), null, req))

    @PutMapping("/faq/{id}")
    fun editFaq(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: FaqBody): ApiResponse<FaqView> =
        ApiResponse.ok(faq.save(caller.requireStaff(), id, req))

    @DeleteMapping("/faq/{id}")
    fun deleteFaq(caller: Caller, @PathVariable id: Long): ApiResponse<Unit> {
        faq.delete(caller.requireAdmin(), id)
        return ApiResponse.ok(Unit)
    }

    @GetMapping("/audit")
    fun audit(
        caller: Caller, @RequestParam(required = false) actorId: Long?, @RequestParam(required = false) action: String?,
        @RequestParam(required = false) entityType: String?, @RequestParam(required = false) entityId: String?,
        @RequestParam(required = false) shopId: Long?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<AuditView>> {
        caller.requireStaff()
        return ApiResponse.ok(audit.page(actorId, action, entityType, entityId, shopId, from, to, page, size))
    }
}

/** The app's side: start-up configuration and the help centre (every signed-in user). */
@RestController
@RequestMapping("/api/shop")
@Tag(name = "Administration (app)", description = "App configuration and FAQ")
class AppController(private val settings: SettingsService, private val faq: FaqService) {
    @GetMapping("/config")
    @Operation(summary = "App start-up configuration: default language and maintenance banner")
    fun config(caller: Caller): ApiResponse<AppConfigView> {
        caller.requireUser()
        return ApiResponse.ok(settings.appConfig())
    }

    @GetMapping("/faq")
    fun faq(caller: Caller): ApiResponse<List<FaqView>> {
        caller.requireUser()
        return ApiResponse.ok(faq.all())
    }
}

/** Other services only (not routed by the gateway). */
@RestController
@RequestMapping("/internal")
class InternalController(private val settings: SettingsService, private val audit: AuditService) {
    /** The whole settings, for shops-service (it caches them). */
    @GetMapping("/settings")
    fun settings(): SettingsView = settings.current()

    /** For staff-service's shop access check (X-Maintenance). */
    @GetMapping("/settings/maintenance")
    fun maintenance(): Boolean = settings.current().maintenanceMode

    /** shops-service's outbox: the audit entries it recorded. Safe to send twice. */
    @PostMapping("/audit/entries")
    fun entries(@Valid @RequestBody batch: AuditBatch): Map<String, Int> = mapOf("written" to audit.receive(batch.entries))
}
