package com.henriquesebastiao.downtify.core.player.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WavyProgressRendererTest {
    @Test fun `renders valid bitmaps across playing, paused, and edge progress values`() {
        for (progress in listOf(-0.2f, 0f, 0.5f, 1f, 1.4f)) {
            for (playing in listOf(false, true)) {
                val bmp = WavyProgressRenderer.render(
                    widthPx = 360,
                    heightPx = 40,
                    density = 2f,
                    progress = progress,
                    playing = playing,
                    phaseRad = 1.2f,
                    activeColor = 0xFF1AD05C.toInt(),
                    trackColor = 0x441AD05C,
                )
                assertEquals(360, bmp.width)
                assertEquals(40, bmp.height)
                bmp.recycle()
            }
        }
    }

    @Test fun `clamps extreme dimensions safely without throwing`() {
        val tiny = WavyProgressRenderer.render(
            widthPx = 0,
            heightPx = 0,
            density = 0f,
            progress = 0.3f,
            playing = true,
            phaseRad = 0f,
            activeColor = 0xFFFFFFFF.toInt(),
            trackColor = 0x44FFFFFF,
            compact = true,
        )
        assertTrue(tiny.width >= 48)
        assertTrue(tiny.height >= 16)
        tiny.recycle()

        val huge = WavyProgressRenderer.render(
            widthPx = 5_000,
            heightPx = 500,
            density = 3f,
            progress = 0.75f,
            playing = true,
            phaseRad = 0f,
            activeColor = 0xFFFFFFFF.toInt(),
            trackColor = 0x44FFFFFF,
        )
        assertTrue(huge.width <= 1_200)
        assertTrue(huge.height <= 96)
        huge.recycle()
    }
}
