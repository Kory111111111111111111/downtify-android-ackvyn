package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.session.AuthInterceptor
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.network.session.WebSessionInterceptor
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebSessionInterceptorTest {
    @Test
    fun cookieStaysOnServerAcrossRedirects() {
        MockWebServer().use { server ->
            MockWebServer().use { other ->
                server.start()
                other.start()
                val store = sessions(server)
                server.enqueue(redirect(server.url("/downtify/api/stats/next").toString()))
                server.enqueue(redirect(other.url("/downtify/api/stats").toString()))
                other.enqueue(MockResponse.Builder().code(200).build())

                execute(store, server.url("/downtify/api/stats").toString())

                assertEquals("downtify_session=web-secret", server.takeRequest().headers["Cookie"])
                assertEquals("downtify_session=web-secret", server.takeRequest().headers["Cookie"])
                assertNull(other.takeRequest().headers["Cookie"])
            }
        }
    }

    @Test
    fun cookieDoesNotEscapeBasePath() {
        MockWebServer().use { server ->
            server.start()
            val store = sessions(server)
            server.enqueue(redirect(server.url("/api/stats").toString()))
            server.enqueue(MockResponse.Builder().code(200).build())
            execute(store, server.url("/downtify/api/stats").toString())
            assertEquals("downtify_session=web-secret", server.takeRequest().headers["Cookie"])
            assertNull(server.takeRequest().headers["Cookie"])
        }
    }

    @Test
    fun explicitAccountTokenIsNotReplacedWithCookie() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(200).build())
            execute(sessions(server), server.url("/downtify/api/stats").toString(), "Bearer captured-token")
            val request = server.takeRequest()
            assertNull(request.headers["Cookie"])
            assertEquals("Bearer captured-token", request.headers["Authorization"])
        }
    }

    @Test
    fun expiredWebCookieDoesNotRevokeDevice() {
        MockWebServer().use { server ->
            server.start()
            val store = sessions(server)
            server.enqueue(MockResponse.Builder().code(401).build())
            execute(store, server.url("/downtify/api/stats").toString())
            verify(exactly = 1) { store.clearWebSessionCookie() }
            verify(exactly = 0) { store.onRevoked(any()) }
        }
    }

    @Test
    fun serverUnauthorizedStillRevokesDevice() {
        MockWebServer().use { server ->
            server.start()
            val store = sessions(server)
            server.enqueue(MockResponse.Builder().code(401).build())
            execute(store, server.url("/downtify/api/v1/library").toString())
            assertEquals("Bearer device-secret", server.takeRequest().headers["Authorization"])
            verify(exactly = 1) { store.onRevoked("device-secret") }
        }
    }

    @Test
    fun capturedCurrentTokenUnauthorizedStillRevokesDevice() {
        MockWebServer().use { server ->
            server.start()
            val store = sessions(server)
            server.enqueue(MockResponse.Builder().code(401).build())
            execute(store, server.url("/downtify/api/v1/listens").toString(), "Bearer device-secret")
            verify(exactly = 1) { store.onRevoked("device-secret") }
        }
    }

    @Test
    fun previousAccountTokenUnauthorizedCannotRevokeCurrentDevice() {
        MockWebServer().use { server ->
            server.start()
            val store = sessions(server)
            server.enqueue(MockResponse.Builder().code(401).build())
            execute(store, server.url("/downtify/api/v1/listens").toString(), "Bearer previous-account")
            assertEquals("Bearer previous-account", server.takeRequest().headers["Authorization"])
            verify(exactly = 0) { store.onRevoked(any()) }
        }
    }

    @Test
    fun serverLoginStillCapturesWebCookie() {
        MockWebServer().use { server ->
            server.start()
            val store = sessions(server)
            server.enqueue(
                MockResponse.Builder().code(200)
                    .addHeader("Set-Cookie", "downtify_session=new-cookie; HttpOnly")
                    .build(),
            )
            execute(store, server.url("/downtify/api/auth/login").toString())
            verify(exactly = 1) { store.setWebSessionCookie("new-cookie") }
            verify(exactly = 0) { store.onRevoked(any()) }
        }
    }

    @Test
    fun redirectedForeignUnauthorizedCannotRevokeDevice() {
        MockWebServer().use { server ->
            MockWebServer().use { other ->
                server.start()
                other.start()
                val store = sessions(server)
                server.enqueue(redirect(other.url("/denied").toString()))
                other.enqueue(MockResponse.Builder().code(401).build())
                execute(store, server.url("/downtify/api/v1/library").toString())
                assertEquals("Bearer device-secret", server.takeRequest().headers["Authorization"])
                assertNull(other.takeRequest().headers["Authorization"])
                verify(exactly = 0) { store.onRevoked(any()) }
            }
        }
    }

    @Test
    fun foreignRedirectCannotSetServerSessionCookie() {
        MockWebServer().use { server ->
            MockWebServer().use { other ->
                server.start()
                other.start()
                val store = sessions(server)
                server.enqueue(redirect(other.url("/login").toString()))
                other.enqueue(
                    MockResponse.Builder().code(200)
                        .addHeader("Set-Cookie", "downtify_session=foreign-cookie; HttpOnly")
                        .build(),
                )
                execute(store, server.url("/downtify/api/auth/login").toString())
                verify(exactly = 0) { store.setWebSessionCookie(any()) }
            }
        }
    }

    private fun sessions(server: MockWebServer): SessionStore = mockk(relaxed = true) {
        every { current } returns Session(
            server.url("/downtify").toString(),
            "server",
            "Music",
            "phone",
            "device-secret",
        )
        every { currentWebSessionCookie } returns "web-secret"
    }

    private fun execute(store: SessionStore, url: String, authorization: String? = null) {
        val auth = AuthInterceptor(store)
        val client = OkHttpClient.Builder()
            .addInterceptor(auth)
            .addNetworkInterceptor(WebSessionInterceptor(store, auth))
            .build()
        val request = Request.Builder().url(url).apply {
            authorization?.let { header("Authorization", it) }
        }.build()
        client.newCall(request).execute().close()
    }

    private fun redirect(url: String) = MockResponse.Builder().code(302).addHeader("Location", url).build()
}
