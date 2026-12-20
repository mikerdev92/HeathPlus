package com.healthplus.auth.api

import com.fasterxml.jackson.annotation.JsonIgnore
import com.healthplus.auth.service.AuthService
import com.healthplus.auth.service.Registration
import com.healthplus.auth.service.TokenPair
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.error.ApiException
import com.healthplus.common.validation.Patterns
import javax.validation.Valid
import javax.validation.constraints.AssertTrue
import javax.validation.constraints.Email
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Past
import javax.validation.constraints.Pattern
import javax.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

@RestController
@RequestMapping("/api/auth")
class AuthController(private val auth: AuthService, private val passwords: com.healthplus.auth.service.PasswordService) {

    /** App user sign-up. The CID must have been issued beforehand; users cannot create one. */
    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    fun register(@Valid @RequestBody req: RegisterRequest): ApiResponse<TokenPair> =
        ApiResponse.ok(
            auth.register(
                Registration(
                    cid = req.cid.trim(),
                    mobile = req.mobile,
                    name = req.name.trim(),
                    gender = req.gender,
                    birthday = req.birthday!!,
                    job = req.job.trim(),
                    netId = req.netId.trim(),
                    password = req.password,
                    locale = req.locale,
                ),
            ),
        )

    /** App users: cid + netId + password. Staff (admin panel): email + password. */
    @PostMapping("/sessions")
    fun login(@Valid @RequestBody req: LoginRequest): ApiResponse<TokenPair> = ApiResponse.ok(
        when {
            !req.cid.isNullOrBlank() && !req.netId.isNullOrBlank() -> auth.loginWithCid(req.cid.trim(), req.netId.trim(), req.password)
            !req.email.isNullOrBlank() -> auth.login(req.email.trim(), req.password)
            else -> throw ApiException.badRequest("VALIDATION_FAILED", "cid and netId (or email) are required")
        },
    )

    @PostMapping("/sessions/actions/refresh")
    fun refresh(@Valid @RequestBody req: RefreshRequest): ApiResponse<TokenPair> =
        ApiResponse.ok(auth.refresh(req.refreshToken))

    /**
     * The signed-in user changes their password (the gateway sets X-User-Id from the access token). Every other
     * sign-in ends; the answer is a new token pair for this device.
     */
    @PutMapping("/password")
    fun changePassword(
        @org.springframework.web.bind.annotation.RequestHeader(value = com.healthplus.common.web.Headers.USER_ID, required = false) userId: Long?,
        @org.springframework.web.bind.annotation.RequestHeader(value = com.healthplus.common.web.Headers.USER_ROLES, defaultValue = "") roles: String,
        @Valid @RequestBody req: ChangePasswordRequest,
    ): ApiResponse<TokenPair> {
        val id = userId ?: throw ApiException.unauthorized("Sign in first")
        return ApiResponse.ok(passwords.change(id, roles, req.currentPassword, req.newPassword))
    }

    @PostMapping("/sessions/actions/logout")
    fun logout(@Valid @RequestBody req: RefreshRequest): ApiResponse<Unit> {
        auth.logout(req.refreshToken)
        return ApiResponse.ok(Unit)
    }
}

data class RegisterRequest(
    @field:NotBlank @field:Pattern(regexp = Patterns.CID) val cid: String,
    @field:NotBlank @field:Pattern(regexp = Patterns.MOBILE, message = "must be 11 digits starting with 199 or 197")
    val mobile: String,
    @field:NotBlank @field:Size(max = 100) val name: String,
    @field:NotBlank @field:Pattern(regexp = Patterns.GENDER) val gender: String,
    @field:NotNull @field:Past val birthday: LocalDate?,
    @field:NotBlank @field:Size(max = 100) val job: String,
    @field:NotBlank @field:Pattern(regexp = Patterns.NET_ID) val netId: String,
    @field:NotBlank @field:Size(min = 8, max = 128) val password: String,
    @field:NotBlank val passwordConfirm: String,
    @field:Pattern(regexp = "en|zh-CN") val locale: String? = null,
) {
    @get:JsonIgnore
    @get:AssertTrue(message = "passwords do not match")
    val isPasswordConfirmed: Boolean get() = password == passwordConfirm
}

data class LoginRequest(
    val cid: String? = null,
    val netId: String? = null,
    @field:Email val email: String? = null,
    @field:NotBlank val password: String,
)

data class RefreshRequest(@field:NotBlank val refreshToken: String)

data class ChangePasswordRequest(
    @field:NotBlank val currentPassword: String,
    @field:NotBlank @field:Size(min = 8, max = 128) val newPassword: String,
    @field:NotBlank val newPasswordConfirm: String,
) {
    @get:JsonIgnore
    @get:AssertTrue(message = "passwords do not match")
    val isPasswordConfirmed: Boolean get() = newPassword == newPasswordConfirm
}

/** Admin reset: a new password set for someone else. */
data class ResetPasswordRequest(@field:NotBlank @field:Size(min = 8, max = 128) val password: String)
