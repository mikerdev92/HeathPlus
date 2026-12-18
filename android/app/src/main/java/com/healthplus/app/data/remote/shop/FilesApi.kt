package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

/** Files (sidebar): the shop's pictures. */
interface FilesApi {
    @GET("api/shop/files/summary") suspend fun summary(): ApiEnvelope<FilesSummaryDto>
    @GET("api/shop/files") suspend fun files(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<ShopFileDto>>
    @Multipart @POST("api/shop/files") suspend fun upload(@Part file: MultipartBody.Part): ApiEnvelope<ShopFileDto>
    @POST("api/shop/files/{key}/submit") suspend fun submit(@Path("key") key: String): ApiEnvelope<ShopFileDto>
    @PATCH("api/shop/files/{key}") suspend fun rename(@Path("key") key: String, @Body body: RenameFileBody): ApiEnvelope<ShopFileDto>
    @DELETE("api/shop/files/{key}") suspend fun delete(@Path("key") key: String): ApiEnvelope<Unit?>
    @GET("api/shop/files/{key}/products") suspend fun products(@Path("key") key: String): ApiEnvelope<List<FileProductDto>>
    @Streaming @GET("api/shop/files/{key}/content") suspend fun content(@Path("key") key: String): Response<ResponseBody>
    @PUT("api/shop/listings/{id}/picture") suspend fun setPicture(@Path("id") id: Long, @Body body: PictureBody): ApiEnvelope<Unit?>
    @DELETE("api/shop/listings/{id}/picture") suspend fun removePicture(@Path("id") id: Long): ApiEnvelope<Unit?>
    @DELETE("api/shop/listings/{id}/pictures/{key}") suspend fun removeOnePicture(@Path("id") id: Long, @Path("key") key: String): ApiEnvelope<Unit?>
}

@Serializable
data class FilesSummaryDto(val files: Int = 0, val images: Int = 0, val pdfs: Int = 0, val idle: Int = 0, val bytes: Long = 0, val limitBytes: Long = 200L * 1024 * 1024)

/** kind: IMAGE or PDF; [url] is public for pictures, the shop-only content path for PDFs; [usedBy] 0 = idle. */
@Serializable
data class ShopFileDto(
    val key: String, val name: String, val kind: String, val contentType: String, val size: Int, val uploadedAt: String,
    val uploader: String? = null, val url: String, val usedBy: Int = 0,
    val reviewStatus: String = "APPROVED", val rejectReason: String? = null,
)

@Serializable data class FileProductDto(val id: Long, val productNo: String, val name: String)
@Serializable data class RenameFileBody(val name: String)
@Serializable data class PictureBody(val key: String)
