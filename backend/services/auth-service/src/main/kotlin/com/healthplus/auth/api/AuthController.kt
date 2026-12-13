package com.healthplus.auth.api

import com.healthplus.auth.service.AuthService
import com.healthplus.auth.service.TokenPair
import com.healthplus.common.api.ApiResponse
import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/auth")
class AuthController(private val auth: AuthService) {

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    fun register(@Valid @RequestBody req: RegisterRequest): ApiResponse<TokenPair> =
        ApiResponse.ok(auth.register(req.email, req.password, req.displayName, req.locale))

    @PostMapping("/login")
    fun login(@Valid @RequestBody req: LoginRequest): ApiResponse<TokenPair> =
        ApiResponse.ok(auth.login(req.email, req.password))

    @PostMapping("/refresh")
    fun refresh(@Valid @RequestBody req: RefreshRequest): ApiResponse<TokenPair> =
        ApiResponse.ok(auth.refresh(req.refreshToken))

    @PostMapping("/logout")
    fun logout(@Valid @RequestBody req: RefreshRequest): ApiResponse<Unit> {
        auth.logout(req.refreshToken)
        return ApiResponse.ok(Unit)
    }
}

data class RegisterRequest(
    @field:NotBlank @field:Email val email: String,
    @field:NotBlank @field:Size(min = 8, max = 128) val password: String,
    @field:NotBlank @field:Size(max = 100) val displayName: String,
    @field:Pattern(regexp = "en|zh-CN") val locale: String? = null,
)

data class LoginRequest(
    @field:NotBlank @field:Email val email: String,
    @field:NotBlank val password: String,
)

data class RefreshRequest(@field:NotBlank val refreshToken: String)
