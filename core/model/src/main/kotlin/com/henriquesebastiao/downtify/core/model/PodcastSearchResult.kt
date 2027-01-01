package com.henriquesebastiao.downtify.core.model

/** A podcast directory item independent of the server's wire format. */
data class PodcastSearchResult(
    val id: String = "",
    val appleId: String = "",
    val name: String = "",
    val title: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val artworkUrl: String? = null,
    val feedUrl: String? = null,
    val url: String? = null,
) {
    val displayTitle: String get() = name.ifBlank { title.orEmpty() }
    val displayAuthor: String get() = author?.takeIf { it.isNotBlank() } ?: artist.orEmpty()
    val subscribeUrl: String get() = feedUrl?.takeIf { it.isNotBlank() } ?: url.orEmpty()
    val stableKey: String get() = feedUrl?.takeIf { it.isNotBlank() }
        ?: appleId.ifBlank { id.ifBlank { displayTitle } }
}
