package com.healthplus.products

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.context.annotation.Bean
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling
import java.time.Clock

/** Products: listings, the review queue, options, pictures, price and inventory history, and the product extras. */
@SpringBootApplication
@EnableAsync
@EnableScheduling
@EnableFeignClients
class ProductsServiceApplication {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}

fun main(args: Array<String>) {
    runApplication<ProductsServiceApplication>(*args)
}
