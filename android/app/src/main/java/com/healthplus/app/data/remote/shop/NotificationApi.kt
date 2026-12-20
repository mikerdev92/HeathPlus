package com.healthplus.app.data.remote.shop

import retrofit2.http.PUT
import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** The inbox behind the bell (shops-service /api/shop/notifications, backend notify/NotificationController.kt). */
interface NotificationApi {
    @GET("api/shop/notifications")
    suspend fun list(
        @Query("audience") audience: String?,
        @Query("unread") unread: Boolean,
        @Query("page") page: Int,
        @Query("size") size: Int,
    ): ApiEnvelope<NotificationPageDto>

    @GET("api/shop/notifications/unread")
    suspend fun unread(): ApiEnvelope<UnreadDto>

    @POST("api/shop/notifications/actions/read")
    suspend fun read(@Body body: ReadIdsDto): ApiEnvelope<UnreadDto>

    @POST("api/shop/notifications/actions/read-all")
    suspend fun readAll(@Query("upTo") upTo: Long? = null): ApiEnvelope<UnreadDto>

    @PUT("api/shop/notifications/{id}/read")
    suspend fun readOne(@Path("id") id: Long): ApiEnvelope<UnreadDto>
}

/** audience: USER (my orders as a buyer) or SHOP (my shop). The text is made from type + params on the phone. */
@Serializable
data class NotificationDto(
    val id: Long,
    val audience: String,
    val type: String,
    val params: Map<String, String> = emptyMap(),
    val linkId: String? = null,
    val shopId: Long? = null,
    val createdAt: String,
    val read: Boolean = false,
)

@Serializable
data class NotificationPageDto(val items: List<NotificationDto>, val total: Long, val page: Int, val size: Int, val unread: Long)

@Serializable
data class UnreadDto(val count: Long, val latestId: Long? = null)

@Serializable
data class ReadIdsDto(val ids: List<Long>)
