package com.healthplus.finance.support

import com.healthplus.common.error.ApiException
import com.healthplus.common.web.Headers
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.MethodParameter
import org.springframework.stereotype.Component
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import java.time.Clock

/**
 * Who is calling, from the identity headers the gateway sets after validating the JWT (it strips any the client
 * sent). Services are reachable only through the gateway (VNet restriction), so these headers are trusted here.
 */
data class Caller(val userId: Long?, val roles: Set<String>) {
    val isStaff: Boolean get() = "ADMIN" in roles || "OPERATOR" in roles
    val isAdmin: Boolean get() = "ADMIN" in roles

    fun requireUser(): Long = userId ?: throw ApiException.unauthorized("Sign-in required")
    fun requireStaff(): Caller = if (isStaff) this else throw ApiException.forbidden()
    fun requireAdmin(): Caller = if (isAdmin) this else throw ApiException.forbidden()

    val rolesHeader: String get() = roles.sorted().joinToString(",")

    companion object {
        /** Changes made by another service on the platform's behalf (no signed-in user). */
        val SYSTEM = Caller(null, setOf("SYSTEM"))
    }
}

@Component
class CallerArgumentResolver : HandlerMethodArgumentResolver {
    override fun supportsParameter(parameter: MethodParameter) = parameter.parameterType == Caller::class.java

    override fun resolveArgument(
        parameter: MethodParameter, mav: ModelAndViewContainer?, request: NativeWebRequest, binder: WebDataBinderFactory?,
    ): Caller {
        val id = request.getHeader(Headers.USER_ID)?.toLongOrNull()
        val roles = request.getHeader(Headers.USER_ROLES).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return Caller(id, roles)
    }
}

@Configuration
class FinanceConfig(private val callerResolver: CallerArgumentResolver) : WebMvcConfigurer {
    override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
        resolvers += callerResolver
    }

    @Bean
    fun clock(): Clock = Clock.systemUTC()
}

/** Escapes LIKE wildcards in user input, so "%" and "_" are matched literally. */
fun likePattern(text: String): String =
    "%" + text.trim().lowercase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

const val MAX_PAGE_SIZE = 100
