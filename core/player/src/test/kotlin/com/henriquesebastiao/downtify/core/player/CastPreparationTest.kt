package com.henriquesebastiao.downtify.core.player

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.cast.SignableUrl
import com.henriquesebastiao.downtify.core.data.cast.SignedUrlRepository
import com.henriquesebastiao.downtify.core.data.cast.SignedUrls
import com.henriquesebastiao.downtify.core.model.PlaybackSnapshot
import com.henriquesebastiao.downtify.core.model.SavedPlaybackItem
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.session.AuthInterceptor
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CastPreparationTest {
    private val track = SavedPlaybackItem("track 1", "Song", "Artist")
    private val episode = SavedPlaybackItem(
        "episode:42",
        "Episode",
        "Show",
        episodeId = 42,
        showId = 7,
        episodeFile = "Podcasts/a?#1.mp3",
    )

    private fun snapshot(vararg items: SavedPlaybackItem) = PlaybackSnapshot(items.toList(), 0, 123)

    @Test fun `prepares tracks and podcasts while retaining the logical queue`() = runTest {
        var paths = emptyList<SignableUrl>()
        val preparation = CastPreparation(sign = {
            paths = it
            ServerResult.Ok(SignedUrls(listOf("https://host/a?exp=300", "https://host/b?exp=200"), 400))
        }, nowSeconds = { 100 })
        val queue = snapshot(track, episode)
        val ready = preparation.prepare(queue) as CastPreparation.Result.Ready
        assertEquals(
            listOf(SignableUrl("/api/v1/tracks/track 1/stream"), SignableUrl("/downloads/Podcasts/a?#1.mp3")),
            paths,
        )
        assertEquals(200, ready.expiresAt)
        assertFalse(ready.toString().contains("https://"))
    }

    @Test fun `signs library cover urls alongside stream urls when hasCover is true`() = runTest {
        var paths = emptyList<SignableUrl>()
        val preparation = CastPreparation(sign = {
            paths = it
            ServerResult.Ok(
                SignedUrls(
                    listOf("https://host/stream?exp=300", "https://host/cover?exp=250"),
                    400,
                ),
            )
        }, nowSeconds = { 100 })
        val covered = track.copy(hasCover = true)
        val ready = preparation.prepare(snapshot(covered)) as CastPreparation.Result.Ready
        assertEquals(
            listOf(
                SignableUrl("/api/v1/tracks/track 1/stream"),
                SignableUrl("/api/v1/tracks/track 1/cover", mapOf("size" to "600")),
            ),
            paths,
        )
        assertEquals(listOf("https://host/stream?exp=300"), ready.urls)
        assertEquals(listOf("https://host/cover?exp=250"), ready.coverUrls)
        assertEquals(250, ready.expiresAt)
    }

    @Test fun `podcast decoded delimiters survive signer and reach receiver encoded`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val session = Session(server.url("/proxy").toString(), "server", "Server", "device", "secret-token")
            val sessions = mockk<SessionStore> { every { current } returns session }
            val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(sessions)).build()
            val signer = SignedUrlRepository(sessions, ApiFactory(client))
            val expiry = System.currentTimeMillis() / 1000 + 3600
            val path = "/downloads/Podcasts/What? #1%.mp3"
            server.enqueue(
                MockResponse.Builder().body(
                    """{"urls":["$path?exp=$expiry&kid=device&sig=signature"],"expires_at":$expiry}""",
                ).build(),
            )
            val preparation = CastPreparation(sign = { signer.sign(it) })
            val result = preparation.prepare(snapshot(episode.copy(episodeFile = "Podcasts/What? #1%.mp3")))
                as CastPreparation.Result.Ready
            assertEquals(
                """{"items":[{"path":"$path","params":{}}],"ttl":3600}""",
                server.takeRequest().body?.utf8(),
            )
            server.enqueue(MockResponse.Builder().build())
            OkHttpClient().newCall(Request.Builder().url(result.urls.single()).build()).execute().close()
            val request = server.takeRequest()
            assertEquals("/proxy/downloads/Podcasts/What%3F%20%231%25.mp3", request.url.encodedPath)
            assertEquals("signature", request.url.queryParameter("sig"))
            assertEquals(null, request.headers["Authorization"])
        } finally {
            server.close()
        }
    }

    @Test fun `unsupported queues are rejected before signing`() = runTest {
        var called = false
        val preparation = CastPreparation(sign = {
            called = true
            ServerResult.Unreachable
        })
        val stream = SavedPlaybackItem("stream:abc", "Stream", "Artist", videoId = "abc")
        assertEquals(CastPreparation.Result.Unsupported, preparation.prepare(snapshot(track, stream)))
        assertEquals(
            CastPreparation.Result.Unsupported,
            preparation.prepare(snapshot(episode.copy(episodeFile = "../x"))),
        )
        assertFalse(called)
    }

    @Test fun `failed or expired signing never returns receiver state`() = runTest {
        val failed = CastPreparation(sign = { ServerResult.Unreachable }, nowSeconds = { 100 })
        assertEquals(CastPreparation.Result.Failed, failed.prepare(snapshot(track)))
        val expired = CastPreparation(sign = {
            ServerResult.Ok(SignedUrls(listOf("https://host/a?exp=100"), 200))
        }, nowSeconds = { 100 })
        assertEquals(CastPreparation.Result.Failed, expired.prepare(snapshot(track)))
    }

    @Test fun `route change discards late signing and newer preparation supersedes older`() = runTest {
        val pending = CompletableDeferred<ServerResult<SignedUrls>>()
        val preparation = CastPreparation(sign = { pending.await() }, nowSeconds = { 100 })
        val first = async { preparation.prepare(snapshot(track)) }
        runCurrent()
        preparation.invalidate()
        pending.complete(ServerResult.Ok(SignedUrls(listOf("https://host/a?exp=200"), 200)))
        assertEquals(CastPreparation.Result.Stale, first.await())

        val gate = CompletableDeferred<ServerResult<SignedUrls>>()
        var calls = 0
        val another = CastPreparation(sign = {
            if (++calls == 1) gate.await() else ServerResult.Ok(SignedUrls(listOf("https://host/b?exp=200"), 200))
        }, nowSeconds = { 100 })
        val old = async { another.prepare(snapshot(track)) }
        runCurrent()
        assertTrue(another.prepare(snapshot(track)) is CastPreparation.Result.Ready)
        gate.complete(ServerResult.Unreachable)
        assertEquals(CastPreparation.Result.Stale, old.await())
    }
}
