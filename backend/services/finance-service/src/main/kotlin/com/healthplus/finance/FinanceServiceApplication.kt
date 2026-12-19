package com.healthplus.finance

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling

@SpringBootApplication
@EnableAsync
@EnableScheduling
@EnableFeignClients
class FinanceServiceApplication

fun main(args: Array<String>) {
    runApplication<FinanceServiceApplication>(*args)
}
