package com.healthplus.kit

import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import javax.persistence.EntityManager

/** Registers the kit for every service that has it on the classpath. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class KitAutoConfiguration : WebMvcConfigurer {
    override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
        resolvers += CallerArgumentResolver()
    }

    @Bean
    fun kitExceptionHandler() = ServiceExceptionHandler()

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(EntityManager::class)
    class Jpa {
        @Bean
        @ConditionalOnMissingBean
        fun kitQueries(em: EntityManager) = Queries(em)
    }
}
