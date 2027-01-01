package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.model.StatsPeriod
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class StatsAndPodcastCatalogTest {

    @Test
    fun statsJsonParsesUpstreamStatsReportShape() {
        val raw = """
            {
              "days": 30,
              "from": "2026-12-01",
              "to": "2026-12-31",
              "unit": "day",
              "listening": {
                "plays": 42,
                "seconds": 9360,
                "tracks": 25,
                "artists": 12,
                "albums": 15,
                "top_artists": [
                  {"name": "Daft Punk", "plays": 14, "seconds": 3200}
                ],
                "top_tracks": [
                  {"title": "Aerodynamic", "artist": "Daft Punk", "album": "Discovery", "plays": 7, "seconds": 1400}
                ],
                "top_albums": [
                  {"name": "Discovery", "artist": "Daft Punk", "plays": 12, "seconds": 2800}
                ],
                "genres": [
                  {"name": "electronic", "plays": 20, "seconds": 4800}
                ]
              },
              "downloads": {"songs": 100, "bytes": 500000000},
              "series": []
            }
        """.trimIndent()

        val parsed = StatsJson.parse(StatsPeriod.Month, NetworkJson.parseToJsonElement(raw).jsonObject)

        assertFalse(parsed.isEmpty)
        assertEquals(42, parsed.totalPlays)
        assertEquals(9360L, parsed.totalListenSeconds)
        assertEquals(25, parsed.totalTracks)
        assertEquals(12, parsed.totalArtists)
        assertEquals(15, parsed.totalAlbums)
        assertEquals("Daft Punk", parsed.topArtists.single().name)
        assertEquals(14, parsed.topArtists.single().playCount)
        assertEquals(3200L, parsed.topArtists.single().durationSeconds)
        assertEquals("Aerodynamic", parsed.topTracks.single().name)
        assertEquals("Daft Punk", parsed.topTracks.single().subtitle)
        assertEquals("Discovery", parsed.topAlbums.single().name)
        assertEquals("electronic", parsed.topGenres.single().name)
    }

    @Test
    fun publicPodcastCatalogParsesAppleTopCharts() {
        val raw = """
            {
              "feed": {
                "results": [
                  {
                    "id": "1200361736",
                    "artistName": "The New York Times",
                    "name": "The Daily",
                    "artworkUrl100": "https://example.com/art/100x100bb.png",
                    "url": "https://podcasts.apple.com/us/podcast/the-daily/id1200361736"
                  }
                ]
              }
            }
        """.trimIndent()

        val items = PublicPodcastCatalog.parseTopCharts(NetworkJson.parseToJsonElement(raw).jsonObject)

        assertEquals(1, items.size)
        val first = items.single()
        assertEquals("1200361736", first.appleId)
        assertEquals("The Daily", first.displayTitle)
        assertEquals("The New York Times", first.displayAuthor)
        assertEquals("https://example.com/art/600x600bb.png", first.artworkUrl)
    }

    @Test
    fun publicPodcastCatalogParsesItunesAndServerSearch() {
        val itunes = """
            {
              "results": [
                {
                  "collectionId": 152249110,
                  "collectionName": "Radiolab",
                  "artistName": "WNYC Studios",
                  "artworkUrl600": "https://example.com/radiolab.jpg",
                  "feedUrl": "https://feeds.wnyc.org/radiolab"
                }
              ]
            }
        """.trimIndent()
        val itunesItems = PublicPodcastCatalog.parseItunesResults(NetworkJson.parseToJsonElement(itunes).jsonObject)
        assertEquals(1, itunesItems.size)
        assertEquals("https://feeds.wnyc.org/radiolab", itunesItems.single().feedUrl)

        val server = """
            {
              "results": [
                {
                  "name": "99% Invisible",
                  "author": "Roman Mars",
                  "feed_url": "https://feeds.simplecast.com/BqbsxVfO",
                  "artwork_url": "https://example.com/99pi.jpg"
                }
              ]
            }
        """.trimIndent()
        val serverItems = PublicPodcastCatalog.parseServerSearch(NetworkJson.parseToJsonElement(server).jsonObject)
        assertEquals(1, serverItems.size)
        assertEquals("99% Invisible", serverItems.single().displayTitle)
        assertEquals("https://feeds.simplecast.com/BqbsxVfO", serverItems.single().feedUrl)
    }
}
