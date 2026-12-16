package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** Suggestion Box: conversations and their messages. Dates are yyyy-MM-dd in [tz]. */
interface ShopThreadApi {
    @GET("api/shop/threads")
    suspend fun threads(
        @Query("channel") channel: String, @Query("status") status: String?, @Query("q") q: String?,
        @Query("sender") sender: String?, @Query("from") from: String?, @Query("to") to: String?, @Query("tz") tz: String,
        @Query("page") page: Int, @Query("size") size: Int,
    ): ApiEnvelope<ThreadPageDto>

    @GET("api/shop/threads/{id}")
    suspend fun thread(@Path("id") id: Long): ApiEnvelope<ThreadDto>

    /** The latest [limit] messages, or older than [before], or newer than [after] (message ids); oldest first. */
    @GET("api/shop/threads/{id}/messages")
    suspend fun messages(
        @Path("id") id: Long, @Query("before") before: Long?, @Query("after") after: Long?, @Query("limit") limit: Int,
    ): ApiEnvelope<List<MessageDto>>

    /** Show more items: what the customer of a Users conversation ordered from the shop. */
    @GET("api/shop/threads/{id}/items")
    suspend fun items(@Path("id") id: Long): ApiEnvelope<List<CustomerItemDto>>

    @POST("api/shop/threads/{id}/messages")
    suspend fun send(@Path("id") id: Long, @Body body: MessageTextDto): ApiEnvelope<MessageDto>

    /** New conversation in [NewThreadDto.channel] (reviewed boxes: the first message awaits approval). */
    @POST("api/shop/threads")
    suspend fun start(@Body body: NewThreadDto): ApiEnvelope<ThreadDto>
}

@Serializable
data class ThreadDto(
    val id: Long,
    val channel: String,
    val status: String,
    val title: String,
    val lastSender: String,
    val lastSenderName: String? = null,
    val lastAt: String,
    val summary: String = "",
    val messages: Int = 0,
)

@Serializable
data class ThreadPageDto(val page: PageDto<ThreadDto>, val counts: Map<String, Long> = emptyMap())

@Serializable
data class MessageDto(
    val id: Long,
    val sender: String,
    val senderName: String? = null,
    val text: String,
    val at: String,
    val approved: Boolean = true,
)

@Serializable
data class MessageTextDto(val text: String)

@Serializable
data class NewThreadDto(val purpose: String, val content: String, val channel: String)

@Serializable
data class CustomerItemDto(val productId: Long? = null, val productNo: String, val name: String, val quantity: Int = 0, val lastOrderedAt: String, val orders: Int = 0)
