package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.dto.CreatePlaylistRequest
import com.henriquesebastiao.downtify.core.network.dto.PlaylistTracksRequest
import com.henriquesebastiao.downtify.core.network.dto.PlaylistWriteResponse
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

/**
 * Existing endpoints used by durable saves, with an explicitly captured pairing token.
 * AuthInterceptor must not replace it with another account's current credentials.
 */
interface MixApi {
    @POST("api/library/lookup")
    suspend fun lookup(@Body body: JsonObject, @Header("Authorization") authorization: String): JsonObject

    @POST("api/v1/playlists")
    suspend fun create(
        @Body body: CreatePlaylistRequest,
        @Header("Authorization") authorization: String,
    ): PlaylistWriteResponse

    @POST("api/v1/playlists/tracks")
    suspend fun append(
        @Body body: PlaylistTracksRequest,
        @Header("Authorization") authorization: String,
    ): PlaylistWriteResponse

    @GET("api/queue")
    suspend fun queue(@Header("Authorization") authorization: String): JsonArray

    @POST("api/download/batch")
    suspend fun fetch(@Body body: JsonObject, @Header("Authorization") authorization: String): Response<Unit>
}
