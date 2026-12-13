package com.healthplus.auth.client

import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import java.time.LocalDate

/**
 * OpenFeign client for user-service. On Azure App Service the URL is the app's address
 * (USER_SERVICE_URL, set by infra/bicep); locally it defaults to localhost.
 */
@FeignClient(name = "user-service", url = "\${healthplus.services.user-service}")
interface UserClient {

    @PostMapping("/internal/users")
    fun create(@RequestBody request: CreateUserRequest): UserDto

    @GetMapping("/internal/users/{id}")
    fun get(@PathVariable id: Long): UserDto
}

/** Staff: [email]. App user: [cid], [netId] and the registration fields. user-service checks the CID was issued. */
data class CreateUserRequest(
    val email: String? = null,
    val displayName: String,
    val locale: String?,
    val cid: String? = null,
    val netId: String? = null,
    val mobile: String? = null,
    val gender: String? = null,
    val birthday: LocalDate? = null,
    val job: String? = null,
)

data class UserDto(
    val id: Long,
    val email: String?,
    val cid: String?,
    val netId: String?,
    val displayName: String,
    val locale: String,
    val status: String,
)
