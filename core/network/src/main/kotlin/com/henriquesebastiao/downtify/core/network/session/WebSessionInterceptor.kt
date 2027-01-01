package com.henriquesebastiao.downtify.core.network.session

import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.Interceptor
import okhttp3.Response

/** Network-level auth: redirects must recheck the destination before receiving a web cookie. */
@Singleton
class WebSessionInterceptor @Inject constructor(private val store: SessionStore, private val auth: AuthInterceptor) :
    Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val session = store.current
        val scoped = session != null && AuthInterceptor.belongsTo(request.url, session.baseUrl)
        val needsCookie = request.header(AuthInterceptor.AUTHORIZATION) == null &&
            auth.requiresWebSession(request.method, request.url.encodedPath)
        val cookie = if (scoped && needsCookie) {
            store.currentWebSessionCookie
        } else {
            null
        }
        // A redirect may copy the previous exchange's raw Cookie header. Remove our cookie
        // before deciding whether this particular destination may receive it again.
        val cookies = request.headers.values("Cookie").flatMap { it.split(';') }
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.substringBefore('=').trim() != "downtify_session" }
            .toMutableList()
        if (cookie != null) cookies += "downtify_session=$cookie"
        val outbound = request.newBuilder().removeHeader("Cookie").apply {
            if (cookies.isNotEmpty()) header("Cookie", cookies.joinToString("; "))
        }.build()
        return chain.proceed(outbound)
    }
}
