package com.henriquesebastiao.downtify.core.network

import android.util.Log
import com.henriquesebastiao.downtify.core.network.dto.PodcastSearchResultDto
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Token-free public podcast directory powered by Apple's unauthenticated Top Podcasts RSS feed
 * and the public iTunes Search/Lookup API. Uses its own plain [OkHttpClient] so Downtify
 * credentials and server URLs are never sent to third-party hosts.
 */
@Singleton
class PublicPodcastCatalog @Inject constructor() {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedCharts: List<PodcastSearchResultDto>? = null

    /** Top podcasts chart (Apple Marketing Tools RSS). Cached in memory for the session. */
    suspend fun topCharts(forceRefresh: Boolean = false): List<PodcastSearchResultDto> {
        if (!forceRefresh) cachedCharts?.let { return it }
        val parsed = withContext(Dispatchers.IO) {
            fetchJson(TOP_CHARTS_URL)?.let(::parseTopCharts).orEmpty()
        }
        if (parsed.isNotEmpty()) cachedCharts = parsed
        return parsed
    }

    /** Searches the public iTunes podcast directory (includes direct RSS `feedUrl`). */
    suspend fun search(query: String, limit: Int = 25): List<PodcastSearchResultDto> {
        val clean = query.trim()
        if (clean.isBlank()) return emptyList()
        val url = ITUNES_SEARCH_URL.toHttpUrl().newBuilder()
            .addQueryParameter("media", "podcast")
            .addQueryParameter("entity", "podcast")
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("term", clean)
            .build()
            .toString()
        return withContext(Dispatchers.IO) {
            fetchJson(url)?.let(::parseItunesResults).orEmpty()
        }
    }

    /** Resolves an Apple Podcasts ID (from Top Charts) to its RSS `feedUrl` and metadata. */
    suspend fun lookupByAppleId(appleId: String): PodcastSearchResultDto? {
        val clean = appleId.trim()
        if (clean.isBlank()) return null
        val url = ITUNES_LOOKUP_URL.toHttpUrl().newBuilder()
            .addQueryParameter("id", clean)
            .addQueryParameter("entity", "podcast")
            .build()
            .toString()
        return withContext(Dispatchers.IO) {
            fetchJson(url)?.let(::parseItunesResults)?.firstOrNull { !it.feedUrl.isNullOrBlank() }
        }
    }

    private fun fetchJson(url: String): JsonObject? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body.string()
                if (body.isBlank()) return null
                NetworkJson.parseToJsonElement(body).jsonObject
            }
        } catch (e: IOException) {
            Log.d(TAG, "Public podcast catalog request failed", e)
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Public podcast catalog parse failed", e)
            null
        }
    }

    companion object {
        private const val TAG = "PublicPodcastCatalog"
        private const val TOP_CHARTS_URL =
            "https://rss.marketingtools.apple.com/api/v2/us/podcasts/top/25/podcasts.json"
        private const val ITUNES_SEARCH_URL = "https://itunes.apple.com/search"
        private const val ITUNES_LOOKUP_URL = "https://itunes.apple.com/lookup"

        fun parseTopCharts(root: JsonObject): List<PodcastSearchResultDto> {
            val feed = root["feed"] as? JsonObject ?: return emptyList()
            val results = feed["results"] as? JsonArray ?: return emptyList()
            return results.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj.str("id")
                val name = obj.str("name")
                if (name.isBlank()) return@mapNotNull null
                val rawArt = obj.str("artworkUrl100")
                val highResArt = rawArt.replace("100x100bb", "600x600bb")
                PodcastSearchResultDto(
                    id = id,
                    appleId = id,
                    name = name,
                    author = obj.str("artistName").ifBlank { null },
                    artworkUrl = highResArt.ifBlank { null },
                    url = obj.str("url").ifBlank { null },
                )
            }
        }

        fun parseItunesResults(root: JsonObject): List<PodcastSearchResultDto> {
            val results = root["results"] as? JsonArray ?: return emptyList()
            return results.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val name = obj.str("collectionName").ifBlank { obj.str("trackName") }
                val feedUrl = obj.str("feedUrl")
                if (name.isBlank() || feedUrl.isBlank()) return@mapNotNull null
                val id = obj.str("collectionId").ifBlank { obj.str("trackId") }
                val art = obj.str("artworkUrl600").ifBlank { obj.str("artworkUrl100") }
                PodcastSearchResultDto(
                    id = id,
                    appleId = id,
                    name = name,
                    author = obj.str("artistName").ifBlank { null },
                    artworkUrl = art.ifBlank { null },
                    feedUrl = feedUrl,
                    url = obj.str("collectionViewUrl").ifBlank { feedUrl },
                )
            }
        }

        /** Parses Downtify's own `GET /api/podcasts/search?q=...` response (`{"results": [...]}`). */
        fun parseServerSearch(root: JsonObject): List<PodcastSearchResultDto> {
            val results = root["results"] as? JsonArray ?: return emptyList()
            return results.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val name = obj.str("name").ifBlank { obj.str("title").ifBlank { obj.str("collectionName") } }
                val feedUrl = obj.str("feed_url").ifBlank { obj.str("feedUrl").ifBlank { obj.str("url") } }
                if (name.isBlank() || feedUrl.isBlank()) return@mapNotNull null
                PodcastSearchResultDto(
                    id = obj.str("id").ifBlank { feedUrl },
                    name = name,
                    author = obj.str("author").ifBlank { obj.str("artist").ifBlank { obj.str("artistName") } }
                        .ifBlank { null },
                    artworkUrl = obj.str("artwork_url").ifBlank { obj.str("artworkUrl600") }.ifBlank { null },
                    feedUrl = feedUrl,
                    url = obj.str("source_url").ifBlank { feedUrl },
                )
            }
        }

        private fun JsonObject.str(key: String): String = when (val v = this[key]) {
            is JsonPrimitive -> v.contentOrNull.orEmpty().let { if (it == "null") "" else it }
            else -> ""
        }
    }
}
