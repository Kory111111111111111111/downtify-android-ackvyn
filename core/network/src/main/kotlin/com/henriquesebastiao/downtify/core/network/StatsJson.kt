package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.model.ListeningStats
import com.henriquesebastiao.downtify.core.model.StatsPeriod
import com.henriquesebastiao.downtify.core.model.StatsRankItem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** Lenient parser for `GET /api/stats` so server shape variations never crash the client. */
object StatsJson {
    fun parse(period: StatsPeriod, obj: JsonObject): ListeningStats {
        val listening = obj["listening"] as? JsonObject
            ?: obj["summary"] as? JsonObject
            ?: obj
        return ListeningStats(
            period = period,
            totalTracks = listening.int("tracks", "total_tracks", "tracks_count"),
            totalAlbums = listening.int("albums", "total_albums", "albums_count"),
            totalArtists = listening.int("artists", "total_artists", "artists_count"),
            totalPlays = listening.int("plays", "total_plays", "play_count"),
            totalListenSeconds = listening.long(
                "seconds",
                "total_listen_seconds",
                "listen_seconds",
                "total_duration_seconds",
            ),
            topTracks = rankItems((listening["top_tracks"] ?: obj["top_tracks"]) as? JsonArray),
            topArtists = rankItems((listening["top_artists"] ?: obj["top_artists"]) as? JsonArray),
            topAlbums = rankItems((listening["top_albums"] ?: obj["top_albums"]) as? JsonArray),
            topGenres = rankItems((listening["genres"] ?: listening["top_genres"] ?: obj["top_genres"]) as? JsonArray),
        )
    }

    private fun rankItems(array: JsonArray?): List<StatsRankItem> = array.orEmpty().mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val name = obj.string("name").ifBlank { obj.string("title").ifBlank { obj.string("genre") } }
        if (name.isBlank()) return@mapNotNull null
        StatsRankItem(
            name = name,
            subtitle = obj.string("artist").ifBlank { obj.string("subtitle") },
            playCount = obj.int("plays", "play_count", "count"),
            durationSeconds = obj.long("seconds", "duration_seconds", "listen_seconds", "duration"),
            coverUrl = obj.string("cover_url").ifBlank { obj.string("image_url") },
        )
    }

    private fun JsonObject.string(key: String): String = when (val v = this[key]) {
        is JsonPrimitive -> v.contentOrNull.orEmpty().let { if (it == "null") "" else it }
        else -> ""
    }

    private fun JsonObject.number(vararg keys: String): Double? {
        for (key in keys) {
            val p = this[key] as? JsonPrimitive ?: continue
            val value = p.doubleOrNull ?: p.contentOrNull?.toDoubleOrNull()
            if (value != null) return value
        }
        return null
    }

    private fun JsonObject.int(vararg keys: String): Int = number(*keys)?.toInt() ?: 0

    private fun JsonObject.long(vararg keys: String): Long = number(*keys)?.toLong() ?: 0L
}
