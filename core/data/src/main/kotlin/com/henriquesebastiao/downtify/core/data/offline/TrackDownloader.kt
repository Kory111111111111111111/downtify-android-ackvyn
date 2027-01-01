package com.henriquesebastiao.downtify.core.data.offline

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Downloads one file, resuming its partial target with an HTTP Range request. */
class TrackDownloader(private val client: OkHttpClient) {
    // Unknown partials (including after process death) must restart rather than splice sources.
    private val validators = java.util.concurrent.ConcurrentHashMap<String, String>()

    sealed interface Result {
        data class Complete(val bytes: Long, val etag: String? = null) : Result
        data object Gone : Result
        data class Failed(val status: Int?, val cause: IOException? = null) : Result
    }

    suspend fun download(url: String, part: File, onProgress: (Long) -> Unit = {}): Result =
        download(url, FileTarget(part), onProgress)

    suspend fun download(url: String, part: OfflineTarget, onProgress: (Long) -> Unit = {}): Result =
        withContext(Dispatchers.IO) { attempt(url, part, onProgress, restarted = false) }

    private suspend fun attempt(
        url: String,
        part: OfflineTarget,
        onProgress: (Long) -> Unit,
        restarted: Boolean,
    ): Result {
        val key = "$url:${part.path}"
        val validator = validators[key]
        val from = if (validator != null) part.length() else 0L
        val request = Request.Builder().url(url)
            .apply {
                if (from > 0) {
                    header("Range", "bytes=$from-")
                    header("If-Range", requireNotNull(validator))
                }
            }
            .build()
        val call = client.newCall(request)
        val cancel = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        return try {
            call.execute().use { response ->
                handleResponse(response, part, Resume(key, validator, from), onProgress, restarted)
            }.also { result ->
                if (result is Result.Complete || result is Result.Gone) validators.remove(key)
            } ?: attempt(url, part, onProgress, restarted = true)
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            Result.Failed(null, e)
        } finally {
            cancel?.dispose()
        }
    }

    private data class Resume(val key: String, val validator: String?, val from: Long)

    private suspend fun handleResponse(
        response: Response,
        part: OfflineTarget,
        resume: Resume,
        onProgress: (Long) -> Unit,
        restarted: Boolean,
    ): Result? {
        if (response.code == HTTP_OK) rememberValidator(response, resume.key)
        return when {
            response.code == HTTP_NOT_FOUND || response.code == HTTP_GONE -> Result.Gone

            response.code == HTTP_RANGE_NOT_SATISFIABLE && !restarted -> {
                part.delete()
                null
            }

            response.code == HTTP_PARTIAL && canResume(response, resume) ->
                write(response, part, resume.from, onProgress)

            response.code == HTTP_PARTIAL && resume.from > 0 && !restarted -> {
                part.delete()
                validators.remove(resume.key)
                null
            }

            response.code == HTTP_OK -> write(response, part, 0, onProgress)

            else -> Result.Failed(response.code)
        }
    }

    private fun canResume(response: Response, resume: Resume): Boolean = resume.from > 0 &&
        resumesAt(response, resume.from) && response.header("ETag") == resume.validator

    private fun rememberValidator(response: Response, key: String) {
        val etag = response.header("ETag")?.takeUnless { it.startsWith("W/") }
        if (etag == null) validators.remove(key) else validators[key] = etag
    }

    private fun resumesAt(response: Response, from: Long): Boolean =
        response.header("Content-Range")?.startsWith("bytes $from-") == true

    private suspend fun write(response: Response, part: OfflineTarget, from: Long, onProgress: (Long) -> Unit): Result {
        val body = response.body
        val expected = body.contentLength().takeIf { it >= 0 }?.let { it + from }
        val written = part.outputStream(from > 0).use { out ->
            body.byteStream().use { input -> copy(input, out, from, onProgress) }
        }
        return if (expected != null && written != expected) {
            Result.Failed(null, IOException("Got $written of $expected bytes"))
        } else if (!OfflineFileHealth().usable(part, written)) {
            part.delete()
            Result.Failed(null, IOException("Downloaded audio is empty or has a zero-filled header"))
        } else {
            Result.Complete(written, response.header("ETag").takeIf { from == 0L })
        }
    }

    private suspend fun copy(input: InputStream, out: OutputStream, from: Long, onProgress: (Long) -> Unit): Long {
        val buffer = ByteArray(BUFFER_BYTES)
        var written = from
        var read = input.read(buffer)
        while (read >= 0) {
            currentCoroutineContext().ensureActive()
            out.write(buffer, 0, read)
            written += read
            onProgress(written)
            read = input.read(buffer)
        }
        return written
    }

    private class FileTarget(private val file: File) : OfflineTarget {
        override val path: String = file.path
        override fun length(): Long = file.length()
        override fun delete(): Boolean = !file.exists() || file.delete()
        override fun inputStream(): InputStream = FileInputStream(file)
        override fun outputStream(append: Boolean): OutputStream = FileOutputStream(file, append)
    }

    private companion object {
        const val HTTP_OK = 200
        const val HTTP_PARTIAL = 206
        const val HTTP_NOT_FOUND = 404
        const val HTTP_GONE = 410
        const val HTTP_RANGE_NOT_SATISFIABLE = 416
        const val BUFFER_BYTES = 64 * 1024
    }
}
