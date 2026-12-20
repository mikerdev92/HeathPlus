package com.healthplus.orders

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.context.annotation.Bean
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling
import java.time.Clock

/**
 * Orders: the shop's Orders page and Order processing (printing, packing, shipments, returns, refunds), shipping
 * costs, the shopper's My orders and return requests, and reviews with their moderation.
 */
@SpringBootApplication
@EnableAsync
@EnableScheduling
@EnableFeignClients
class OrderServiceApplication {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}

fun main(args: Array<String>) {
    runApplication<OrderServiceApplication>(*args)
}
