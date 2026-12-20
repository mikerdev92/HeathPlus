package com.healthplus.notification.api

import org.springframework.web.bind.annotation.PutMapping
import com.healthplus.kit.DecisionRequest
import com.healthplus.kit.BulkDecisionRequest
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.ActingShop
import com.healthplus.kit.Caller
import com.healthplus.notification.domain.MessageReview
import com.healthplus.notification.domain.MessageSender
import com.healthplus.notification.domain.QuestionStatus
import com.healthplus.notification.domain.ThreadChannel
import com.healthplus.notification.domain.ThreadStatus
import com.healthplus.notification.qa.AdminQuestionView
import com.healthplus.notification.qa.QuestionHistoryRow
import com.healthplus.notification.qa.QuestionService
import com.healthplus.notification.qa.QuestionView
import com.healthplus.notification.qa.StoreQuestionView
import com.healthplus.notification.thread.BulkResult
import com.healthplus.notification.thread.MessageRequest
import com.healthplus.notification.thread.MessageView
import com.healthplus.notification.thread.NewThreadRequest
import com.healthplus.notification.thread.QueueItemView
import com.healthplus.notification.thread.ThreadPageView
import com.healthplus.notification.thread.ThreadQuery
import com.healthplus.notification.thread.ThreadService
import com.healthplus.notification.thread.ThreadStatusRequest
import com.healthplus.notification.thread.ThreadView
import com.healthplus.notification.clients.CustomerItemView
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

private const val TZ = "Asia/Shanghai"

private fun zone(tz: String): ZoneId = try {
    ZoneId.of(tz)
} catch (e: Exception) {
    throw ApiException.badRequest("VALIDATION_FAILED", "Unknown time zone: $tz")
}

data class AnswerRequest(@field:NotBlank @field:Size(min = 2, max = 2000) val answer: String)

data class QuestionStatusRequest(@field:NotNull val status: QuestionStatus?, @field:Size(max = 500) val reason: String? = null)

data class AskRequest(@field:NotBlank @field:Size(min = 2, max = 500) val content: String)

/**
 * The shop's Suggestion Box and Home → Products ask. The gateway resolves the acting shop and checks the staff
 * member's permissions (StaffRules); a suspended or closed shop reads but does not write.
 */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Suggestion Box and product questions (shop)")
class ShopThreadController(private val threads: ThreadService, private val qa: QuestionService) {
    @GetMapping("/questions")
    @Operation(summary = "Product questions (Products ask), newest first")
    fun questions(
        caller: Caller, @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
        @RequestParam(defaultValue = "false") open: Boolean,
    ): ApiResponse<PageResult<QuestionView>> = ApiResponse.ok(qa.ofShop(ActingShop.require().id, page, size, open))

    @PutMapping("/questions/{id:\\d+}/answer")
    @Operation(summary = "Answer a shopper's product question (or change the answer); it becomes RESOLVED and shows on the product page")
    fun answerQuestion(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: AnswerRequest): ApiResponse<QuestionView> =
        ApiResponse.ok(qa.answer(caller, ActingShop.require().requireWritable().id, id, req.answer))

    @PutMapping("/questions/{id:\\d+}/status")
    @Operation(summary = "Mark a question ACCEPTED (taken on) or DISCUSSING before answering (ANSWER_FIRST, ALREADY_ANSWERED)")
    fun questionStatus(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: QuestionStatusRequest): ApiResponse<QuestionView> =
        ApiResponse.ok(qa.setStatus(caller, ActingShop.require().requireWritable().id, id, req.status!!))

    @GetMapping("/threads")
    fun threads(
        caller: Caller, @RequestParam channel: ThreadChannel, @RequestParam(required = false) status: ThreadStatus?,
        @RequestParam(required = false) q: String?, @RequestParam(required = false) sender: MessageSender?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<ThreadPageView> =
        ApiResponse.ok(threads.page(ThreadQuery(channel, status, q, sender, from, to, ActingShop.require().id), zone(tz), page, size))

    @GetMapping("/threads/{id:\\d+}")
    fun thread(caller: Caller, @PathVariable id: Long): ApiResponse<ThreadView> = ApiResponse.ok(threads.get(ActingShop.require().id, id))

    @GetMapping("/threads/{id:\\d+}/messages")
    @Operation(summary = "Chat page: latest messages, or older than `before`, or newer than `after`")
    fun messages(
        caller: Caller, @PathVariable id: Long,
        @Parameter(description = "Message id: page back from it") @RequestParam(required = false) before: Long?,
        @Parameter(description = "Message id: check for newer ones") @RequestParam(required = false) after: Long?,
        @RequestParam(defaultValue = "15") @Min(1) @Max(100) limit: Int,
    ): ApiResponse<List<MessageView>> = ApiResponse.ok(threads.messages(ActingShop.require().id, id, before, after, limit))

    @PostMapping("/threads")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "New conversation (default: with the Administration Department; Users / Petition boxes await approval)")
    fun newThread(caller: Caller, @Valid @RequestBody req: NewThreadRequest): ApiResponse<ThreadView> =
        ApiResponse.ok(threads.create(caller, ActingShop.require().requireWritable().id, req))

    @GetMapping("/threads/{id:\\d+}/items")
    @Operation(summary = "Show more items: the products the conversation's customer ordered here (Users conversations)")
    fun threadItems(caller: Caller, @PathVariable id: Long): ApiResponse<List<CustomerItemView>> =
        ApiResponse.ok(threads.customerItems(ActingShop.require().id, id))

    @PostMapping("/threads/{id:\\d+}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    fun send(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: MessageRequest): ApiResponse<MessageView> =
        ApiResponse.ok(threads.send(caller, ActingShop.require().requireWritable().id, id, req.text))
}

/** Shoppers' questions on a product, on the store's product page. */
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

/** The Administration Department's side: the approval queues, every shop's conversations, replies. */
@RestController
@RequestMapping("/api/admin")
@Validated
@Tag(name = "Suggestion Box and product questions (admin)")
class AdminThreadController(private val threads: ThreadService, private val questions: QuestionService) {
    @GetMapping("/messages")
    @Operation(summary = "Approval queue: messages of the Users and Petition boxes waiting for approval (oldest first)")
    fun messageQueue(
        caller: Caller, @RequestParam(required = false) channel: ThreadChannel?, @RequestParam(required = false) review: MessageReview?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<QueueItemView>> {
        caller.requireStaff()
        return ApiResponse.ok(threads.queue(channel, review ?: MessageReview.PENDING, q, page, size))
    }

    @PutMapping("/messages/{id:\\d+}/decision")
    @Operation(summary = "APPROVED delivers a waiting Suggestion Box message; REJECTED holds it back")
    fun decideMessage(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<MessageView> =
        ApiResponse.ok(threads.review(caller.requireStaff(), id, req.approved))

    @PutMapping("/messages/decisions")
    @Operation(summary = "The same decision for up to 200 messages")
    fun decideMessages(caller: Caller, @Valid @RequestBody req: BulkDecisionRequest): ApiResponse<BulkResult> =
        ApiResponse.ok(threads.bulkReview(caller.requireStaff(), req.ids, req.approved))

    @GetMapping("/questions")
    @Operation(summary = "Product questions waiting for, or already given, Administration Department approval")
    fun questionList(
        caller: Caller, @RequestParam(required = false) review: MessageReview?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<AdminQuestionView>> {
        caller.requireStaff()
        return ApiResponse.ok(questions.adminPage(review, q, page, size))
    }

    @PutMapping("/questions/{id:\\d+}/decision")
    @Operation(summary = "Approve a product question so the shop can answer it, or reject it with a reason")
    fun decideQuestion(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<AdminQuestionView> =
        ApiResponse.ok(questions.decide(caller.requireStaff(), id, req.approved, req.reason))

    @PutMapping("/questions/decisions")
    @Operation(summary = "The same decision for up to 200 questions (a reason is needed to reject)")
    fun decideQuestions(caller: Caller, @Valid @RequestBody req: BulkDecisionRequest): ApiResponse<BulkResult> =
        ApiResponse.ok(questions.bulkDecide(caller.requireStaff(), req.ids, req.approved, req.reason?.trim()))

    @GetMapping("/threads")
    fun threads(
        caller: Caller, @RequestParam(required = false) shopId: Long?, @RequestParam(required = false) channel: ThreadChannel?,
        @RequestParam(required = false) status: ThreadStatus?, @RequestParam(required = false) q: String?, @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<ThreadPageView> {
        caller.requireStaff()
        return ApiResponse.ok(threads.page(ThreadQuery(channel = channel, status = status, q = q, shopId = shopId), zone(tz), page, size))
    }

    @GetMapping("/threads/{id:\\d+}/messages")
    fun threadMessages(
        caller: Caller, @PathVariable id: Long, @RequestParam(required = false) before: Long?, @RequestParam(required = false) after: Long?,
        @RequestParam(defaultValue = "50") @Min(1) @Max(100) limit: Int,
    ): ApiResponse<List<MessageView>> {
        caller.requireStaff()
        return ApiResponse.ok(threads.messages(null, id, before, after, limit))
    }

    @PostMapping("/threads/{id:\\d+}/messages")
    @Operation(summary = "Reply as the Administration Department (Company ↔ Administration Department box)")
    @ResponseStatus(HttpStatus.CREATED)
    fun reply(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: MessageRequest): ApiResponse<MessageView> =
        ApiResponse.ok(threads.adminReply(caller.requireStaff(), id, req.text, ThreadService.ADMIN_DEPARTMENT))

    @PutMapping("/threads/{id:\\d+}/status")
    fun threadStatus(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ThreadStatusRequest): ApiResponse<ThreadView> =
        ApiResponse.ok(threads.setStatus(caller.requireStaff(), id, req.status!!))
}

/** For shops-service (History → Comment) and statistics-service's admin dashboard, through shops-service. */
@RestController
@RequestMapping("/internal")
class InternalThreadController(private val threads: ThreadService, private val questions: QuestionService) {
    /** Suggestion Box messages waiting for review: one shop's, or all. */
    @GetMapping("/threads/pending")
    fun pending(@RequestParam(required = false) shopId: Long?): Long = threads.pendingCount(shopId)

    /** A shop's questions asked in [from, to), newest first (History → Comment). */
    @GetMapping("/questions/history")
    fun history(
        @RequestParam shopId: Long, @RequestParam from: Instant, @RequestParam to: Instant, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") page: Int, @RequestParam(defaultValue = "20") size: Int,
    ): PageResult<QuestionHistoryRow> = questions.history(shopId, from, to, q, page.coerceAtLeast(1), size.coerceIn(1, 100))
}
