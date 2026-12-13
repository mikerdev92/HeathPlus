package com.healthplus.auth.client

import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

/**
 * OpenFeign client for user-service. In AKS the URL is the cluster DNS name
 * (http://user-service:8082); locally it defaults to localhost.
 */
@FeignClient(name = "user-service", url = "\${healthplus.services.user-service}")
interface UserClient {

    @PostMapping("/internal/users")
    fun create(@RequestBody request: CreateUserRequest): UserDto

    @GetMapping("/internal/users/{id}")
    fun get(@PathVariable id: Long): UserDto
}

data class CreateUserRequest(val email: String, val displayName: String, val locale: String?)

data class UserDto(
    val id: Long,
    val email: String,
    val displayName: String,
    val locale: String,
    val status: String,
)
