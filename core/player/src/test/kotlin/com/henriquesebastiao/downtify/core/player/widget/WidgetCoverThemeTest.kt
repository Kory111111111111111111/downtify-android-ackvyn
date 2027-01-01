package com.henriquesebastiao.downtify.core.player.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetCoverThemeTest {
    @Test fun `falls back to default brand palette when bitmap is null`() {
        val dark = WidgetCoverTheme.fromBitmap(null, isDark = true)
        assertEquals(WidgetCoverTheme.default(isDark = true), dark)

        val light = WidgetCoverTheme.fromBitmap(null, isDark = false)
        assertEquals(WidgetCoverTheme.default(isDark = false), light)
        assertNotEquals(dark.container, light.container)
    }

    @Test fun `derives distinct dynamic palettes from colorful artwork and renders backdrops`() {
        val redCover = solidBitmap(Color.rgb(220, 40, 60))
        val blueCover = solidBitmap(Color.rgb(30, 90, 230))
        try {
            val redPalette = WidgetCoverTheme.fromBitmap(redCover, isDark = true, cacheKey = "red")
            val bluePalette = WidgetCoverTheme.fromBitmap(blueCover, isDark = true, cacheKey = "blue")
            assertNotEquals(redPalette.container, bluePalette.container)
            assertNotEquals(redPalette.primary, bluePalette.primary)

            val backdrop = WidgetCoverTheme.renderAtmosphericBackdrop(
                artwork = redCover,
                palette = redPalette,
                widthPx = 320,
                heightPx = 120,
                cornerRadiusPx = 28f,
            )
            assertEquals(320, backdrop.width)
            assertEquals(120, backdrop.height)
            backdrop.recycle()

            val fullBleed = WidgetCoverTheme.renderFullBleedCover(
                artwork = blueCover,
                palette = bluePalette,
                widthPx = 320,
                heightPx = 160,
                cornerRadiusPx = 28f,
            )
            assertEquals(320, fullBleed.width)
            assertEquals(160, fullBleed.height)
            fullBleed.recycle()
        } finally {
            redCover.recycle()
            blueCover.recycle()
        }
    }

    private fun solidBitmap(color: Int): Bitmap =
        Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            val pixels = IntArray(64 * 64) { color }
            setPixels(pixels, 0, 64, 0, 0, 64, 64)
        }
}
