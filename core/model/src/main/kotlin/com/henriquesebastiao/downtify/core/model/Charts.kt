package com.henriquesebastiao.downtify.core.model

/** A trending artist on Deezer's global chart (`GET /api/discover/chart`). */
data class ChartArtist(
    val id: String,
    val name: String,
    val imageUrl: String,
    val url: String,
    val position: Int = 0,
)

/** A trending playlist on Deezer's global chart (`GET /api/discover/chart`). */
data class ChartPlaylist(
    val id: String,
    val title: String,
    val creator: String,
    val coverUrl: String,
    val url: String,
    val trackCount: Int = 0,
    val position: Int = 0,
)

/** Deezer's global chart across tracks, albums, artists, and playlists. */
data class DiscoverChart(
    val tracks: List<RemoteSong> = emptyList(),
    val albums: List<RemoteAlbum> = emptyList(),
    val artists: List<ChartArtist> = emptyList(),
    val playlists: List<ChartPlaylist> = emptyList(),
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()
}
