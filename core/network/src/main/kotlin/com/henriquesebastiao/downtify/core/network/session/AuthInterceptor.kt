package com.henriquesebastiao.downtify.core.network.session

import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Sends `Authorization: Bearer <token>` on every request to the paired server
 * (API, covers, audio, the WebSocket handshake) — and only to it, so the token
 * never leaks to another host. A `401` to a request that carried the token
 * means the phone was unpaired: the session is dropped.
 */
@Singleton
class AuthInterceptor @Inject constructor(private val store: SessionStore) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val session = store.current
        if (session == null || !belongsTo(request.url, session.baseUrl)) {
            return chain.proceed(request)
        }
        val explicitAuthorization = request.header(AUTHORIZATION)
        if (explicitAuthorization != null && explicitAuthorization != "Bearer ${session.token}") {
            return chain.proceed(request)
        }
        val path = request.url.encodedPath
        val signingIn = SIGN_IN_PATHS.any { path.endsWith(it) }
        val needsWebSession = requiresWebSession(request.method, path)
        val webCookie = if (needsWebSession) store.currentWebSessionCookie else null
        val useCookieOnly = explicitAuthorization == null && webCookie != null

        // Cookie auth is attached by the network interceptor separately on each redirect hop.
        val outbound = if (useCookieOnly) {
            request
        } else {
            request.newBuilder()
                .header(AUTHORIZATION, "Bearer ${session.token}")
                .build()
        }

        val response = chain.proceed(outbound)

        // Capture `downtify_session` cookie whenever the server issues one (e.g., `/api/auth/login`).
        if (signingIn && belongsTo(response.request.url, session.baseUrl)) {
            extractSessionCookie(response)?.let { store.setWebSessionCookie(it) }
        }

        handleUnauthorized(response, session, signingIn, useCookieOnly, request.method, path)
        return response
    }

    private fun handleUnauthorized(
        response: Response,
        session: Session,
        signingIn: Boolean,
        useCookieOnly: Boolean,
        method: String,
        path: String,
    ) {
        if (response.code == HTTP_UNAUTHORIZED && !signingIn && belongsTo(response.request.url, session.baseUrl)) {
            if (useCookieOnly) {
                // Only the web session cookie expired: keep the paired device token alive.
                store.clearWebSessionCookie()
            } else if (!requiresWebSession(method, path)) {
                store.onRevoked(session.token)
            }
        }
    }

    private fun extractSessionCookie(response: Response): String? {
        for (header in response.headers(SET_COOKIE)) {
            val pair = header.substringBefore(';').trim()
            if (pair.startsWith("$SESSION_COOKIE_NAME=")) {
                val value = pair.removePrefix("$SESSION_COOKIE_NAME=").trim()
                if (value.isNotEmpty() && !value.equals("deleted", ignoreCase = true)) {
                    return value
                }
            }
        }
        return null
    }

    internal fun requiresWebSession(method: String, path: String): Boolean {
        if (path.contains("/api/podcasts/search") ||
            path.contains("/api/podcasts/subscribe") ||
            path.contains("/api/podcasts/resolve")
        ) {
            return true
        }
        if (path.contains("/api/podcasts/shows/") && method != "GET") {
            return true
        }
        if (path.contains("/api/monitor/playlists") && method != "GET") {
            return true
        }
        if (path.contains("/api/stats")) {
            return true
        }
        return false
    }

    companion object {
        const val AUTHORIZATION = "Authorization"
        private const val SET_COOKIE = "Set-Cookie"
        private const val SESSION_COOKIE_NAME = "downtify_session"
        private const val HTTP_UNAUTHORIZED = 401
        private val SIGN_IN_PATHS = listOf("/api/auth/pair", "/api/auth/token", "/api/auth/login")

        /** Whether [url] is on the server at [baseUrl]: same scheme, host and port, under its path. */
        fun belongsTo(url: HttpUrl, baseUrl: String): Boolean {
            val base = baseUrl.toHttpUrlOrNull() ?: return false
            if (url.scheme != base.scheme || url.host != base.host || url.port != base.port) return false
            val basePath = base.encodedPath.trimEnd('/')
            return basePath.isEmpty() || url.encodedPath == basePath || url.encodedPath.startsWith("$basePath/")
        }
    }
}
