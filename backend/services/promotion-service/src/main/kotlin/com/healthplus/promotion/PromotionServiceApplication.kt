package com.healthplus.promotion

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.context.annotation.Bean
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling
import java.time.Clock

/**
 * Promotion: ads (Notice news, image ads, publication censorship), the classification services, bundles,
 * preferentials, price reductions and the Lowest service, with the platform's review of them.
 */
@SpringBootApplication
@EnableFeignClients
@EnableScheduling
@EnableAsync
class PromotionServiceApplication {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}

fun main(args: Array<String>) {
    runApplication<PromotionServiceApplication>(*args)
}
