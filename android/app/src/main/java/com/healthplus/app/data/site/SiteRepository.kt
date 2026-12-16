package com.healthplus.app.data.site

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.ApiEnvelope
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.remote.shop.AboutBody
import com.healthplus.app.data.remote.shop.AboutDto
import com.healthplus.app.data.remote.shop.SiteApi
import com.healthplus.app.data.remote.shop.TeamMemberBody
import com.healthplus.app.data.remote.shop.TeamMemberDto
import com.healthplus.app.data.remote.shop.TeamOrderBody
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

/** About us and the management team (saved for offline viewing). Writes return the new state. */
@Singleton
class SiteRepository @Inject constructor(private val api: SiteApi, private val cached: CachedCall) {
    suspend fun about(): Loaded<AboutDto> = cached.get("site.about", AboutDto.serializer()) { api.about() }
    suspend fun team(): Loaded<List<TeamMemberDto>> = cached.get("site.team", ListSerializer(TeamMemberDto.serializer())) { api.team() }

    suspend fun saveAbout(content: String?): ApiResult<AboutDto> = safeApiCall { api.saveAbout(AboutBody(content)) }
    suspend fun addMember(name: String, position: String, intro: String?) = team { api.addMember(TeamMemberBody(name, position, intro)) }
    suspend fun editMember(id: Long, name: String, position: String, intro: String?) = team { api.editMember(id, TeamMemberBody(name, position, intro)) }
    suspend fun deleteMember(id: Long) = team { api.deleteMember(id) }
    suspend fun reorder(ids: List<Long>) = team { api.reorder(TeamOrderBody(ids)) }

    private suspend fun team(call: suspend () -> ApiEnvelope<List<TeamMemberDto>>): ApiResult<List<TeamMemberDto>> = safeApiCall(call)
}
