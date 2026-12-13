package com.healthplus.app.data.remote

import retrofit2.http.GET

interface UserApi {
    /** The signed-in user's profile. */
    @GET("api/users/me")
    suspend fun me(): ApiEnvelope<UserDto>
}
