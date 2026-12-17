package com.healthplus.auth.access

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.error.ApiException
import com.healthplus.common.web.Headers
import javax.validation.Valid
import javax.validation.constraints.Email
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Pattern
import javax.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

data class SetAccessRequest(@field:NotNull val level: AccessLevel?)

data class CreateStaffRequest(
    @field:NotBlank @field:Email @field:Size(max = 320) val email: String,
    @field:NotBlank @field:Size(max = 100) val displayName: String,
    @field:NotBlank @field:Size(min = 8, max = 128) val password: String,
    @field:NotNull val level: AccessLevel?,
    @field:Pattern(regexp = "en|zh-CN") val locale: String? = null,
)

/**
 * Admin website: who may use it. The gateway lets only ADMIN / OPERATOR reach the admin paths; reading is open to
 * both, changing access is ADMIN only (checked again here).
 */
@RestController
@RequestMapping("/api/admin/access")
class AdminAccessController(
    private val access: AccessService,
    private val passwords: com.healthplus.auth.service.PasswordService,
) {

    @GetMapping
    fun of(
        @RequestHeader(value = Headers.USER_ROLES, defaultValue = "") roles: String,
        @RequestParam userIds: List<Long>,
    ): ApiResponse<List<AccessView>> {
        require(roles, "ADMIN", "OPERATOR")
        if (userIds.size > 500) throw ApiException.badRequest("VALIDATION_FAILED", "At most 500 userIds")
        return ApiResponse.ok(access.of(userIds.toSet()))
    }

    @GetMapping("/staff")
    fun staff(@RequestHeader(value = Headers.USER_ROLES, defaultValue = "") roles: String): ApiResponse<List<AccessView>> {
        require(roles, "ADMIN", "OPERATOR")
        return ApiResponse.ok(access.staff())
    }

    @PutMapping("/{userId}")
    fun set(
        @RequestHeader(value = Headers.USER_ROLES, defaultValue = "") roles: String,
        @RequestHeader(value = Headers.USER_ID, required = false) actorId: Long?,
        @PathVariable userId: Long,
        @Valid @RequestBody req: SetAccessRequest,
    ): ApiResponse<AccessView> {
        require(roles, "ADMIN")
        val (view, before) = access.set(actorId, userId, req.level!!)
        if (before != view.level) access.record(actorId, roles, "ACCESS_CHANGED", userId, "$before -> ${view.level}")
        return ApiResponse.ok(view)
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @RequestHeader(value = Headers.USER_ROLES, defaultValue = "") roles: String,
        @RequestHeader(value = Headers.USER_ID, required = false) actorId: Long?,
        @Valid @RequestBody req: CreateStaffRequest,
    ): ApiResponse<AccessView> {
        require(roles, "ADMIN")
        val view = access.create(NewStaffAccount(req.email, req.displayName, req.password, req.level!!, req.locale))
        access.record(actorId, roles, "STAFF_ACCOUNT_CREATED", view.userId, "${view.email} as ${view.level}")
        return ApiResponse.ok(view)
    }

    /** ADMIN only: a new password for any account (app user or staff); all of its sign-ins end. */
    @PutMapping("/{userId}/password")
    fun resetPassword(
        @RequestHeader(value = Headers.USER_ROLES, defaultValue = "") roles: String,
        @RequestHeader(value = Headers.USER_ID, required = false) actorId: Long?,
        @PathVariable userId: Long,
        @Valid @RequestBody req: com.healthplus.auth.api.ResetPasswordRequest,
    ): ApiResponse<Unit> {
        require(roles, "ADMIN")
        passwords.reset(actorId, roles, userId, req.password)
        return ApiResponse.ok(Unit)
    }

    private fun require(header: String, vararg allowed: String) {
        val granted = header.split(',').map { it.trim() }
        if (allowed.none { it in granted }) throw ApiException.forbidden()
    }
}
