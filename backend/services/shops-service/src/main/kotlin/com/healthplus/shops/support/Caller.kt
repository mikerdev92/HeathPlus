package com.healthplus.shops.support

import com.healthplus.common.error.ApiException
import com.healthplus.common.web.Headers
import org.springframework.core.MethodParameter
import org.springframework.stereotype.Component
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer

/**
 * Who is calling, from the identity headers the gateway sets after validating the JWT (it strips any the client
 * sent). Services are reachable only through the gateway (VNet restriction), so these headers are trusted here.
 */
data class Caller(val userId: Long?, val roles: Set<String>) {
    val isStaff: Boolean get() = "ADMIN" in roles || "OPERATOR" in roles
    val isAdmin: Boolean get() = "ADMIN" in roles

    fun requireUser(): Long = userId ?: throw ApiException.unauthorized("Sign-in required")

    /** Admin API: ADMIN or OPERATOR (the gateway checks too). */
    fun requireStaff(): Caller = if (isStaff) this else throw ApiException.forbidden()

    /** Destructive admin actions: ADMIN only. */
    fun requireAdmin(): Caller = if (isAdmin) this else throw ApiException.forbidden()

    val rolesHeader: String get() = roles.sorted().joinToString(",")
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
