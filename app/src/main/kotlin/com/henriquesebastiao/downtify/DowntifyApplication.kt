package com.henriquesebastiao.downtify

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.media3.cast.Cast
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.henriquesebastiao.downtify.core.data.charts.ChartsRepository
import com.henriquesebastiao.downtify.core.data.di.ApplicationScope
import com.henriquesebastiao.downtify.core.data.discover.DiscoverRepository
import com.henriquesebastiao.downtify.core.data.mixes.MixSaveRepository
import com.henriquesebastiao.downtify.core.data.offline.OfflineRepository
import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import com.henriquesebastiao.downtify.core.data.sync.SyncCoordinator
import com.henriquesebastiao.downtify.core.network.di.DefaultClient
import com.henriquesebastiao.downtify.ui.common.AppIconSwitcher
import com.henriquesebastiao.downtify.update.UpdateScheduler
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

@HiltAndroidApp
class DowntifyApplication :
    Application(),
    Configuration.Provider,
    SingletonImageLoader.Factory {

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var syncCoordinator: SyncCoordinator

    @Inject lateinit var offline: OfflineRepository

    @Inject lateinit var mixes: MixSaveRepository

    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var discover: DiscoverRepository

    @Inject lateinit var charts: ChartsRepository

    @Inject
    @ApplicationScope
    lateinit var appScope: CoroutineScope

    @Inject
    @DefaultClient
    lateinit var httpClient: Lazy<OkHttpClient>

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        runCatching { Cast.getSingletonInstance(this).initialize() }
        syncCoordinator.start()
        offline.start()
        mixes.start()
        UpdateScheduler.schedule(this)
        // Re-apply saved launcher icon alias after updates in case the package manager or launcher reset it.
        appScope.launch {
            runCatching { AppIconSwitcher.apply(this@DowntifyApplication, settings.settings.first().appIcon) }
        }
        // Asynchronously warm Discover and Charts caches once session/library are ready.
        appScope.launch { runCatching { charts.preload() } }
        appScope.launch { runCatching { discover.preload() } }
    }

    /** Covers load through the app's OkHttp client, so they carry the device token. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { httpClient.get() })) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, MEMORY_CACHE_PERCENT).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("covers")).maxSizeBytes(DISK_CACHE_BYTES).build() }
        .crossfade(true)
        .build()

    private companion object {
        const val MEMORY_CACHE_PERCENT = 0.2
        const val DISK_CACHE_BYTES = 256L * 1024 * 1024
    }
}
