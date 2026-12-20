package com.healthplus.admin

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cache.annotation.EnableCaching
import org.springframework.context.annotation.Bean
import java.time.Clock

/**
 * Platform administration: the platform settings (maintenance, defaults, order time limit), the help centre's FAQ
 * and the audit trail of every service.
 */
@SpringBootApplication
@EnableCaching
class AdminServiceApplication {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}

fun main(args: Array<String>) {
    runApplication<AdminServiceApplication>(*args)
}
