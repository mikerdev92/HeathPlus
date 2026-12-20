package com.healthplus.statistics

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cache.annotation.EnableCaching
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.context.annotation.Bean
import java.time.Clock

/**
 * Statistics: the shop's Analyze pages and downloads, the Home order and sales charts, and the admin dashboard. It
 * reads copies of orders, products, shops and addresses that their owners keep current, plus visitors, search words
 * and employees' work of its own.
 */
@SpringBootApplication
@EnableCaching
@EnableFeignClients
class StatisticsServiceApplication {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}

fun main(args: Array<String>) {
    runApplication<StatisticsServiceApplication>(*args)
}
