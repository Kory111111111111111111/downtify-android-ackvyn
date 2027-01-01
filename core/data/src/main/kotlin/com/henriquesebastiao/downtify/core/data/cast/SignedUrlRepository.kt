package com.henriquesebastiao.downtify.core.data.cast

import android.util.Log
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.dto.SignUrlItem
import com.henriquesebastiao.downtify.core.network.dto.SignUrlsRequest
import com.henriquesebastiao.downtify.core.network.dto.SignUrlsResponse
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerializationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import retrofit2.HttpException

/** A server-relative, decoded path and its query parameters, without the proxy prefix. */
data class SignableUrl(val path: String, val params: Map<String, String> = emptyMap())

/** Signed URLs are bearer credentials; do not log or persist them. */
class SignedUrls(val urls: List<String>, val expiresAt: Long) {
    override fun toString(): String = "SignedUrls(urls=***, expiresAt=$expiresAt)"
}

@Singleton
class SignedUrlRepository @Inject constructor(private val sessions: SessionStore, private val apis: ApiFactory) {
    suspend fun sign(items: List<SignableUrl>, ttlSeconds: Int = DEFAULT_TTL): ServerResult<SignedUrls> {
        if (items.size !in 1..MAX_ITEMS || ttlSeconds !in MIN_TTL..MAX_TTL || items.any { !validItem(it) }) {
            return ServerResult.Failed(null)
        }
        val session = sessions.current ?: return ServerResult.Unreachable
        val base = (session.baseUrl.trimEnd('/') + "/").toHttpUrlOrNull() ?: return ServerResult.Failed(null)
        if (!validBase(base)) {
            return ServerResult.Failed(null)
        }
        return try {
            val answer = apis.create(session.baseUrl).signUrls(
                SignUrlsRequest(items.map { SignUrlItem(it.path, it.params) }, ttlSeconds),
            )
            validateResponse(base, session, items, answer)
        } catch (e: HttpException) {
            Log.w(TAG, "Cast URL signing rejected (HTTP ${e.code()})")
            ServerResult.Failed(e.code())
        } catch (e: SerializationException) {
            Log.w(TAG, "Invalid signing response (${e.javaClass.simpleName})")
            ServerResult.Failed(null)
        } catch (e: IOException) {
            Log.w(TAG, "Signing request failed (${e.javaClass.simpleName})")
            ServerResult.Unreachable
        }
    }

    private fun validateResponse(
        base: HttpUrl,
        session: Session,
        items: List<SignableUrl>,
        answer: SignUrlsResponse,
    ): ServerResult<SignedUrls> {
        if (sessions.current != session || answer.urls.size != items.size ||
            answer.expiresAt <= System.currentTimeMillis() / MILLIS_PER_SECOND
        ) {
            return ServerResult.Failed(null)
        }
        val urls = items.zip(answer.urls).map { (item, signed) ->
            validateUrl(base, item, signed, session.deviceId, session.token, answer.expiresAt)
                ?: return ServerResult.Failed(null)
        }
        return if (sessions.current != session) {
            ServerResult.Failed(null)
        } else {
            ServerResult.Ok(SignedUrls(urls, answer.expiresAt))
        }
    }

    private fun validBase(base: HttpUrl): Boolean =
        base.username.isEmpty() && base.password.isEmpty() && base.query == null && base.fragment == null

    private fun validateUrl(
        base: HttpUrl,
        item: SignableUrl,
        signed: String,
        deviceId: String,
        token: String,
        expiresAt: Long,
    ): String? {
        // The server returns the requested decoded path verbatim, followed by '?' and the query.
        // Split at that exact boundary: a filename itself may contain '?' or '#'.
        val prefix = item.path + "?"
        if (!signed.startsWith(prefix)) return null
        val query = signed.removePrefix(prefix)
        if (query.contains('#') || query.any { it.isISOControl() }) return null
        val url = base.newBuilder().addPathSegments(item.path.removePrefix("/"))
            .encodedQuery(query).build()
        if (!validQuery(url, item, deviceId, expiresAt)) return null
        if (containsToken(url, token)) return null
        return url.toString()
    }

    private fun validQuery(url: HttpUrl, item: SignableUrl, deviceId: String, expiresAt: Long): Boolean {
        val names = item.params.keys + SIGNATURE_PARAMS
        if (url.queryParameterNames != names || names.any { url.queryParameterValues(it).size != 1 }) return false
        if (item.params.any { (key, value) -> url.queryParameter(key) != value }) return false
        if (url.queryParameter("kid") != deviceId || url.queryParameter("sig").isNullOrBlank()) return false
        val exp = url.queryParameter("exp")?.toLongOrNull() ?: return false
        return exp > System.currentTimeMillis() / MILLIS_PER_SECOND && exp <= expiresAt
    }

    private fun containsToken(url: HttpUrl, token: String): Boolean = token.isBlank() ||
        url.toString().contains(token) || url.pathSegments.any { it.contains(token) } ||
        url.queryParameterNames.any { name ->
            name.contains(token) || url.queryParameter(name)?.contains(token) == true
        }

    private fun validItem(item: SignableUrl): Boolean = SIGNABLE_PREFIXES.any(item.path::startsWith) &&
        !item.path.contains("..") && !item.path.contains('\\') &&
        item.path.none { it.isISOControl() } &&
        item.params.keys.none { it in SIGNATURE_PARAMS }

    private companion object {
        const val DEFAULT_TTL = 3600
        const val MIN_TTL = 60
        const val MAX_TTL = 86400
        const val MAX_ITEMS = 500
        const val MILLIS_PER_SECOND = 1000
        const val TAG = "SignedUrlRepository"
        val SIGNATURE_PARAMS = setOf("exp", "kid", "sig")
        val SIGNABLE_PREFIXES = listOf("/api/v1/tracks/", "/downloads/", "/media/", "/cover", "/playlist-cover")
    }
}
