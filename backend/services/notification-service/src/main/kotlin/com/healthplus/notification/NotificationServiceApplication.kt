package com.healthplus.notification

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.context.annotation.Bean
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling
import java.time.Clock

/**
 * Notifications (the inbox behind the bell in the app and the admin website), the Suggestion Box conversations
 * with their approval queue, and shoppers' product questions with the shops' answers.
 */
@SpringBootApplication
@EnableFeignClients
@EnableScheduling
@EnableAsync
class NotificationServiceApplication {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}

fun main(args: Array<String>) {
    runApplication<NotificationServiceApplication>(*args)
}
