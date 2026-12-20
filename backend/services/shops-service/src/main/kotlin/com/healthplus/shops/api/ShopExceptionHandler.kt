package com.healthplus.shops.api

import com.healthplus.common.api.ApiResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import javax.validation.ConstraintViolationException

/**
 * Errors specific to this service, mapped to the standard envelope before the shared GlobalExceptionHandler's
 * catch-all turns them into 500s.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class ShopExceptionHandler {

    /** Two people changed the same record at once (@Version): the second one reloads and tries again. */
    @ExceptionHandler(OptimisticLockingFailureException::class)
    fun conflict(e: OptimisticLockingFailureException) =
        ResponseEntity.status(HttpStatus.CONFLICT).body(ApiResponse.fail<Unit>("CONCURRENT_UPDATE", "The record was changed by someone else; reload and try again"))

    @ExceptionHandler(DataIntegrityViolationException::class)
    fun integrity(e: DataIntegrityViolationException) =
        ResponseEntity.status(HttpStatus.CONFLICT).body(ApiResponse.fail<Unit>("DATA_CONFLICT", "The change conflicts with existing data"))

    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun typeMismatch(e: MethodArgumentTypeMismatchException) =
        ResponseEntity.badRequest().body(ApiResponse.fail<Unit>("VALIDATION_FAILED", "${e.name}: invalid value '${e.value}'"))

    @ExceptionHandler(MissingServletRequestParameterException::class)
    fun missing(e: MissingServletRequestParameterException) =
        ResponseEntity.badRequest().body(ApiResponse.fail<Unit>("VALIDATION_FAILED", "${e.parameterName}: required"))

    @ExceptionHandler(ConstraintViolationException::class)
    fun constraint(e: ConstraintViolationException) =
        ResponseEntity.badRequest().body(
            ApiResponse.fail<Unit>("VALIDATION_FAILED", e.constraintViolations.joinToString("; ") { "${it.propertyPath.toString().substringAfterLast('.')}: ${it.message}" }),
        )

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun unreadable(e: HttpMessageNotReadableException) =
        ResponseEntity.badRequest().body(ApiResponse.fail<Unit>("MALFORMED_REQUEST", "The request body could not be read"))
}
