package com.healthplus.auth.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "healthplus.jwt")
data class AuthProperties(
    val secret: String,
    val issuer: String = "healthplus-auth",
    val accessTtl: Duration = Duration.ofMinutes(15),
    val refreshTtl: Duration = Duration.ofDays(30),
)
