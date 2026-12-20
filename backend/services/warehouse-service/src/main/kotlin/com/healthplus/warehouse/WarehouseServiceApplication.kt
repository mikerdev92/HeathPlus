package com.healthplus.warehouse

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.context.annotation.Bean
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling
import java.time.Clock

/**
 * Warehouse and consignment: goods received and their verification, canceled orders' products waiting for Return
 * processing, and consignors (app accounts by Net ID) with their requests and account.
 */
@SpringBootApplication
@EnableFeignClients
@EnableScheduling
@EnableAsync
class WarehouseServiceApplication {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}

fun main(args: Array<String>) {
    runApplication<WarehouseServiceApplication>(*args)
}
