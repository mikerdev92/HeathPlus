package com.healthplus.shop.qa

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shop.support.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.Size

data class AskRequest(@field:NotBlank @field:Size(min = 2, max = 500) val content: String)

/**
 * Shoppers' questions on a product, on the store's product page. The rest of the store is store-service's; the
 * questions stay with the shop's Q&A (answers, moderation), so the gateway routes these two here.
 */
@RestController
@RequestMapping("/api/shop/store/products/{id:\\d+}/questions")
@Validated
@Tag(name = "Store questions (app)", description = "Questions shoppers ask about a product")
class StoreQuestionController(private val qa: QuestionService) {
    @GetMapping
    @Operation(summary = "Questions on a product: answered ones (askers' names masked) and the caller's own still waiting")
    fun questions(
        caller: Caller, @PathVariable id: Long,
        @RequestParam(defaultValue = "1") @Min(1) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<StoreQuestionView>> = ApiResponse.ok(qa.onProduct(caller, id, page, size))

    @PostMapping
    @Operation(summary = "Ask the shop about a product (OWN_SHOP, TOO_MANY_QUESTIONS: 20 a day)")
    fun ask(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: AskRequest): ApiResponse<StoreQuestionView> =
        ApiResponse.ok(qa.ask(caller, id, req.content))
}
