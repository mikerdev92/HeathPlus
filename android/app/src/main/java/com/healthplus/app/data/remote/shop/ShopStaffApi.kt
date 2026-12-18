package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** Employee management: employees, deliverers and the shop's roles. */
interface ShopStaffApi {
    @GET("api/shop/employees")
    suspend fun employees(
        @Query("q") q: String?, @Query("role") role: Long?, @Query("device") device: String?, @Query("bannedOnly") bannedOnly: Boolean,
        @Query("page") page: Int, @Query("size") size: Int,
    ): ApiEnvelope<PageDto<StaffDto>>

    @GET("api/shop/deliverers")
    suspend fun deliverers(
        @Query("q") q: String?, @Query("role") role: Long?, @Query("device") device: String?, @Query("bannedOnly") bannedOnly: Boolean,
        @Query("minScore") minScore: Double?, @Query("page") page: Int, @Query("size") size: Int,
    ): ApiEnvelope<PageDto<StaffDto>>

    @POST("api/shop/staff")
    suspend fun create(@Body body: StaffCreateDto): ApiEnvelope<StaffDto>

    @PUT("api/shop/staff/{id}")
    suspend fun update(@Path("id") id: Long, @Body body: StaffUpdateDto): ApiEnvelope<StaffDto>

    @POST("api/shop/staff/{id}/password")
    suspend fun resetPassword(@Path("id") id: Long, @Body body: PasswordDto): ApiEnvelope<StaffDto>

    @DELETE("api/shop/staff/{id}")
    suspend fun delete(@Path("id") id: Long): ApiEnvelope<StaffDto>

    /** Staff approval status: ban (DISABLED) or allow again (ACTIVE). */
    @retrofit2.http.PATCH("api/shop/staff/{id}/status")
    suspend fun setStatus(@Path("id") id: Long, @Body body: StaffStatusDto): ApiEnvelope<StaffDto>

    @GET("api/shop/roles")
    suspend fun roles(): ApiEnvelope<List<RoleDto>>

    @POST("api/shop/roles")
    suspend fun addRole(@Body body: RoleCreateDto): ApiEnvelope<RoleDto>

    @DELETE("api/shop/roles/{id}")
    suspend fun deleteRole(@Path("id") id: Long): ApiEnvelope<RoleDto>
}

@Serializable
data class StaffDto(
    val id: Long,
    val kind: String,
    val name: String,
    val username: String,
    val roleId: Long,
    val status: String,
    val phones: List<String> = emptyList(),
    val device: String? = null,
    val joinDevice: String? = null,
    val lastJoinedAt: String? = null,
    val deliveries: Int = 0,
    val score: Double = 0.0,
    val review: String? = null,
    val pendingKind: String? = null,
    val pendingSummary: String? = null,
)

@Serializable
data class RoleDto(val id: Long, val name: String, val builtIn: String? = null, val permissions: List<String> = emptyList(), val employees: Long = 0, val review: String? = null)

@Serializable
data class StaffCreateDto(val kind: String, val username: String, val roleId: Long, val password: String, val phones: List<String>)

@Serializable
data class StaffUpdateDto(val roleId: Long, val phones: List<String>)

@Serializable
data class PasswordDto(val password: String)

@Serializable
data class RoleCreateDto(val name: String, val permissions: Set<String>)

@kotlinx.serialization.Serializable
data class StaffStatusDto(val status: String)
