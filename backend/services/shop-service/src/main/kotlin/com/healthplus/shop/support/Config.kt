package com.healthplus.shop.support

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.task.TaskDecorator
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.slf4j.MDC
import java.time.Clock
import java.util.concurrent.Executor
import java.util.concurrent.ThreadPoolExecutor

@Configuration
class ShopConfig(
    private val callerResolver: CallerArgumentResolver,
    // Lazy: the interceptor needs beans that need Web MVC itself (Feign), which would be a cycle.
    @org.springframework.context.annotation.Lazy private val staffAccess: com.healthplus.shop.staff.StaffAccessInterceptor,
) : WebMvcConfigurer {

    override fun addInterceptors(registry: org.springframework.web.servlet.config.annotation.InterceptorRegistry) {
        registry.addInterceptor(staffAccess).addPathPatterns("/api/shop/**")
    }

    override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
        resolvers += callerResolver
    }

    @Bean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    /** Bounded pool for audit writes; if it is full the caller thread writes (back-pressure, nothing is lost). */
    @Bean("auditExecutor")
    fun auditExecutor(): Executor = ThreadPoolTaskExecutor().apply {
        corePoolSize = 2
        maxPoolSize = 4
        setQueueCapacity(5_000)
        setThreadNamePrefix("audit-")
        setRejectedExecutionHandler(ThreadPoolExecutor.CallerRunsPolicy())
        setTaskDecorator(mdcPropagation())
        initialize()
    }

    private fun mdcPropagation() = TaskDecorator { task ->
        val context = MDC.getCopyOfContextMap()
        Runnable {
            context?.let(MDC::setContextMap)
            try { task.run() } finally { MDC.clear() }
        }
    }
}
