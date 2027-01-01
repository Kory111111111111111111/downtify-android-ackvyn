package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.dto.AuthStatusDto
import com.henriquesebastiao.downtify.core.network.dto.BlockArtistRequest
import com.henriquesebastiao.downtify.core.network.dto.CreatePlaylistRequest
import com.henriquesebastiao.downtify.core.network.dto.DiscoverArtistsDto
import com.henriquesebastiao.downtify.core.network.dto.DiscoverCollectionsDto
import com.henriquesebastiao.downtify.core.network.dto.DiscoverRequest
import com.henriquesebastiao.downtify.core.network.dto.LibraryPageDto
import com.henriquesebastiao.downtify.core.network.dto.LikeRequest
import com.henriquesebastiao.downtify.core.network.dto.LikeResponse
import com.henriquesebastiao.downtify.core.network.dto.LikesDto
import com.henriquesebastiao.downtify.core.network.dto.ListenRequest
import com.henriquesebastiao.downtify.core.network.dto.LoudnessDto
import com.henriquesebastiao.downtify.core.network.dto.LyricsDto
import com.henriquesebastiao.downtify.core.network.dto.MeResponse
import com.henriquesebastiao.downtify.core.network.dto.MonitorCheckResponse
import com.henriquesebastiao.downtify.core.network.dto.MonitorCreateRequest
import com.henriquesebastiao.downtify.core.network.dto.MonitorDeleteResponse
import com.henriquesebastiao.downtify.core.network.dto.MonitorPatchRequest
import com.henriquesebastiao.downtify.core.network.dto.MonitorProgressDto
import com.henriquesebastiao.downtify.core.network.dto.MonitorWatchDto
import com.henriquesebastiao.downtify.core.network.dto.PairRequest
import com.henriquesebastiao.downtify.core.network.dto.PairResponse
import com.henriquesebastiao.downtify.core.network.dto.PlaybackActivityRequest
import com.henriquesebastiao.downtify.core.network.dto.PlaylistDto
import com.henriquesebastiao.downtify.core.network.dto.PlaylistFavoriteRequest
import com.henriquesebastiao.downtify.core.network.dto.PlaylistFavoriteResponse
import com.henriquesebastiao.downtify.core.network.dto.PlaylistTracksRequest
import com.henriquesebastiao.downtify.core.network.dto.PlaylistWriteResponse
import com.henriquesebastiao.downtify.core.network.dto.PodcastEpisodeDto
import com.henriquesebastiao.downtify.core.network.dto.PodcastEpisodesDto
import com.henriquesebastiao.downtify.core.network.dto.PodcastPlaybackRequest
import com.henriquesebastiao.downtify.core.network.dto.PodcastShowDto
import com.henriquesebastiao.downtify.core.network.dto.ServerInfoDto
import com.henriquesebastiao.downtify.core.network.dto.SignInRequest
import com.henriquesebastiao.downtify.core.network.dto.SignUrlsRequest
import com.henriquesebastiao.downtify.core.network.dto.SignUrlsResponse
import com.henriquesebastiao.downtify.core.network.dto.WebLoginRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * The server routes this app uses — only those in the mobile client contract
 * (`~/git/downtify/docs/mobile-client-contract.md`). Paths are relative so a
 * base URL with a path (a reverse proxy) works.
 */
// Retrofit's mobile-contract facade deliberately keeps its related route declarations together.
@Suppress("TooManyFunctions")
interface DowntifyApi {
    @GET("api/server/info")
    suspend fun serverInfo(): ServerInfoDto

    @GET("api/auth/status")
    suspend fun authStatus(): AuthStatusDto

    @POST("api/auth/pair")
    suspend fun pair(@Body body: PairRequest): PairResponse

    @POST("api/auth/token")
    suspend fun signIn(@Body body: SignInRequest): PairResponse

    /** Obtains an `HttpOnly` `downtify_session` cookie for `USER`-tier routes (captured by [AuthInterceptor]). */
    @POST("api/auth/login")
    suspend fun webLogin(@Body body: WebLoginRequest): Response<Unit>

    @POST("api/v1/sign")
    suspend fun signUrls(@Body body: SignUrlsRequest): SignUrlsResponse

    @GET("api/v1/library")
    suspend fun library(
        @Query("since") since: Long,
        @Query("refresh") refresh: Boolean? = null,
    ): Response<LibraryPageDto>

    @GET("api/v1/playlists")
    suspend fun playlists(): List<PlaylistDto>

    @PUT("api/v1/playlists/favorite")
    suspend fun setPlaylistFavorite(@Body body: PlaylistFavoriteRequest): PlaylistFavoriteResponse

    @POST("api/v1/playlists")
    suspend fun createPlaylist(@Body body: CreatePlaylistRequest): PlaylistWriteResponse

    @POST("api/v1/playlists/tracks")
    suspend fun editPlaylistTracks(@Body body: PlaylistTracksRequest): PlaylistWriteResponse

    @GET("api/v1/likes")
    suspend fun likes(): LikesDto

    @PUT("api/v1/likes")
    suspend fun setLike(@Body body: LikeRequest): LikeResponse

    @GET("api/v1/tracks/{id}/lyrics")
    suspend fun lyrics(@Path("id") trackId: String): LyricsDto

    @GET("api/v1/tracks/{id}/loudness")
    suspend fun loudness(@Path("id") trackId: String): LoudnessDto

    @GET("api/me")
    suspend fun me(): MeResponse

    @POST("api/activity/playback")
    suspend fun reportPlayback(@Body body: PlaybackActivityRequest): Response<Unit>

    @POST("api/discover/listens")
    suspend fun reportListen(
        @Body body: ListenRequest,
        @Header("Authorization") authorization: String? = null,
    ): Response<Unit>

    /** Listening and library stats (`GET /api/stats?days=<7|30|365|0>&tz=<utc_offset_minutes>`). */
    @GET("api/stats")
    suspend fun stats(@Query("days") days: Int? = null, @Query("tz") tzMinutes: Int? = null): JsonObject

    // Monitor reads accept paired Client tokens; writes require User/Admin auth or auth disabled.
    @GET("api/monitor/playlists")
    suspend fun monitorWatches(): List<MonitorWatchDto>

    @GET("api/monitor/progress")
    suspend fun monitorProgress(): MonitorProgressDto

    @POST("api/monitor/playlists")
    suspend fun createMonitorWatch(@Body body: MonitorCreateRequest): MonitorWatchDto

    @retrofit2.http.PATCH("api/monitor/playlists/{id}")
    suspend fun updateMonitorWatch(@Path("id") id: Int, @Body body: MonitorPatchRequest): MonitorWatchDto

    @POST("api/monitor/playlists/{id}/check")
    suspend fun checkMonitorWatch(@Path("id") id: Int): MonitorCheckResponse

    @DELETE("api/monitor/playlists/{id}")
    suspend fun deleteMonitorWatch(@Path("id") id: Int): MonitorDeleteResponse
}
