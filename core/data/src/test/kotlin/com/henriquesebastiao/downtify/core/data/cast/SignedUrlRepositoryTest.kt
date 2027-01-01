package com.henriquesebastiao.downtify.core.data.cast

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.DowntifyApi
import com.henriquesebastiao.downtify.core.network.dto.SignUrlsResponse
import com.henriquesebastiao.downtify.core.network.session.AuthInterceptor
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SignedUrlRepositoryTest {
    private val server = MockWebServer()
    private lateinit var session: Session
    private val sessions = mockk<SessionStore> { every { current } answers { this@SignedUrlRepositoryTest.session } }
    private val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(sessions)).build()
    private val repository = SignedUrlRepository(sessions, ApiFactory(client))
    private val item = SignableUrl("/api/v1/tracks/abc/stream", mapOf("format" to "aac"))
    private val expiry = System.currentTimeMillis() / 1000 + 3600

    @Before fun start() {
        server.start()
        session = Session(server.url("/proxy").toString(), "server", "Server", "device", "secret-token")
    }

    @After fun stop() = server.close()

    private fun response(url: String, expires: Long = expiry) =
        MockResponse.Builder().body("""{"urls":["$url"],"expires_at":$expires}""").build()

    private fun signed(path: String = item.path, extra: String = "format=aac") =
        "$path?$extra&exp=$expiry&kid=device&sig=signature"

    @Test fun `authenticated sign request and output retain proxy path`() = runTest {
        server.enqueue(response(signed()))
        val result = repository.sign(listOf(item)) as ServerResult.Ok
        assertEquals("${server.url("/proxy")}${signed()}", result.value.urls.single())
        assertEquals(expiry, result.value.expiresAt)
        assertFalse(result.value.toString().contains("signature"))
        val request = server.takeRequest()
        assertEquals("/proxy/api/v1/sign", request.url.encodedPath)
        assertEquals("Bearer secret-token", request.headers["Authorization"])
        assertEquals("POST", request.method)
        assertEquals(
            """{"items":[{"path":"/api/v1/tracks/abc/stream","params":{"format":"aac"}}],"ttl":3600}""",
            request.body?.utf8(),
        )
        assertFalse(result.value.urls.single().contains("secret-token"))
    }

    @Test fun `invalid and unsupported requests never reach server`() = runTest {
        val invalid = listOf(
            SignableUrl("/api/stream/file"),
            SignableUrl("//evil/cover"),
            SignableUrl("/downloads/../secret"),
            SignableUrl("/downloads/a\nfile"),
            SignableUrl("/cover", mapOf("sig" to "x")),
        )
        invalid.forEach { assertTrue(repository.sign(listOf(it)) is ServerResult.Failed) }
        assertTrue(repository.sign(emptyList()) is ServerResult.Failed)
        assertTrue(repository.sign(listOf(item), 59) is ServerResult.Failed)
        assertEquals(0, server.requestCount)
    }

    @Test fun `rejects untrusted or mismatched responses`() = runTest {
        val invalid = listOf(
            "https://evil.test/x?${signed().substringAfter('?')}",
            "//evil.test/x?sig=x",
            signed("/api/v1/tracks/other/stream"),
            signed(extra = "format=mp3"),
            signed() + "&format=aac",
            signed().replace("kid=device", "kid=other"),
            signed().replace("sig=signature", "sig=secret-token"),
            signed() + "#fragment",
        )
        invalid.forEach { url ->
            server.enqueue(response(url))
            assertTrue("accepted $url", repository.sign(listOf(item)) is ServerResult.Failed)
        }
        server.enqueue(MockResponse.Builder().body("""{"urls":[],"expires_at":$expiry}""").build())
        assertTrue(repository.sign(listOf(item)) is ServerResult.Failed)
        server.enqueue(response(signed(), 1))
        assertTrue(repository.sign(listOf(item)) is ServerResult.Failed)
    }

    @Test fun `podcast paths are encoded in returned URL`() = runTest {
        val podcast = SignableUrl("/downloads/Podcasts/My show.mp3")
        server.enqueue(response("${podcast.path}?exp=$expiry&kid=device&sig=signature"))
        val result = repository.sign(listOf(podcast)) as ServerResult.Ok
        assertTrue(result.value.urls.single().contains("/proxy/downloads/Podcasts/My%20show.mp3?"))
    }

    @Test fun `decoded question marks and hashes in podcast filenames are signed and encoded`() = runTest {
        val podcast = SignableUrl("/downloads/Podcasts/What? #1%.mp3")
        server.enqueue(response("${podcast.path}?exp=$expiry&kid=device&sig=signature"))

        val result = repository.sign(listOf(podcast)) as ServerResult.Ok
        assertEquals(
            "${server.url("/proxy")}/downloads/Podcasts/What%3F%20%231%25.mp3?" +
                "exp=$expiry&kid=device&sig=signature",
            result.value.urls.single(),
        )
        assertEquals(
            """{"items":[{"path":"/downloads/Podcasts/What? #1%.mp3","params":{}}],"ttl":3600}""",
            server.takeRequest().body?.utf8(),
        )
        server.enqueue(MockResponse.Builder().code(200).build())
        OkHttpClient().newCall(Request.Builder().url(result.value.urls.single()).build()).execute().close()
        val receiverRequest = server.takeRequest()
        assertEquals("/proxy/downloads/Podcasts/What%3F%20%231%25.mp3", receiverRequest.url.encodedPath)
        assertEquals("signature", receiverRequest.url.queryParameter("sig"))
        assertEquals(null, receiverRequest.headers["Authorization"])
    }

    @Test fun `special filename responses must match exact requested path and safe query`() = runTest {
        val podcast = SignableUrl("/downloads/Podcasts/What? #1.mp3")
        val query = "exp=$expiry&kid=device&sig=signature"
        listOf(
            "/downloads/Podcasts/What? #2.mp3?$query",
            "/downloads/Podcasts/What%3F%20%231.mp3?$query",
            "${podcast.path}?$query#fragment",
            "${podcast.path}?$query&kid=device",
        ).forEach { returned ->
            server.enqueue(response(returned))
            assertTrue(repository.sign(listOf(podcast)) is ServerResult.Failed)
        }
    }

    @Test fun `server errors and malformed responses do not expose response bodies`() = runTest {
        server.enqueue(MockResponse.Builder().code(403).body("secret-token").build())
        assertEquals(ServerResult.Failed(403), repository.sign(listOf(item)))
        server.enqueue(MockResponse.Builder().body("not json secret-token").build())
        assertEquals(ServerResult.Failed(null), repository.sign(listOf(item)))
    }

    @Test fun `discard response after pairing changes`() = runTest {
        val api = mockk<DowntifyApi>()
        val factory = mockk<ApiFactory> { every { create(any()) } returns api }
        coEvery { api.signUrls(any()) } answers {
            session = session.copy(deviceId = "another-device", token = "another-token")
            SignUrlsResponse(listOf(signed()), expiry)
        }
        assertEquals(ServerResult.Failed(null), SignedUrlRepository(sessions, factory).sign(listOf(item)))
    }
}
