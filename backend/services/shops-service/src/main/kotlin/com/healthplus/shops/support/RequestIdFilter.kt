package com.healthplus.shops.support

import org.slf4j.MDC
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.util.UUID
import javax.servlet.FilterChain
import javax.servlet.http.HttpServletRequest
import javax.servlet.http.HttpServletResponse

/**
 * Puts the request id (set by the gateway, or a new one) and the caller into the logging MDC, and echoes the id
 * back, so one request can be followed through the gateway and every service's logs.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestIdFilter : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val id = request.getHeader(HEADER)?.takeIf { it.length in 8..64 && it.all { c -> c.isLetterOrDigit() || c == '-' } }
            ?: UUID.randomUUID().toString()
        MDC.put("requestId", id)
        request.getHeader("X-User-Id")?.let { MDC.put("userId", it) }
        response.setHeader(HEADER, id)
        try {
            chain.doFilter(request, response)
        } finally {
            MDC.remove("requestId")
            MDC.remove("userId")
        }
    }

    companion object {
        const val HEADER = "X-Request-Id"
        fun current(): String? = MDC.get("requestId")
    }
}
