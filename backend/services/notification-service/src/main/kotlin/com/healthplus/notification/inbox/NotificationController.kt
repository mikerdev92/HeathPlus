package com.healthplus.notification.inbox

import org.springframework.web.bind.annotation.PutMapping
import com.healthplus.common.api.ApiResponse
import com.healthplus.kit.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class ReadRequest(val ids: List<Long> = emptyList())

/** The app's inbox: the user's own notifications (as a buyer) and their shop's. Never creates a shop. */
@RestController
@RequestMapping("/api/shop/notifications")
@Tag(name = "Notifications (app)")
class AppNotificationController(private val service: NotificationService) {
    @GetMapping
    @Operation(summary = "Newest first; audience USER (my orders) or SHOP (my shop) narrows it")
    fun list(
        caller: Caller,
        @RequestParam(required = false) audience: Audience?,
        @RequestParam(defaultValue = "false") unread: Boolean,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ApiResponse<NotificationPage> = ApiResponse.ok(service.list(service.appReader(caller), audience, unread, page, size))

    @GetMapping("/unread")
    @Operation(summary = "Unread count and the newest id (for polling the bell)")
    fun unread(caller: Caller): ApiResponse<UnreadView> = ApiResponse.ok(service.unread(service.appReader(caller)))

    @PutMapping("/{id}/read")
    fun read(caller: Caller, @PathVariable id: Long): ApiResponse<UnreadView> = ApiResponse.ok(service.markRead(service.appReader(caller), listOf(id)))

    @PostMapping("/actions/read")
    @Operation(summary = "Mark several as read (up to 200)")
    fun readMany(caller: Caller, @RequestBody req: ReadRequest): ApiResponse<UnreadView> = ApiResponse.ok(service.markRead(service.appReader(caller), req.ids))

    @PostMapping("/actions/read-all")
    @Operation(summary = "Mark everything read, or everything up to upTo (the newest id the user saw)")
    fun readAll(caller: Caller, @RequestParam(required = false) upTo: Long?): ApiResponse<UnreadView> =
        ApiResponse.ok(service.markAllRead(service.appReader(caller), upTo))
}

/** The admin website's inbox: notifications for platform staff (new requests, stopped shops). */
@RestController
@RequestMapping("/api/admin/notifications")
@Tag(name = "Notifications (admin)")
class StaffNotificationController(private val service: NotificationService) {
    @GetMapping
    fun list(
        caller: Caller,
        @RequestParam(defaultValue = "false") unread: Boolean,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ApiResponse<NotificationPage> = ApiResponse.ok(service.list(service.staffReader(caller), null, unread, page, size))

    @GetMapping("/unread")
    fun unread(caller: Caller): ApiResponse<UnreadView> = ApiResponse.ok(service.unread(service.staffReader(caller)))

    @PutMapping("/{id}/read")
    fun read(caller: Caller, @PathVariable id: Long): ApiResponse<UnreadView> = ApiResponse.ok(service.markRead(service.staffReader(caller), listOf(id)))

    @PostMapping("/actions/read")
    fun readMany(caller: Caller, @RequestBody req: ReadRequest): ApiResponse<UnreadView> = ApiResponse.ok(service.markRead(service.staffReader(caller), req.ids))

    @PostMapping("/actions/read-all")
    fun readAll(caller: Caller, @RequestParam(required = false) upTo: Long?): ApiResponse<UnreadView> =
        ApiResponse.ok(service.markAllRead(service.staffReader(caller), upTo))
}

/** Other services send notifications here (shops-service's notification rules, through its outbox). */
@RestController
@RequestMapping("/internal/notifications")
class InternalNotificationController(private val notifier: Notifier) {
    /** Each written once by event id; answers how many were new. */
    @PostMapping
    fun receive(@RequestBody batch: List<NotificationMessage>): Map<String, Int> =
        mapOf("written" to batch.count { notifier.write(it) })
}
