package com.henriquesebastiao.downtify.core.data.podcasts

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.callServer
import com.henriquesebastiao.downtify.core.model.EpisodeProgress
import com.henriquesebastiao.downtify.core.model.PodcastEpisode
import com.henriquesebastiao.downtify.core.model.PodcastSearchResult
import com.henriquesebastiao.downtify.core.model.PodcastShow
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.PublicPodcastCatalog
import com.henriquesebastiao.downtify.core.network.dto.PodcastPlaybackRequest
import com.henriquesebastiao.downtify.core.network.dto.PodcastResolveRequest
import com.henriquesebastiao.downtify.core.network.dto.PodcastSearchResultDto
import com.henriquesebastiao.downtify.core.network.dto.PodcastSubscribeRequest
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import retrofit2.HttpException

/** A show with its episodes, newest first. */
data class ShowEpisodes(val show: PodcastShow, val episodes: List<PodcastEpisode>)

/**
 * The server's podcasts: the shows it's subscribed to, their episodes, and this
 * user's place in each. Discovery uses Apple's public podcast directory + Downtify's
 * `/api/podcasts/search`, and subscribing/removing uses the unlocked web session cookie.
 */
@Singleton
class PodcastsRepository @Inject constructor(
    private val sessions: SessionStore,
    private val apis: ApiFactory,
    private val publicCatalog: PublicPodcastCatalog,
) {
    private val latest = MutableStateFlow<Map<Long, PodcastEpisode>>(emptyMap())

    /**
     * The newest state of each episode this phone changed (progress, played, downloaded):
     * lists show it at once, before they fetch again.
     */
    val updated: StateFlow<Map<Long, PodcastEpisode>> = latest.asStateFlow()

    suspend fun shows(): ServerResult<List<PodcastShow>> =
        callServer(sessions, apis) { api -> api.podcastShows().map { it.toModel() } }

    /** Top podcasts chart from Apple's public unauthenticated RSS feed. */
    suspend fun topCharts(forceRefresh: Boolean = false): List<PodcastSearchResult> =
        publicCatalog.topCharts(forceRefresh).map { it.toModel() }

    /**
     * Searches podcasts. Uses Downtify's `GET /api/podcasts/search?q=...` when the user has an
     * active web session cookie, falling back seamlessly to Apple's public iTunes Search API so
     * category browsing and search always work even before signing in.
     */
    suspend fun search(query: String): List<PodcastSearchResult> {
        val clean = query.trim()
        if (clean.isBlank()) return emptyList()
        if (sessions.currentWebSessionCookie != null) {
            val serverResult = callServer(sessions, apis) { api ->
                PublicPodcastCatalog.parseServerSearch(api.searchPodcasts(clean))
            }
            if (serverResult is ServerResult.Ok && serverResult.value.isNotEmpty()) {
                return serverResult.value.map { it.toModel() }
            }
        }
        return publicCatalog.search(clean).map { it.toModel() }
    }

    /** Subscribes to a catalog/search result, resolving its RSS `feedUrl` from Apple ID if needed. */
    suspend fun subscribeItem(item: PodcastSearchResult): ServerResult<PodcastShow> {
        val resolved = if (!item.feedUrl.isNullOrBlank()) {
            item
        } else if (item.appleId.isNotBlank()) {
            publicCatalog.lookupByAppleId(item.appleId)?.toModel() ?: return ServerResult.Failed(null)
        } else {
            return subscribeUrl(item.subscribeUrl)
        }
        val feedUrl = resolved.feedUrl?.takeIf { it.isNotBlank() } ?: return ServerResult.Failed(null)
        val name = resolved.displayTitle.ifBlank { item.displayTitle }
        if (name.isBlank()) return subscribeUrl(feedUrl)
        return callServer(sessions, apis) { api ->
            api.subscribePodcast(
                PodcastSubscribeRequest(
                    feedUrl = feedUrl,
                    name = name,
                    author = resolved.displayAuthor.ifBlank { item.displayAuthor },
                    artworkUrl = (resolved.artworkUrl ?: item.artworkUrl).orEmpty(),
                    sourceUrl = resolved.url?.takeIf { it.isNotBlank() } ?: feedUrl,
                ),
            ).toModel()
        }
    }

    /** Resolves an arbitrary RSS feed URL or Spotify show link via the server, then subscribes. */
    suspend fun subscribeUrl(rawUrl: String): ServerResult<PodcastShow> {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return ServerResult.Failed(null)
        return callServer(sessions, apis) { api ->
            val info = api.resolvePodcast(PodcastResolveRequest(clean))
            val feedUrl = info.feedUrl.ifBlank { clean }
            val name = info.name.ifBlank { clean }
            api.subscribePodcast(
                PodcastSubscribeRequest(
                    feedUrl = feedUrl,
                    name = name,
                    author = info.author,
                    description = info.description,
                    artworkUrl = info.artworkUrl,
                    sourceUrl = info.sourceUrl.ifBlank { clean },
                ),
            ).toModel()
        }
    }

    suspend fun unsubscribe(showId: Long): ServerResult<Unit> = callServer(sessions, apis) { api ->
        val response = api.deletePodcastShow(showId)
        if (!response.isSuccessful) throw HttpException(response)
    }

    suspend fun episodes(showId: Long): ServerResult<ShowEpisodes> = callServer(sessions, apis) { api ->
        val answer = api.podcastEpisodes(showId)
        // What the server sends is newer than what this phone remembered.
        latest.update { it - answer.episodes.map { e -> e.id }.toSet() }
        ShowEpisodes(answer.show.toModel(), answer.episodes.map { it.toModel() })
    }

    /** Has the server download [episodeId] now (it answers when the file is there). */
    suspend fun download(episodeId: Long): ServerResult<PodcastEpisode> =
        callServer(sessions, apis, patient = true) { api -> api.downloadPodcastEpisode(episodeId).toModel() }
            .remember()

    /** Marks an episode played or unplayed by hand; unplayed also forgets the place in it. */
    suspend fun setPlayed(episodeId: Long, played: Boolean): ServerResult<PodcastEpisode> =
        callServer(sessions, apis) { api ->
            api.setPodcastPlayback(
                episodeId,
                PodcastPlaybackRequest(positionSeconds = if (played) null else 0.0, played = played),
            ).toModel()
        }.remember()

    /** Best effort, called every ~10 s of playback and on pause: a missed one only replays a few seconds. */
    suspend fun saveProgress(episodeId: Long, progress: EpisodeProgress): ServerResult<PodcastEpisode> =
        callServer(sessions, apis) { api ->
            api.setPodcastPlayback(
                episodeId,
                PodcastPlaybackRequest(progress.positionSeconds, progress.played.takeIf { it }),
            ).toModel()
        }.remember()

    private fun ServerResult<PodcastEpisode>.remember(): ServerResult<PodcastEpisode> {
        if (this is ServerResult.Ok) latest.update { it + (value.id to value) }
        return this
    }
}

private fun PodcastSearchResultDto.toModel() = PodcastSearchResult(
    id, appleId, name, title, author, artist, artworkUrl, feedUrl, url,
)
