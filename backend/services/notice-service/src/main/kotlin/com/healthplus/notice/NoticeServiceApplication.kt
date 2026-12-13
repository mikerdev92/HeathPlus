package com.healthplus.notice

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cache.annotation.EnableCaching

@SpringBootApplication
@EnableCaching
class NoticeServiceApplication

fun main(args: Array<String>) {
    runApplication<NoticeServiceApplication>(*args)
}
