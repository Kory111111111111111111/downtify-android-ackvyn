package com.henriquesebastiao.downtify.core.player

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.podcasts.PodcastsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EpisodeProgressTrackerTest {
    @Test fun `final progress save survives service scope cancellation`() = runTest {
        val player = mockk<Player>(relaxed = true) {
            every { currentMediaItem } returns MediaItem.Builder().setMediaId("episode:42").build()
            every { currentPosition } returns 23_000L
            every { duration } returns 100_000L
            every { playWhenReady } returns true
            every { playbackState } returns Player.STATE_READY
        }
        val podcasts = mockk<PodcastsRepository> {
            coEvery { saveProgress(any(), any()) } returns ServerResult.Unreachable
        }
        val serviceScope = CoroutineScope(coroutineContext + SupervisorJob())
        val tracker = EpisodeProgressTracker(player, podcasts, serviceScope)
        tracker.start()
        tracker.stop(this)
        serviceScope.cancel()
        runCurrent()
        coVerify(exactly = 1) { podcasts.saveProgress(42, match { it.positionSeconds == 23.0 }) }
    }
}
