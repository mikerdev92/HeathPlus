package com.healthplus.app.data.files

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.remote.shop.FileProductDto
import com.healthplus.app.data.remote.shop.FilesApi
import com.healthplus.app.data.remote.shop.FilesSummaryDto
import com.healthplus.app.data.remote.shop.PAGE_SIZE
import com.healthplus.app.data.remote.shop.PictureBody
import com.healthplus.app.data.remote.shop.RenameFileBody
import com.healthplus.app.data.remote.shop.ShopFileDto
import com.healthplus.app.data.remote.shop.allPages
import com.healthplus.app.data.remote.write
import com.healthplus.app.data.shop.ProductRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Files from shops-service: the whole list (at most 1,000, newest first) and the summary, saved for offline viewing;
 * the page filters them. Changes need the network and reload both.
 */
@Singleton
class FileRepository @Inject constructor(
    private val api: FilesApi,
    private val cached: CachedCall,
    private val products: ProductRepository,
) {
    val summary = Synced(FilesSummaryDto()) { cached.get("files.summary", FilesSummaryDto.serializer()) { api.summary() } }
    val files = Synced(emptyList<ShopFileDto>()) { cached.allPages("files.all", ShopFileDto.serializer()) { api.files(it, PAGE_SIZE) } }

    suspend fun upload(name: String, type: String, bytes: ByteArray): ApiResult<*> = files.write(summary) {
        api.upload(MultipartBody.Part.createFormData("file", name, RequestBody.create(MediaType.parse(type), bytes)))
    }

    suspend fun submit(key: String): ApiResult<*> = files.write { api.submit(key) }

    suspend fun rename(key: String, name: String): ApiResult<*> = files.write { api.rename(key, RenameFileBody(name)) }

    suspend fun delete(key: String): ApiResult<*> = files.write(summary) { api.delete(key) }

    suspend fun products(key: String): ApiResult<List<FileProductDto>> = safeApiCall { api.products(key) }

    suspend fun setPicture(productId: Long, key: String): ApiResult<*> =
        files.write(summary) { api.setPicture(productId, PictureBody(key)) }.also { if (it is ApiResult.Success) products.touched() }

    suspend fun removePicture(productId: Long): ApiResult<*> =
        files.write(summary) { api.removePicture(productId) }.also { if (it is ApiResult.Success) products.touched() }

    suspend fun removeOnePicture(productId: Long, key: String): ApiResult<*> =
        files.write(summary) { api.removeOnePicture(productId, key) }.also { if (it is ApiResult.Success) products.touched() }

    /** A PDF (or any file) itself; PDFs are not public, so they come through the shop's API. */
    suspend fun content(key: String): ApiResult<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val r = api.content(key)
            val body = r.body()
            if (r.isSuccessful && body != null) ApiResult.Success(body.use { it.bytes() })
            else ApiResult.Failure(if (r.code() == 401) ApiResult.Kind.UNAUTHORIZED else ApiResult.Kind.SERVER, "HTTP_${r.code()}", null)
        } catch (e: java.io.IOException) {
            ApiResult.Failure(ApiResult.Kind.NETWORK, null, e.message)
        }
    }

    companion object {
        const val IMAGE_MAX = 2L * 1024 * 1024
    }
}
