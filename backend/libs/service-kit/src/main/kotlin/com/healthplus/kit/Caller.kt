package com.healthplus.kit

import com.healthplus.common.error.ApiException
import com.healthplus.common.web.Headers
import org.springframework.core.MethodParameter
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.context.request.RequestAttributes
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import java.io.Serializable

/**
 * Who is calling, from the identity headers the gateway sets after validating the JWT (it strips any the client
 * sent). Services are reachable only through the gateway (VNet restriction), so these headers are trusted here.
 */
data class Caller(val userId: Long?, val roles: Set<String>) : Serializable {
    val isStaff: Boolean get() = "ADMIN" in roles || "OPERATOR" in roles
    val isAdmin: Boolean get() = "ADMIN" in roles

    fun requireUser(): Long = userId ?: throw ApiException.unauthorized("Sign-in required")

    /** Admin API: ADMIN or OPERATOR (the gateway checks too). */
    fun requireStaff(): Caller = if (isStaff) this else throw ApiException.forbidden()

    /** Destructive admin actions: ADMIN only. */
    fun requireAdmin(): Caller = if (isAdmin) this else throw ApiException.forbidden()

    val rolesHeader: String get() = roles.sorted().joinToString(",")

    companion object {
        fun of(userId: Long?, rolesHeader: String?): Caller =
            Caller(userId, rolesHeader.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet())
    }
}

class CallerArgumentResolver : HandlerMethodArgumentResolver {
    override fun supportsParameter(parameter: MethodParameter) = parameter.parameterType == Caller::class.java

    override fun resolveArgument(
        parameter: MethodParameter, mav: ModelAndViewContainer?, request: NativeWebRequest, binder: WebDataBinderFactory?,
    ): Caller = Caller.of(request.getHeader(Headers.USER_ID)?.toLongOrNull(), request.getHeader(Headers.USER_ROLES))
}

/**
 * The headers the gateway adds to an /api/shop call after asking staff-service which shop it acts on (owner, or a
 * staff member through X-Shop-Id, checked against their role). Clients cannot send them: the gateway strips them.
 */
object ActingHeaders {
    /** What the app sends while on a staff member's role page. */
    const val SHOP_REQUEST = "X-Shop-Id"
    const val SHOP_ID = "X-Acting-Shop-Id"
    const val SHOP_STATUS = "X-Acting-Shop-Status"
    /** Comma-separated permissions of the staff member; absent for the shop's owner (who may do everything). */
    const val PERMISSIONS = "X-Acting-Permissions"
    /** "true" while the platform is in maintenance (changes are refused). */
    const val MAINTENANCE = "X-Maintenance"

    val ALL = listOf(SHOP_ID, SHOP_STATUS, PERMISSIONS, MAINTENANCE)
}

/** The shop a call acts on, as the gateway resolved it. */
data class ActingShop(val id: Long, val status: String, val permissions: Set<String>?, val maintenance: Boolean) : Serializable {
    val isOwner: Boolean get() = permissions == null

    /** Whether the caller holds any of [names] (the owner always does). */
    fun has(vararg names: String): Boolean = permissions?.let { p -> names.any { it in p } } ?: true

    /** 403 PERMISSION_DENIED unless the caller holds one of [names]. */
    fun require(vararg names: String) {
        if (!has(*names)) throw ApiException(403, "PERMISSION_DENIED", "Your role does not allow this")
    }

    /** For changes: a suspended shop can still read its data but not change it, and maintenance stops changes. */
    fun requireWritable(): ActingShop {
        if (status != "ACTIVE") throw ApiException(403, "SHOP_SUSPENDED", "This shop is suspended; changes are not allowed")
        if (maintenance) throw ApiException(503, "MAINTENANCE", "The platform is under maintenance; changes are not possible right now")
        return this
    }

    companion object {
        /** The current request's acting shop, or null when the call did not come through the gateway's shop check. */
        fun current(): ActingShop? {
            val req = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request ?: return null
            val id = req.getHeader(ActingHeaders.SHOP_ID)?.toLongOrNull() ?: return null
            val perms = req.getHeader(ActingHeaders.PERMISSIONS)?.let { h -> h.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet() }
            return ActingShop(id, req.getHeader(ActingHeaders.SHOP_STATUS) ?: "ACTIVE", perms, req.getHeader(ActingHeaders.MAINTENANCE) == "true")
        }

        /** The acting shop, or 401/403 when the gateway did not resolve one. */
        fun require(): ActingShop = current() ?: throw ApiException(403, "NO_SHOP", "This call needs a shop")

        /** Permissions of the calling staff member, or null for the owner (and calls without an acting shop). */
        fun permissions(): Set<String>? = current()?.permissions

        @Suppress("unused")
        private fun attributes(): RequestAttributes? = RequestContextHolder.getRequestAttributes()
    }
}
