package com.henriquesebastiao.downtify.update

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.henriquesebastiao.downtify.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class ReleaseInfo(
    val version: String,
    val tagName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkUrl: String?,
    val apkSizeBytes: Long,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val currentVersion: String) : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(val release: ReleaseInfo, val progress: Float) : UpdateState
    data class ReadyToInstall(val release: ReleaseInfo, val apkFile: File) : UpdateState
    data class Error(val message: String) : UpdateState
}

sealed interface ReleaseHistoryState {
    data object Idle : ReleaseHistoryState
    data object Loading : ReleaseHistoryState
    data class Loaded(val releases: List<ReleaseInfo>) : ReleaseHistoryState
    data object Error : ReleaseHistoryState
}

/**
 * Checks the fork's GitHub Releases API for newer APKs, downloads them into app cache with
 * progress updates, and builds a FileProvider install intent. Uses a dedicated clean OkHttpClient
 * so Downtify server auth tokens are never sent to GitHub.
 */
@Singleton
class AppUpdateManager @Inject constructor(@ApplicationContext private val context: Context) {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(DOWNLOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addNetworkInterceptor { chain ->
            if (!isAllowedUpdateUrl(chain.request().url)) throw IOException("Untrusted update URL")
            chain.proceed(chain.request())
        }
        .build()

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _history = MutableStateFlow<ReleaseHistoryState>(ReleaseHistoryState.Idle)
    val history: StateFlow<ReleaseHistoryState> = _history.asStateFlow()

    suspend fun loadReleaseHistory(endpointUrl: String = ALL_RELEASES_URL) {
        if (_history.value is ReleaseHistoryState.Loading) return
        _history.value = ReleaseHistoryState.Loading
        _history.value = try {
            val releases = withContext(Dispatchers.IO) { fetchReleases(endpointUrl) }
            ReleaseHistoryState.Loaded(releases)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ReleaseHistoryState.Error
        }
    }

    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME,
        endpointUrl: String = LATEST_RELEASE_URL,
    ): UpdateState {
        _state.value = UpdateState.Checking
        return try {
            val release = withContext(Dispatchers.IO) { fetchLatestRelease(endpointUrl) }
            val result = if (release != null && AppVersion.isNewer(release.tagName, currentVersion)) {
                val cached = cachedApkFor(release.version)
                if (withContext(Dispatchers.IO) { isCachedUpdateReady(cached, release) }) {
                    UpdateState.ReadyToInstall(release, cached)
                } else {
                    UpdateState.Available(release)
                }
            } else {
                UpdateState.UpToDate(currentVersion)
            }
            _state.value = result
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: IOException) {
            val err = UpdateState.Error(e.message ?: "Network error")
            _state.value = err
            err
        } catch (e: IllegalArgumentException) {
            val err = UpdateState.Error(e.message ?: "Invalid release data")
            _state.value = err
            err
        }
    }

    suspend fun downloadUpdate(release: ReleaseInfo): UpdateState {
        val url = release.apkUrl ?: run {
            val err = UpdateState.Error("No APK attached to ${release.tagName}")
            _state.value = err
            return err
        }
        _state.value = UpdateState.Downloading(release, 0f)
        return try {
            val target = withContext(Dispatchers.IO) { downloadIntoCache(release, url) }
            val ready = UpdateState.ReadyToInstall(release, target)
            _state.value = ready
            ready
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: IOException) {
            val err = UpdateState.Error(e.message ?: "Download failed")
            _state.value = err
            err
        }
    }

    private fun isCachedUpdateReady(file: File, release: ReleaseInfo): Boolean {
        if (!file.isFile) return false
        if (release.apkSizeBytes > 0 && file.length() != release.apkSizeBytes) return false
        return runCatching { validateUpdateApk(context, file) }.isSuccess
    }

    private fun downloadIntoCache(release: ReleaseInfo, url: String): File {
        if (!isReleaseAssetUrl(url.toHttpUrlOrNull())) throw IOException("Untrusted update URL")
        val dest = cachedApkFor(release.version)
        val dir = updatesDir()
        dir.listFiles()?.forEach { it.delete() }
        val temp = File(dir, "${dest.name}.part")
        try {
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body
                val total = body.contentLength().takeIf { it > 0 } ?: release.apkSizeBytes
                body.byteStream().use { copyDownload(it, temp, total, release) }
            }
            validateDownloadedApk(temp, release)
            if (!temp.renameTo(dest)) temp.copyTo(dest, overwrite = true)
            return dest
        } finally {
            temp.delete()
        }
    }

    private fun validateDownloadedApk(file: File, release: ReleaseInfo) {
        if (release.apkSizeBytes > 0 && file.length() != release.apkSizeBytes) {
            throw IOException("Incomplete update download")
        }
        validateUpdateApk(context, file)
    }

    private fun copyDownload(input: InputStream, temp: File, total: Long, release: ReleaseInfo) {
        var downloaded = 0L
        var lastEmitted = -1f
        temp.outputStream().use { output ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                downloaded += read
                val progress = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else -1f
                if (progress < 0f || progress - lastEmitted >= PROGRESS_STEP || progress >= 1f) {
                    lastEmitted = progress
                    _state.value = UpdateState.Downloading(release, progress)
                }
            }
        }
    }

    fun canRequestPackageInstalls(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openUnknownSourcesSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun buildInstallIntent(apkFile: File): Intent {
        if (apkFile.canonicalFile.parentFile != updatesDir().canonicalFile) {
            throw IOException("Update is outside the update cache")
        }
        validateUpdateApk(context, apkFile)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun lastNotifiedTag(): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST_NOTIFIED, null)

    fun markNotified(tagName: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LAST_NOTIFIED, tagName)
            .apply()
    }

    private fun fetchLatestRelease(endpointUrl: String): ReleaseInfo? {
        val request = Request.Builder()
            .url(endpointUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == HTTP_NOT_FOUND) return null
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val text = response.body.string()
            return parseReleaseJson(text)
        }
    }

    private fun fetchReleases(endpointUrl: String): List<ReleaseInfo> {
        val request = Request.Builder()
            .url(endpointUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == HTTP_NOT_FOUND) return emptyList()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val arr = Json.parseToJsonElement(response.body.string()).jsonArray
            return arr.mapNotNull { el ->
                runCatching { parseReleaseObject(el.jsonObject) }.getOrNull()
            }
        }
    }

    private fun updatesDir(): File = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }

    private fun cachedApkFor(version: String): File {
        if (!version.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]*"))) throw IOException("Invalid release version")
        return File(updatesDir(), "downtify-$version.apk")
    }

    companion object {
        const val LATEST_RELEASE_URL =
            "https://api.github.com/repos/Kory111111111111111111/downtify-android-ackvyn/releases/latest"
        const val ALL_RELEASES_URL =
            "https://api.github.com/repos/Kory111111111111111111/downtify-android-ackvyn/releases?per_page=25"
        private const val USER_AGENT = "Downtify-Android"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val UPDATES_DIR = "updates"
        private const val PREFS = "app_updates"
        private const val KEY_LAST_NOTIFIED = "last_notified_tag"
        private const val TIMEOUT_SECONDS = 15L
        private const val DOWNLOAD_TIMEOUT_SECONDS = 120L
        private const val BUFFER_SIZE = 16 * 1024
        private const val PROGRESS_STEP = 0.02f
        private const val HTTP_NOT_FOUND = 404
        private const val RELEASE_REPO = "Kory111111111111111111/downtify-android-ackvyn"

        private fun isSafeHttps(url: HttpUrl): Boolean = url.isHttps && url.port == 443 &&
            listOf(url.username, url.password).all { it.isEmpty() }

        internal fun isReleaseAssetUrl(url: HttpUrl?): Boolean {
            if (url == null || !isSafeHttps(url)) return false
            return url.host == "github.com" && url.encodedPath.startsWith("/$RELEASE_REPO/releases/download/")
        }

        internal fun isAllowedUpdateUrl(url: HttpUrl): Boolean {
            if (!isSafeHttps(url)) return false
            return when (url.host) {
                "github.com" -> isReleaseAssetUrl(url)

                "api.github.com" -> url.encodedPath in setOf(
                    "/repos/$RELEASE_REPO/releases",
                    "/repos/$RELEASE_REPO/releases/latest",
                )

                "release-assets.githubusercontent.com", "objects.githubusercontent.com" ->
                    url.encodedPath.startsWith("/github-production-release-asset/")

                else -> false
            }
        }

        internal fun parseReleaseJson(raw: String): ReleaseInfo? =
            parseReleaseObject(Json.parseToJsonElement(raw).jsonObject)

        internal fun parseReleaseObject(root: JsonObject): ReleaseInfo? {
            val tagName = root["tag_name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val version = tagName.removePrefix("v").removePrefix("V")
            val body = root["body"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val apkAsset = root["assets"]?.jsonArray
                ?.mapNotNull { it as? JsonObject }
                ?.firstOrNull { asset ->
                    asset["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk", ignoreCase = true) == true
                }
            val apkUrl = apkAsset?.get("browser_download_url")?.jsonPrimitive?.contentOrNull
            val apkSize = apkAsset?.get("size")?.jsonPrimitive?.longOrNull ?: 0L
            return ReleaseInfo(
                version = version,
                tagName = tagName,
                releaseNotes = body,
                htmlUrl = htmlUrl,
                apkUrl = apkUrl,
                apkSizeBytes = apkSize,
            )
        }
    }
}
