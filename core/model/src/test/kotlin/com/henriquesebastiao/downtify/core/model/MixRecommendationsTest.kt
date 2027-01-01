package com.henriquesebastiao.downtify.core.model

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MixRecommendationsTest {
    private fun song(id: String, artist: String = "Artist $id", title: String = "Song $id") = RemoteSong(
        id, title, listOf(artist), "", "", 200, "", CatalogSource.YouTube, "", "", "{}",
    )

    @Test
    fun `interleaves seeds instead of letting the first seed fill the mix`() {
        val pages = listOf(listOf(song("a"), song("c")), listOf(song("b"), song("d")))
        assertEquals(listOf("a", "b", "c", "d"), MixRecommendations.select(pages, 10).map { it.id })
        assertEquals(listOf("a", "b"), MixRecommendations.select(pages, 2).map { it.id })
    }

    @Test
    fun `deduplicates provider identity and the same artist title across providers`() {
        val a = song("a", "Artist", "Title")
        val duplicate = song("b", " ARTIST ", " title ").copy(source = CatalogSource.Deezer)
        val otherVersion = song("c", "Artist", "Title live")
        val result = MixRecommendations.select(listOf(listOf(a, a, duplicate, otherVersion)), 30)
        assertEquals(listOf("a", "c"), result.map { it.id })
    }

    @Test
    fun `bounds artist repetition and ignores malformed entries`() {
        val songs = (1..40).map { song("$it", if (it <= 10) "Same" else "Artist $it") }
        val result = MixRecommendations.select(listOf(songs + song("", "", "")), 1_000)
        assertEquals(30, result.size)
        assertEquals(3, result.count { it.artist == "Same" })
        assertTrue(MixRecommendations.select(emptyList(), 30).isEmpty())
    }

    @Test
    fun `deduplication is independent of the phone language`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"))
            val songs = listOf(song("one", "INDIE", "TITLE"), song("two", "indie", "title"))
            assertEquals(1, MixRecommendations.select(listOf(songs), 10).size)
        } finally {
            Locale.setDefault(previous)
        }
    }
}
