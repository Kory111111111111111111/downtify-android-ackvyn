package com.henriquesebastiao.downtify.core.model

/** Period filter for library and listening statistics (`GET /api/stats?days=...&tz=...`). */
enum class StatsPeriod(val days: Int) {
    Week(7),
    Month(30),
    Year(365),
    All(0),
}

/** A ranked artist, album, track, or genre entry in [ListeningStats]. */
data class StatsRankItem(
    val name: String,
    val subtitle: String = "",
    val playCount: Int = 0,
    val durationSeconds: Long = 0L,
    val coverUrl: String = "",
)

/** Library and listening statistics returned by `GET /api/stats`. */
data class ListeningStats(
    val period: StatsPeriod = StatsPeriod.Month,
    val totalTracks: Int = 0,
    val totalAlbums: Int = 0,
    val totalArtists: Int = 0,
    val totalPlays: Int = 0,
    val totalListenSeconds: Long = 0L,
    val topTracks: List<StatsRankItem> = emptyList(),
    val topArtists: List<StatsRankItem> = emptyList(),
    val topAlbums: List<StatsRankItem> = emptyList(),
    val topGenres: List<StatsRankItem> = emptyList(),
) {
    val isEmpty: Boolean
        get() = totalPlays == 0 &&
            totalTracks == 0 &&
            topTracks.isEmpty() &&
            topArtists.isEmpty() &&
            topAlbums.isEmpty()
}
