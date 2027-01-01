package com.henriquesebastiao.downtify.core.player.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.sin

/**
 * Renders the Material 3 Expressive wavy progress bar used in home screen widgets: a flowing sine
 * wave while playing, a flat rounded line when paused, and a clean gap separating the active and
 * inactive tracks (no round scrubber thumb).
 */
internal object WavyProgressRenderer {

    @Suppress("LongParameterList")
    fun render(
        widthPx: Int,
        heightPx: Int,
        density: Float,
        progress: Float,
        playing: Boolean,
        phaseRad: Float,
        activeColor: Int,
        trackColor: Int,
        compact: Boolean = false,
    ): Bitmap {
        val safeW = widthPx.coerceIn(MIN_WIDTH_PX, MAX_WIDTH_PX)
        val safeH = heightPx.coerceIn(MIN_HEIGHT_PX, MAX_HEIGHT_PX)
        val scale = density.coerceAtLeast(1f)
        val fraction = progress.coerceIn(0f, 1f)

        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val strokePx = (if (compact) COMPACT_STROKE_DP else STROKE_DP) * scale
        val gapPx = (if (compact) COMPACT_GAP_DP else GAP_DP) * scale
        val wavelengthPx = ((if (compact) COMPACT_WAVELENGTH_DP else WAVELENGTH_DP) * scale).coerceAtLeast(8f)
        val maxAmplitude = ((safeH / 2f) - (strokePx / 2f) - 1f).coerceAtLeast(0f)
        val amplitudePx = if (playing) {
            ((if (compact) COMPACT_AMPLITUDE_DP else AMPLITUDE_DP) * scale).coerceAtMost(maxAmplitude)
        } else {
            0f
        }

        val centerY = safeH / 2f
        val capInset = strokePx / 2f + 1f
        val startX = capInset
        val endX = (safeW - capInset).coerceAtLeast(startX)
        val span = (endX - startX).coerceAtLeast(0f)
        val splitX = startX + span * fraction

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            strokeCap = Paint.Cap.ROUND
            color = trackColor
        }

        val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = activeColor
        }

        val halfGap = gapPx / 2f

        // Inactive track to the right of the split (or full width when progress == 0)
        val inactiveStart = if (fraction <= 0f) startX else splitX + halfGap + strokePx / 2f
        if (inactiveStart < endX) {
            canvas.drawLine(inactiveStart, centerY, endX, centerY, trackPaint)
        }

        // Active wavy (playing) or flat (paused) track to the left of the split
        val activeEnd = if (fraction >= 1f) endX else (splitX - halfGap - strokePx / 2f).coerceAtLeast(startX)
        if (fraction > 0f && activeEnd > startX + 0.5f) {
            if (amplitudePx > 0.5f) {
                val path = wavePath(startX, activeEnd, centerY, amplitudePx, wavelengthPx, scale, phaseRad)
                canvas.drawPath(path, activePaint)
            } else {
                canvas.drawLine(startX, centerY, activeEnd, centerY, activePaint)
            }
        }

        return bitmap
    }

    private fun wavePath(
        startX: Float, activeEnd: Float, centerY: Float, amplitudePx: Float,
        wavelengthPx: Float, scale: Float, phaseRad: Float,
    ): Path {
        val path = Path()
                val twoPiOverLambda = (2.0 * PI / wavelengthPx).toFloat()
                val step = 2f.coerceAtLeast(scale * 0.75f)
                var x = startX
                val firstY = centerY + amplitudePx * sin((x - startX) * twoPiOverLambda + phaseRad)
                path.moveTo(x, firstY)
                while (x < activeEnd) {
                    x = (x + step).coerceAtMost(activeEnd)
                    val y = centerY + amplitudePx * sin((x - startX) * twoPiOverLambda + phaseRad)
                    path.lineTo(x, y)
                }
        return path
    }

    private const val MIN_WIDTH_PX = 48
    private const val MAX_WIDTH_PX = 1_200
    private const val MIN_HEIGHT_PX = 16
    private const val MAX_HEIGHT_PX = 96

    private const val STROKE_DP = 4f
    private const val COMPACT_STROKE_DP = 3.2f
    private const val GAP_DP = 6f
    private const val COMPACT_GAP_DP = 4.5f
    private const val WAVELENGTH_DP = 28f
    private const val COMPACT_WAVELENGTH_DP = 22f
    private const val AMPLITUDE_DP = 3.2f
    private const val COMPACT_AMPLITUDE_DP = 2.4f
}
