package com.healthplus.translation

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import kotlin.test.assertEquals

@SpringBootTest(properties = ["spring.cache.type=simple", "management.health.redis.enabled=false"])
class TranslationServiceTests {

    @Autowired
    lateinit var service: TranslationService

    @Test
    fun `translates english to chinese with stub provider`() {
        val result = service.translate(listOf("Hello"), "en", "zh-CN")
        assertEquals("zh-Hans", result.to)
        assertEquals(listOf("[zh-Hans] Hello"), result.texts)
    }
}
