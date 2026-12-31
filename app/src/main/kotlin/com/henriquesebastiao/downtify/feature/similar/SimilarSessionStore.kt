package com.henriquesebastiao.downtify.feature.similar

import com.henriquesebastiao.downtify.core.model.RemoteSong
import javax.inject.Inject
import javax.inject.Singleton

/** Keeps the user's most recent Similar Tracks search alive across navigation until cleared. */
@Singleton
class SimilarSessionStore @Inject constructor() {
    data class Session(
        val artist: String = "",
        val track: String = "",
        val songs: List<RemoteSong> = emptyList(),
        val searched: Boolean = false,
        val hasMore: Boolean = true,
    )

    @Volatile
    var current: Session = Session()
        private set

    fun save(artist: String, track: String, songs: List<RemoteSong>, searched: Boolean, hasMore: Boolean) {
        current = Session(artist, track, songs, searched, hasMore)
    }

    fun clear() {
        current = Session()
    }
}
