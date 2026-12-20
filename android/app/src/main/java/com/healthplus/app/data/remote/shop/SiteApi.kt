package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

/** shops-service Site content: About us and the management team. */
interface SiteApi {
    @GET("api/shop/site/about") suspend fun about(): ApiEnvelope<AboutDto>
    @PUT("api/shop/site/about") suspend fun saveAbout(@Body body: AboutBody): ApiEnvelope<AboutDto>
    @GET("api/shop/site/team") suspend fun team(): ApiEnvelope<List<TeamMemberDto>>
    @POST("api/shop/site/team") suspend fun addMember(@Body body: TeamMemberBody): ApiEnvelope<List<TeamMemberDto>>
    @PUT("api/shop/site/team/{id}") suspend fun editMember(@Path("id") id: Long, @Body body: TeamMemberBody): ApiEnvelope<List<TeamMemberDto>>
    @DELETE("api/shop/site/team/{id}") suspend fun deleteMember(@Path("id") id: Long): ApiEnvelope<List<TeamMemberDto>>
    @PUT("api/shop/site/team/order") suspend fun reorder(@Body body: TeamOrderBody): ApiEnvelope<List<TeamMemberDto>>
}

@Serializable data class AboutDto(val content: String? = null, val updatedAt: String? = null)
@Serializable data class AboutBody(val content: String?)
@Serializable data class TeamMemberDto(val id: Long, val name: String, val position: String, val intro: String? = null)
@Serializable data class TeamMemberBody(val name: String, val position: String, val intro: String?)
@Serializable data class TeamOrderBody(val ids: List<Long>)
