package com.henriquesebastiao.downtify.core.data.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.henriquesebastiao.downtify.core.data.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Downloads the tracks the offline plan is missing, one after another, until
 * none are left. Promotes itself to a `dataSync` foreground service so large
 * queues are not killed by Android's 10-minute background job timeout.
 */
@HiltWorker
class OfflineSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val offline: OfflineRepository,
) : CoroutineWorker(context, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val remaining = offline.state.value?.plan?.toDownload?.size ?: 0
        return foregroundInfo(done = 0, total = remaining)
    }

    override suspend fun doWork(): Result {
        val handled = mutableSetOf<String>()
        val failed = mutableSetOf<String>()
        var completed = 0
        val initialTotal = offline.state.value?.plan?.toDownload?.size ?: 0
        trySetForeground(done = 0, total = initialTotal)
        var consecutiveFailures = 0
        while (!isStopped) {
            when (val step = offline.downloadNext(handled)) {
                is OfflineRepository.Step.Handled -> {
                    handled += step.trackId
                    completed++
                    consecutiveFailures = 0
                    trySetForeground(done = completed, total = initialTotal.coerceAtLeast(completed))
                }

                is OfflineRepository.Step.Failed -> {
                    handled += step.trackId
                    failed += step.trackId
                    consecutiveFailures++
                    if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) return stopAfterFailures()
                }

                OfflineRepository.Step.Done -> {
                    offline.setStopReason(if (failed.isEmpty()) DownloadStopReason.None else DownloadStopReason.Failed)
                    return Result.success()
                }

                OfflineRepository.Step.OutOfSpace -> {
                    offline.setStopReason(DownloadStopReason.OutOfSpace)
                    return Result.success()
                }

                OfflineRepository.Step.NoSession -> {
                    offline.setStopReason(DownloadStopReason.NoSession)
                    return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
                }
            }
        }
        return Result.retry()
    }

    private fun stopAfterFailures(): Result {
        offline.setStopReason(DownloadStopReason.Failed)
        return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun trySetForeground(done: Int, total: Int) {
        try {
            setForeground(foregroundInfo(done, total))
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            // Android 12+ may refuse foreground promotion if started from a restricted background state;
            // continue downloading inside the normal JobScheduler window rather than crashing.
            Log.w(TAG, "Could not promote offline downloads to foreground service", error)
        }
    }

    private fun foregroundInfo(done: Int, total: Int): ForegroundInfo {
        ensureChannel()
        val notification = if (Build.VERSION.SDK_INT >= 36) {
            buildLiveNotification(done, total)
        } else {
            buildLegacyNotification(done, total)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    @RequiresApi(36)
    private fun buildLiveNotification(done: Int, total: Int): Notification {
        val builder = Notification.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.offline_notification_title))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setColorized(false)
            .setCategory(Notification.CATEGORY_PROGRESS)
        builder.extras.putBoolean("android.requestPromotedOngoing", true)
        if (total > 0) {
            val clamped = done.coerceIn(0, total)
            builder
                .setContentText(applicationContext.getString(R.string.offline_notification_progress, clamped, total))
                .setShortCriticalText("$clamped/$total")
                .setStyle(
                    Notification.ProgressStyle()
                        .setStyledByProgress(true)
                        .setProgressSegments(listOf(Notification.ProgressStyle.Segment(total)))
                        .setProgress(clamped),
                )
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun buildLegacyNotification(done: Int, total: Int): Notification {
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.offline_notification_title))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        if (total > 0) {
            val clamped = done.coerceIn(0, total)
            builder
                .setContentText(applicationContext.getString(R.string.offline_notification_progress, clamped, total))
                .setProgress(total, clamped, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun ensureChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.offline_notification_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private companion object {
        const val TAG = "Offline"
        const val CHANNEL_ID = "offline-downloads-live"
        const val NOTIFICATION_ID = 4201
        const val MAX_ATTEMPTS = 8
        const val MAX_CONSECUTIVE_FAILURES = 3
    }
}
