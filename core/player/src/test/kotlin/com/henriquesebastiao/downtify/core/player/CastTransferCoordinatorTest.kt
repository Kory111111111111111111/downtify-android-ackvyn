package com.henriquesebastiao.downtify.core.player

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.cast.SignedUrls
import com.henriquesebastiao.downtify.core.model.PlaybackSnapshot
import com.henriquesebastiao.downtify.core.model.SavedPlaybackItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CastTransferCoordinatorTest {
    private fun queue(id: String) = PlaybackSnapshot(listOf(SavedPlaybackItem(id, "Title", "Artist")), 0, 50)

    @Test fun `selecting an empty route waits for a new queue without disconnecting`() = runTest {
        var current: CastPlaybackState? = null
        var fallbacks = 0
        var loads = 0
        val preparation = CastPreparation(sign = {
            ServerResult.Ok(SignedUrls(listOf("https://host/a?exp=100"), 100))
        }, nowSeconds = { 0 })
        val coordinator = CastTransferCoordinator(
            preparation, backgroundScope, { current }, { _, _ -> loads++ }, { fallbacks++ }, nowSeconds = { 0 },
        )
        coordinator.select()
        runCurrent()
        assertEquals(0, fallbacks)
        current = CastPlaybackState(queue("a"), true)
        coordinator.queueChanged()
        runCurrent()
        assertEquals(1, loads)
        assertEquals(0, fallbacks)
        coordinator.disconnect()
    }

    @Test fun `failure falls back without loading and unsupported items never reach signer`() = runTest {
        var calls = 0
        var loads = 0
        var fallbacks = 0
        val preparation = CastPreparation(sign = { calls++; ServerResult.Unreachable }, nowSeconds = { 0 })
        var current = queue("a")
        val coordinator = CastTransferCoordinator(
            preparation, backgroundScope, { CastPlaybackState(current, true) }, { _, _ -> loads++ },
            { fallbacks++ }, nowSeconds = { 0 },
        )
        coordinator.select()
        runCurrent()
        assertEquals(1, calls)
        assertEquals(0, loads)
        assertEquals(1, fallbacks)
        current = PlaybackSnapshot(listOf(SavedPlaybackItem("stream:x", "T", "A", videoId = "x")), 0, 0)
        coordinator.select()
        runCurrent()
        assertEquals(1, calls)
        assertEquals(2, fallbacks)
    }

    @Test fun `queue changes supersede pending signing and disconnect cancels refresh`() = runTest {
        val gate = CompletableDeferred<ServerResult<SignedUrls>>()
        var calls = 0
        val loaded = mutableListOf<String>()
        var current = queue("a")
        val preparation = CastPreparation(sign = {
            if (++calls == 1) gate.await() else ServerResult.Ok(SignedUrls(listOf("https://host/b?exp=100"), 100))
        }, nowSeconds = { 0 })
        val coordinator = CastTransferCoordinator(
            preparation, backgroundScope, { CastPlaybackState(current, true) },
            { _, state -> loaded += state.snapshot.items.single().mediaId }, {},
            nowSeconds = { 0 },
        )
        coordinator.select()
        runCurrent()
        current = queue("b")
        coordinator.queueChanged()
        runCurrent()
        gate.complete(ServerResult.Ok(SignedUrls(listOf("https://host/a?exp=100"), 100)))
        runCurrent()
        assertEquals(listOf("b"), loaded)
        coordinator.disconnect()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(2, calls)
    }

    @Test fun `refresh signs again before expiry and failure returns to fallback`() = runTest {
        var calls = 0
        var loads = 0
        var fallbacks = 0
        val preparation = CastPreparation(sign = {
            if (++calls == 1) ServerResult.Ok(SignedUrls(listOf("https://host/a?exp=100"), 100))
            else ServerResult.Unreachable
        }, nowSeconds = { testScheduler.currentTime / 1000 })
        val coordinator = CastTransferCoordinator(
            preparation, backgroundScope, { CastPlaybackState(queue("a"), true) }, { _, _ -> loads++ },
            { fallbacks++ },
            nowSeconds = { testScheduler.currentTime / 1000 },
        )
        coordinator.select()
        runCurrent()
        assertEquals(1, loads)
        advanceTimeBy(50_001)
        runCurrent()
        assertEquals(2, calls)
        assertEquals(1, fallbacks)
    }

    @Test fun `unexpected signing errors also return to fallback`() = runTest {
        var fallbacks = 0
        val preparation = CastPreparation(sign = { error("synthetic failure") }, nowSeconds = { 0 })
        val coordinator = CastTransferCoordinator(
            preparation, backgroundScope, { CastPlaybackState(queue("a"), true) }, { _, _ -> },
            { fallbacks++ }, nowSeconds = { 0 },
        )
        coordinator.select()
        runCurrent()
        assertEquals(1, fallbacks)
    }

    @Test fun `refresh loads the latest receiver position and pause state after signing`() = runTest {
        val refresh = CompletableDeferred<ServerResult<SignedUrls>>()
        var calls = 0
        var receiver = CastPlaybackState(queue("a"), true)
        val applied = mutableListOf<CastPlaybackState>()
        val preparation = CastPreparation(sign = {
            if (++calls == 1) ServerResult.Ok(SignedUrls(listOf("https://host/a?exp=100"), 100))
            else refresh.await()
        }, nowSeconds = { testScheduler.currentTime / 1000 })
        val coordinator = CastTransferCoordinator(
            preparation, backgroundScope, { receiver }, { _, state ->
                applied += state
                receiver = state
            }, { error("unexpected fallback") }, nowSeconds = { testScheduler.currentTime / 1000 },
        )
        coordinator.select()
        runCurrent()
        advanceTimeBy(50_001)
        runCurrent()
        assertEquals(2, calls)
        receiver = CastPlaybackState(queue("a").copy(positionMs = 39_000), false)
        refresh.complete(ServerResult.Ok(SignedUrls(listOf("https://host/new?exp=200"), 200)))
        runCurrent()
        assertEquals(2, applied.size)
        assertEquals(39_000L, applied.last().snapshot.positionMs)
        assertEquals(false, applied.last().playWhenReady)
        assertEquals("a", applied.last().snapshot.items.single().mediaId)
        coordinator.disconnect()
    }

    @Test fun `queue changed during signing is re-signed before any receiver load`() = runTest {
        val first = CompletableDeferred<ServerResult<SignedUrls>>()
        var calls = 0
        var receiver = CastPlaybackState(queue("a"), true)
        val applied = mutableListOf<String>()
        val preparation = CastPreparation(sign = {
            if (++calls == 1) first.await() else ServerResult.Ok(SignedUrls(listOf("https://host/b?exp=100"), 100))
        }, nowSeconds = { 0 })
        val coordinator = CastTransferCoordinator(
            preparation, backgroundScope, { receiver },
            { _, state -> applied += state.snapshot.items.single().mediaId }, { error("unexpected fallback") },
            nowSeconds = { 0 },
        )
        coordinator.select()
        runCurrent()
        receiver = CastPlaybackState(queue("b"), false)
        first.complete(ServerResult.Ok(SignedUrls(listOf("https://host/a?exp=100"), 100)))
        runCurrent()
        assertEquals(2, calls)
        assertEquals(listOf("b"), applied)
        coordinator.disconnect()
    }
}
