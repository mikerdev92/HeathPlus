package com.healthplus.shop.shop

import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable

/** OpenFeign client for user-service's internal API (not routed by the gateway). */
@FeignClient(name = "user-service", url = "\${healthplus.services.user-service}")
interface UserClient {
    @GetMapping("/internal/users/{id}")
    fun get(@PathVariable id: Long): UserDto
}

data class UserDto(
    val id: Long, val displayName: String?, val mobile: String?, val status: String?, val netId: String? = null,
    val birthday: java.time.LocalDate? = null,
)
