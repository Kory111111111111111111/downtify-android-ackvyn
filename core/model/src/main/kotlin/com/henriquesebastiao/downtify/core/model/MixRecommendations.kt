package com.henriquesebastiao.downtify.core.model

import java.util.Locale

/** Bounded, interleaved recommendations from several independent Similar seeds. */
object MixRecommendations {
    const val MAX_SEEDS = 3
    const val MAX_TRACKS = 30
    private const val MAX_PER_ARTIST = 3

    fun select(pages: List<List<RemoteSong>>, limit: Int): List<RemoteSong> {
        val artists = mutableMapOf<String, Int>()
        return (0 until (pages.maxOfOrNull { it.size } ?: 0)).asSequence()
            .flatMap { position -> pages.mapNotNull { it.getOrNull(position) } }
            .filter { it.id.isNotBlank() && it.title.isNotBlank() && leadArtist(it).isNotBlank() }
            .distinctBy { it.source to it.id }
            .distinctBy { leadArtist(it) to it.title.trim().lowercase(Locale.ROOT) }
            .filter { song ->
                val artist = leadArtist(song)
                val count = artists.getOrDefault(artist, 0)
                (count < MAX_PER_ARTIST).also { if (it) artists[artist] = count + 1 }
            }
            .take(limit.coerceIn(1, MAX_TRACKS))
            .toList()
    }

    private fun leadArtist(song: RemoteSong) = song.artists.firstOrNull().orEmpty().trim().lowercase(Locale.ROOT)
}
