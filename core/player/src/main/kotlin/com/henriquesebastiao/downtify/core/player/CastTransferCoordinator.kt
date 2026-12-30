package com.henriquesebastiao.downtify.core.player

import android.util.Log
import com.henriquesebastiao.downtify.core.model.PlaybackSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Logical state only: never populate the snapshot with signed receiver URLs. */
internal data class CastPlaybackState(val snapshot: PlaybackSnapshot, val playWhenReady: Boolean)

/** Owns signing jobs for a selected route. All methods and callbacks run on the player thread. */
internal class CastTransferCoordinator(
    private val preparation: CastPreparation,
    private val scope: CoroutineScope,
    private val currentState: () -> CastPlaybackState?,
    private val load: suspend (CastPreparation.Result.Ready, CastPlaybackState) -> Unit,
    private val fallback: () -> Unit,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
    private val window: CastQueueWindow = CastQueueWindow(),
) {
    private var selected = false
    private var operation: Job? = null
    private var revision = 0L

    /** Start or replace a transfer after the logical queue changes. */
    fun queueChanged() {
        if (!selected) return
        operation?.cancel()
        preparation.invalidate()
        val request = ++revision
        val current = currentState()?.snapshot?.validated()
        if (current == null) {
            // Selecting an output with nothing playing is valid. Wait for a queue change.
            return
        }
        operation = scope.launch {
            try {
                prepareAndLoad(current, request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (selected && revision == request) {
                    val detail = error.message?.takeIf { !it.contains("http", ignoreCase = true) }
                    fail("unexpected ${error.javaClass.simpleName}${detail?.let { ": $it" }.orEmpty()}")
                }
            }
        }
    }

    fun select() {
        selected = true
        queueChanged()
    }

    fun disconnect() {
        selected = false
        operation?.cancel()
        operation = null
        revision++
        preparation.invalidate()
    }

    private suspend fun prepareAndLoad(current: PlaybackSnapshot, request: Long) {
        val slice = window.sliceFor(current)
        when (val result = preparation.prepare(slice.snapshot)) {
            is CastPreparation.Result.Ready -> {
                if (!selected || revision != request) return
                val latest = currentState()
                val latestSnapshot = latest?.snapshot?.validated()
                if (latest == null || latestSnapshot == null) {
                    fail("queue disappeared while signing URLs")
                    return
                }
                if (latestSnapshot.items != current.items || latestSnapshot.index != current.index) {
                    queueChanged()
                    return
                }
                if (result.expiresAt <= nowSeconds()) {
                    fail("signed URLs expired before receiver load")
                    return
                }
                // No suspension between reading the receiver and the load request.
                load(result, latest.copy(snapshot = latestSnapshot))
                val secondsRemaining = (result.expiresAt - nowSeconds()).coerceAtLeast(1)
                delay((secondsRemaining * 1000 / 2).coerceAtLeast(1000))
                if (selected) queueChanged()
            }
            CastPreparation.Result.Failed -> fail("server rejected or failed URL signing")
            CastPreparation.Result.Unsupported -> fail("queue contains an item that cannot be cast")
            CastPreparation.Result.Stale -> Unit
        }
    }

    private fun fail(reason: String) {
        Log.w(TAG, "Cast transfer failed: $reason")
        disconnect()
        fallback()
    }

    private companion object {
        const val TAG = "CastTransfer"
    }
}
