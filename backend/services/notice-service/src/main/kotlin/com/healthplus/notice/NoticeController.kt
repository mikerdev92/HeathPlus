package com.healthplus.notice

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.common.web.Headers
import javax.validation.Valid
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Clock

@RestController
class NoticeController(private val notices: NoticeService) {

    /** Signed-in app users (the gateway checks the JWT). */
    @GetMapping("/api/notices")
    fun published(): ApiResponse<List<NoticeView>> = ApiResponse.ok(notices.published())

    // ---- Admin (gateway already requires ADMIN/OPERATOR for /api/admin/**; checked again here) ----

    @GetMapping("/api/admin/notices")
    fun list(
        @RequestHeader(value = Headers.USER_ROLES, defaultValue = "") roles: String,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ApiResponse<PageResult<AdminNoticeView>> {
        requireRole(roles)
        return ApiResponse.ok(notices.search(q, page, size))
    }

    @PostMapping("/api/admin/notices")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @RequestHeader(value = Headers.USER_ROLES, defaultValue = "") roles: String,
        @Valid @RequestBody req: NoticeRequest,
    ): ApiResponse<AdminNoticeView> {
        requireRole(roles)
        return ApiResponse.ok(notices.create(req))
    }

    @PutMapping("/api/admin/notices/{id}")
    fun update(
        @RequestHeader(value = Headers.USER_ROLES, defaultValue = "") roles: String,
        @PathVariable id: Long,
        @Valid @RequestBody req: NoticeRequest,
    ): ApiResponse<AdminNoticeView> {
        requireRole(roles)
        return ApiResponse.ok(notices.update(id, req))
    }

    @DeleteMapping("/api/admin/notices/{id}")
    fun delete(
        @RequestHeader(value = Headers.USER_ROLES, defaultValue = "") roles: String,
        @PathVariable id: Long,
    ): ApiResponse<Unit> {
        requireRole(roles)
        notices.delete(id)
        return ApiResponse.ok(Unit)
    }

    private fun requireRole(rolesHeader: String) {
        val granted = rolesHeader.split(',').map { it.trim() }
        if (granted.none { it == "ADMIN" || it == "OPERATOR" }) throw ApiException.forbidden()
    }
}

@Configuration
class ClockConfig {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}
