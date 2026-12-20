package com.healthplus.store

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.context.annotation.Bean
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling
import java.time.Clock

/**
 * The store for every app user (the Normal user pages): browsing what open shops sell, product pages, the cart,
 * favourites, delivery addresses, checkout (orders are order-service's), and the shop's preview of a listing.
 */
@SpringBootApplication
@EnableAsync
@EnableScheduling
@EnableFeignClients
class StoreServiceApplication {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}

fun main(args: Array<String>) {
    runApplication<StoreServiceApplication>(*args)
}
