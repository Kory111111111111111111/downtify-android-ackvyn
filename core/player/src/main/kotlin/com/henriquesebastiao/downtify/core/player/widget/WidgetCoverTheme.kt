package com.henriquesebastiao.downtify.core.player.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.materialkolor.dynamiccolor.MaterialDynamicColors
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.SchemeTonalSpot

/**
 * Dynamic Material 3 Expressive color roles derived from album art via [Palette] +
 * [SchemeTonalSpot], matching the in-app `CoverTheme`, plus helpers to render atmospheric
 * blurred artwork backdrops and full-bleed cover art cards.
 */
internal data class WidgetPalette(
    val container: Int,
    val dockContainer: Int,
    val onContainer: Int,
    val onContainerMuted: Int,
    val primary: Int,
    val onPrimary: Int,
    val tonalButtonOnCard: Int,
    val tonalButtonOnDock: Int,
    val likedButton: Int,
    val trackInactive: Int,
    val artPlaceholder: Int,
)

internal object WidgetCoverTheme {
    private val seedCache = LruCache<String, Int>(SEED_CACHE_SIZE)

    fun fromBitmap(bitmap: Bitmap?, isDark: Boolean, cacheKey: String? = null): WidgetPalette {
        val seed = extractSeed(bitmap, cacheKey) ?: return default(isDark)
        return fromSeed(seed, isDark)
    }

    fun fromSeed(seed: Int, isDark: Boolean): WidgetPalette {
        val scheme = SchemeTonalSpot(Hct.fromInt(seed), isDark, 0.0)
        val roles = MaterialDynamicColors()
        val container = roles.primaryContainer().getArgb(scheme)
        val onContainer = roles.onPrimaryContainer().getArgb(scheme)
        val primary = roles.primary().getArgb(scheme)
        val onPrimary = roles.onPrimary().getArgb(scheme)
        return buildPalette(container, onContainer, primary, onPrimary)
    }

    fun default(isDark: Boolean): WidgetPalette = if (isDark) {
        buildPalette(
            container = DEFAULT_DARK_CONTAINER,
            onContainer = DEFAULT_DARK_ON_CONTAINER,
            primary = DEFAULT_DARK_PRIMARY,
            onPrimary = DEFAULT_DARK_ON_PRIMARY,
        )
    } else {
        buildPalette(
            container = DEFAULT_LIGHT_CONTAINER,
            onContainer = DEFAULT_LIGHT_ON_CONTAINER,
            primary = DEFAULT_LIGHT_PRIMARY,
            onPrimary = DEFAULT_LIGHT_ON_PRIMARY,
        )
    }

    private fun buildPalette(
        container: Int,
        onContainer: Int,
        primary: Int,
        onPrimary: Int,
    ): WidgetPalette {
        val dock = onPrimary
        return WidgetPalette(
            container = container,
            dockContainer = dock,
            onContainer = onContainer,
            onContainerMuted = ColorUtils.setAlphaComponent(onContainer, MUTED_ALPHA),
            primary = primary,
            onPrimary = onPrimary,
            tonalButtonOnCard = ColorUtils.compositeColors(
                ColorUtils.setAlphaComponent(onContainer, TONAL_ALPHA),
                container,
            ),
            tonalButtonOnDock = ColorUtils.compositeColors(
                ColorUtils.setAlphaComponent(onContainer, TONAL_ALPHA),
                dock,
            ),
            likedButton = ColorUtils.compositeColors(
                ColorUtils.setAlphaComponent(primary, LIKED_ALPHA),
                container,
            ),
            trackInactive = ColorUtils.setAlphaComponent(primary, TRACK_ALPHA),
            artPlaceholder = ColorUtils.compositeColors(
                ColorUtils.setAlphaComponent(onContainer, PLACEHOLDER_ALPHA),
                container,
            ),
        )
    }

    private fun extractSeed(bitmap: Bitmap?, cacheKey: String?): Int? {
        if (cacheKey != null) {
            seedCache.get(cacheKey)?.let { return it }
        }
        val source = bitmap ?: return null
        val palette = Palette.from(source).maximumColorCount(PALETTE_COLORS).generate()
        val seed = (palette.vibrantSwatch ?: palette.dominantSwatch)?.rgb ?: return null
        if (cacheKey != null) {
            seedCache.put(cacheKey, seed)
        }
        return seed
    }

    /**
     * Renders a rounded card backdrop that blends a softly blurred album cover underneath a
     * directional [WidgetPalette.container] tonal scrim, giving the widget atmospheric depth while
     * preserving crisp text contrast.
     */
    fun renderAtmosphericBackdrop(
        artwork: Bitmap?,
        palette: WidgetPalette,
        widthPx: Int,
        heightPx: Int,
        cornerRadiusPx: Float,
    ): Bitmap {
        val safeW = widthPx.coerceIn(MIN_BACKDROP_PX, MAX_BACKDROP_W_PX)
        val safeH = heightPx.coerceIn(MIN_BACKDROP_PX, MAX_BACKDROP_H_PX)
        val output = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val bounds = RectF(0f, 0f, safeW.toFloat(), safeH.toFloat())

        // Base tonal fill (root FrameLayout clips to crisp 28dp vector corners via clipToOutline)
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.container }
        canvas.drawRect(bounds, basePaint)

        if (artwork != null) {
            val blurred = fastBlur(artwork)
            val src = centerCropRect(blurred.width, blurred.height, safeW, safeH)
            val dst = Rect(0, 0, safeW, safeH)
            val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(blurred, src, dst, artPaint)
            blurred.recycle()

            // Even, soft tonal scrim: lets cover color glow through uniformly without dark corners.
            val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    safeW.toFloat(),
                    0f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(palette.container, SCRIM_LEFT_ALPHA),
                        ColorUtils.setAlphaComponent(palette.container, SCRIM_MID_ALPHA),
                        ColorUtils.setAlphaComponent(palette.container, SCRIM_RIGHT_ALPHA),
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(bounds, scrimPaint)
        }

        return output
    }

    /**
     * Renders a full-bleed rounded album cover card with a smooth bottom tonal scrim for the 2x2
     * Cover Art widget.
     */
    fun renderFullBleedCover(
        artwork: Bitmap?,
        palette: WidgetPalette,
        sizePx: Int,
        cornerRadiusPx: Float,
    ): Bitmap {
        val safe = sizePx.coerceIn(MIN_BACKDROP_PX, MAX_COVER_PX)
        val output = Bitmap.createBitmap(safe, safe, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val bounds = RectF(0f, 0f, safe.toFloat(), safe.toFloat())

        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.container }
        canvas.drawRect(bounds, basePaint)

        if (artwork != null) {
            val src = centerCropRect(artwork.width, artwork.height, safe, safe)
            val dst = Rect(0, 0, safe, safe)
            canvas.drawBitmap(artwork, src, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

            // Smooth bottom scrim tinted with dark primaryContainer so white/light overlay text
            // and the wavy progress bar stay legible over any bright album cover.
            val scrimColor = ColorUtils.blendARGB(palette.container, 0xFF000000.toInt(), COVER_SCRIM_DARKEN)
            val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    safe * 0.28f,
                    0f,
                    safe.toFloat(),
                    intArrayOf(
                        ColorUtils.setAlphaComponent(scrimColor, 0),
                        ColorUtils.setAlphaComponent(scrimColor, COVER_SCRIM_MID_ALPHA),
                        ColorUtils.setAlphaComponent(scrimColor, COVER_SCRIM_BOTTOM_ALPHA),
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(bounds, scrimPaint)
        }

        return output
    }

    private fun centerCropRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
        val srcAspect = srcW.toFloat() / srcH.coerceAtLeast(1)
        val dstAspect = dstW.toFloat() / dstH.coerceAtLeast(1)
        return if (srcAspect > dstAspect) {
            val cropW = (srcH * dstAspect).toInt().coerceIn(1, srcW)
            val left = (srcW - cropW) / 2
            Rect(left, 0, left + cropW, srcH)
        } else {
            val cropH = (srcW / dstAspect).toInt().coerceIn(1, srcH)
            val top = (srcH - cropH) / 2
            Rect(0, top, srcW, top + cropH)
        }
    }

    /** Fast downscale + separable box blur in pure Kotlin (works on all APIs, < 1 ms). */
    private fun fastBlur(source: Bitmap): Bitmap {
        val w = BLUR_SAMPLE_SIZE
        val h = BLUR_SAMPLE_SIZE
        val small = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        val temp = IntArray(w * h)
        val radius = BLUR_RADIUS

        repeat(2) {
            // Horizontal pass
            for (y in 0 until h) {
                val rowOffset = y * w
                for (x in 0 until w) {
                    var r = 0
                    var g = 0
                    var b = 0
                    var count = 0
                    val start = (x - radius).coerceAtLeast(0)
                    val end = (x + radius).coerceAtMost(w - 1)
                    for (kx in start..end) {
                        val c = pixels[rowOffset + kx]
                        r += (c shr 16) and 0xFF
                        g += (c shr 8) and 0xFF
                        b += c and 0xFF
                        count++
                    }
                    temp[rowOffset + x] = (0xFF shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                for (y in 0 until h) {
                    var r = 0
                    var g = 0
                    var b = 0
                    var count = 0
                    val start = (y - radius).coerceAtLeast(0)
                    val end = (y + radius).coerceAtMost(h - 1)
                    for (ky in start..end) {
                        val c = temp[ky * w + x]
                        r += (c shr 16) and 0xFF
                        g += (c shr 8) and 0xFF
                        b += c and 0xFF
                        count++
                    }
                    pixels[y * w + x] = (0xFF shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                }
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        if (small != source) small.recycle()
        return out
    }

    private const val SEED_CACHE_SIZE = 32
    private const val PALETTE_COLORS = 12
    private const val BLUR_SAMPLE_SIZE = 36
    private const val BLUR_RADIUS = 4

    private const val MIN_BACKDROP_PX = 64
    private const val MAX_BACKDROP_W_PX = 360
    private const val MAX_BACKDROP_H_PX = 220
    private const val MAX_COVER_PX = 360

    private const val MUTED_ALPHA = 204
    private const val TONAL_ALPHA = 41
    private const val LIKED_ALPHA = 72
    private const val TRACK_ALPHA = 76
    private const val PLACEHOLDER_ALPHA = 32

    private const val SCRIM_LEFT_ALPHA = 188
    private const val SCRIM_MID_ALPHA = 204
    private const val SCRIM_RIGHT_ALPHA = 216

    private const val COVER_SCRIM_DARKEN = 0.45f
    private const val COVER_SCRIM_MID_ALPHA = 165
    private const val COVER_SCRIM_BOTTOM_ALPHA = 235

    private const val DEFAULT_DARK_CONTAINER = 0xFF0F3F24.toInt()
    private const val DEFAULT_DARK_ON_CONTAINER = 0xFF9DF2B8.toInt()
    private const val DEFAULT_DARK_PRIMARY = 0xFF1AD05C.toInt()
    private const val DEFAULT_DARK_ON_PRIMARY = 0xFF04140A.toInt()

    private const val DEFAULT_LIGHT_CONTAINER = 0xFF7EF8A6.toInt()
    private const val DEFAULT_LIGHT_ON_CONTAINER = 0xFF00210C.toInt()
    private const val DEFAULT_LIGHT_PRIMARY = 0xFF006D32.toInt()
    private const val DEFAULT_LIGHT_ON_PRIMARY = 0xFFFFFFFF.toInt()
}
