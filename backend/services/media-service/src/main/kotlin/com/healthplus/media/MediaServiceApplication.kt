package com.healthplus.media

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.context.annotation.Bean
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling
import java.time.Clock

/**
 * Media: the shops' files (pictures and PDFs), the public picture URLs products and ads show, and the platform's
 * approval of pictures.
 */
@SpringBootApplication
@EnableFeignClients
@EnableScheduling
@EnableAsync
class MediaServiceApplication {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}

fun main(args: Array<String>) {
    runApplication<MediaServiceApplication>(*args)
}
