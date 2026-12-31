package com.henriquesebastiao.downtify.core.model

/**
 * A song that isn't in the library, played in full from the server's
 * stream cache (`GET /api/stream/file`), never downloaded as a file.
 * Media ids look like `stream:{videoId}` — anything keyed by library
 * track (likes, lyrics, offline copies, listens) must skip them, the
 * way it skips podcast episodes ([EpisodeIds]).
 */
object StreamIds {
    private const val PREFIX = "stream:"

    fun mediaId(videoId: String): String = PREFIX + videoId

    fun isStream(mediaId: String?): Boolean = mediaId != null && mediaId.startsWith(PREFIX)

    fun videoIdOf(mediaId: String?): String? =
        if (isStream(mediaId)) mediaId!!.removePrefix(PREFIX).takeIf { it.isNotBlank() } else null
}

/** Resolving a song to the YouTube video the server streams. */
object StreamVideo {
    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")

    fun isVideoId(text: String): Boolean = VIDEO_ID.matches(text)

    /**
     * The video id to stream without asking the server: the song's own
     * when it comes from YouTube and carries one (`song_id` of a YouTube Music row),
     * or the `v` of a YouTube `watch` link it stands for. Null for non-YouTube sources
     * (such as Deezer or Spotify) so only a search by artist and title can find it.
     */
    fun videoIdOf(song: RemoteSong): String? {
        if (song.source == CatalogSource.YouTube && isVideoId(song.id)) return song.id
        if (!isYouTubeWatchUrl(song.url)) return null
        val query = song.url.substringAfter("?", "")
        val v = query.split("&").firstOrNull { it.startsWith("v=") }?.removePrefix("v=").orEmpty()
        return v.takeIf(::isVideoId)
    }

    private fun isYouTubeWatchUrl(url: String): Boolean {
        if (!url.contains("watch")) return false
        val host = url.substringAfter("://", "").substringBefore('/').substringBefore('?').lowercase()
        return host in YOUTUBE_HOSTS
    }

    private val YOUTUBE_HOSTS = setOf("music.youtube.com", "youtube.com", "www.youtube.com", "m.youtube.com")

    /** `/api/stream/file?video_id=…` on [baseUrl]: cached audio served by the server. */
    fun fileUrl(baseUrl: String, videoId: String): String =
        baseUrl.trimEnd('/') + "/api/stream/file?video_id=" + encodeSegment(videoId)

    private fun encodeSegment(value: String): String = java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
