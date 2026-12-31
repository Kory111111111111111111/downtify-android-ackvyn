package com.henriquesebastiao.downtify.core.model

/** Kind of watched resource in Downtify's Monitor. */
enum class MonitorWatchKind(val wire: String) {
    Playlist("playlist"),
    Artist("artist"),
    Podcast("podcast"),
    Other("other"),
    ;

    companion object {
        fun of(wire: String): MonitorWatchKind = when (wire.lowercase()) {
            "playlist" -> Playlist
            "artist" -> Artist
            "podcast" -> Podcast
            else -> Other
        }
    }
}

/** A watched playlist, artist, or podcast returned by `GET /api/monitor/playlists`. */
data class MonitorWatch(
    val id: Int,
    val kind: MonitorWatchKind,
    val source: String,
    val sourceId: String,
    val name: String,
    val url: String,
    val intervalMinutes: Int,
    val enabled: Boolean,
    val lastChecked: String?,
    val lastTrackCount: Int,
    val releaseTypes: List<String> = emptyList(),
    val newOnly: Boolean = false,
)

/** Live download progress for a single [MonitorWatch]. */
data class MonitorWatchProgress(
    val id: Int,
    val kind: MonitorWatchKind,
    val done: Int,
    val failed: Int,
    val toGo: Int,
    val total: Int,
    val unread: Int = 0,
    val repeats: Int = 0,
) {
    val fraction: Float
        get() = if (total > 0) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
}

/** Combined watch + progress entry shown on the Monitor screen. */
data class MonitorWatchItem(
    val watch: MonitorWatch,
    val progress: MonitorWatchProgress? = null,
)

/** Preset check intervals offered when adding or editing a Monitor watch. */
object MonitorIntervals {
    val presets: List<Pair<Int, String>> = listOf(
        15 to "15m",
        30 to "30m",
        60 to "1h",
        180 to "3h",
        360 to "6h",
        720 to "12h",
        1440 to "24h",
    )

    fun format(minutes: Int): String = when {
        minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60}h"
        else -> "${minutes}m"
    }
}
