package com.henriquesebastiao.downtify.core.network.dto

import com.henriquesebastiao.downtify.core.model.MonitorWatch
import com.henriquesebastiao.downtify.core.model.MonitorWatchKind
import com.henriquesebastiao.downtify.core.model.MonitorWatchProgress
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A playlist, artist, or podcast watch returned by `GET /api/monitor/playlists`. */
@Serializable
data class MonitorWatchDto(
    val id: Int = 0,
    val kind: String = "playlist",
    val source: String = "",
    @SerialName("spotify_id") val spotifyId: String = "",
    val name: String = "",
    val url: String = "",
    @SerialName("interval_minutes") val intervalMinutes: Int = 60,
    val enabled: Boolean = true,
    @SerialName("last_checked") val lastChecked: String? = null,
    @SerialName("last_track_count") val lastTrackCount: Int = 0,
    @SerialName("release_types") val releaseTypes: List<String> = emptyList(),
    @SerialName("new_only") val newOnly: Boolean = false,
) {
    fun toModel() = MonitorWatch(
        id = id,
        kind = MonitorWatchKind.of(kind),
        source = source,
        sourceId = spotifyId,
        name = name,
        url = url,
        intervalMinutes = intervalMinutes,
        enabled = enabled,
        lastChecked = lastChecked,
        lastTrackCount = lastTrackCount,
        releaseTypes = releaseTypes,
        newOnly = newOnly,
    )
}

@Serializable
data class MonitorProgressDto(
    val watches: List<MonitorWatchProgressDto> = emptyList(),
)

@Serializable
data class MonitorWatchProgressDto(
    val id: Int = 0,
    val kind: String = "playlist",
    val done: Int = 0,
    val failed: Int = 0,
    @SerialName("to_go") val toGo: Int = 0,
    val total: Int = 0,
    val unread: Int = 0,
    val repeats: Int = 0,
) {
    fun toModel() = MonitorWatchProgress(
        id = id,
        kind = MonitorWatchKind.of(kind),
        done = done,
        failed = failed,
        toGo = toGo,
        total = total,
        unread = unread,
        repeats = repeats,
    )
}

@Serializable
data class MonitorCreateRequest(
    val url: String,
    @SerialName("interval_minutes") val intervalMinutes: Int = 60,
)

@Serializable
data class MonitorPatchRequest(
    val enabled: Boolean? = null,
    @SerialName("interval_minutes") val intervalMinutes: Int? = null,
)

@Serializable
data class MonitorCheckResponse(
    val downloaded: Int = 0,
)

@Serializable
data class MonitorDeleteResponse(
    val deleted: Boolean = false,
)
