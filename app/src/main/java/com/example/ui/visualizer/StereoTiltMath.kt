package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.model.AudioAnalysisFrame
import com.example.model.VisualizerStyle
import kotlin.math.min

internal data class StereoTiltState(
    val yawRad: Float = 0f,
    val pitchRad: Float = 0f,
    val shadowOffsetNormX: Float = 0.018f,
    val shadowOffsetNormY: Float = -0.022f
)

/**
 * Computes physical phone-tilt-reactive cast shadow offset and subtle 3D parallax angles
 * for stereo VU meters and volume hands (needles) floating above the dial plate.
 *
 * When holding the phone level, key light sits at upper-right so the needle shadow falls
 * slightly down-left (+x base, +y base in screen coords). Tilting the phone shifts gravity/light
 * angle so the needle shadow visibly slides underneath the volume hand.
 */
internal object StereoTiltMath {

    fun computeNeedleShadowOffsetPx(
        gravityX: Float,
        gravityY: Float,
        arcRadiusPx: Float,
        stereo3dEnabled: Boolean
    ): Offset {
        val baseX = (arcRadiusPx * 0.024f).coerceIn(2.5f, 9f)
        val baseY = (arcRadiusPx * 0.020f).coerceIn(2.0f, 8f)
        if (!stereo3dEnabled) {
            return Offset(baseX, baseY)
        }
        val tiltReach = (arcRadiusPx * 0.085f).coerceIn(6f, 26f)
        val dx = baseX + gravityX.coerceIn(-1f, 1f) * tiltReach
        val dy = baseY - gravityY.coerceIn(-1f, 1f) * tiltReach
        return Offset(dx, dy)
    }

    fun computeNormalizedShadowOffset(
        gravityX: Float,
        gravityY: Float,
        stereo3dEnabled: Boolean
    ): Pair<Float, Float> {
        if (!stereo3dEnabled) return 0.012f to -0.014f
        val sx = (0.010f + gravityX.coerceIn(-1f, 1f) * 0.036f)
        val sy = (-0.012f + gravityY.coerceIn(-1f, 1f) * 0.036f)
        return sx to sy
    }

    internal const val VU_CARD_ASPECT = 1.18f

    fun computeSlotBoundsList(width: Float, height: Float): List<Pair<Rect, String>> {
        val isPortrait = height > width
        val padX = width * 0.04f
        val padY = height * 0.04f
        val headerSpace = (min(width, height) * 0.075f).coerceIn(24f, 44f)
        val gap = (min(width, height) * 0.036f).coerceIn(12f, 30f)

        return if (isPortrait) {
            val maxStackW = (width - padX * 2f).coerceAtLeast(100f)
            val availH = (height - headerSpace - padY - gap).coerceAtLeast(100f)
            val perSlotH = availH / 2f
            val cardW = min(maxStackW, perSlotH * VU_CARD_ASPECT)
            val cardH = cardW / VU_CARD_ASPECT
            val left = (width - cardW) * 0.5f
            val totalStackH = cardH * 2f + gap
            val topOffset = headerSpace + ((availH + gap - totalStackH) * 0.5f).coerceAtLeast(0f)
            listOf(
                Rect(left, topOffset, left + cardW, topOffset + cardH) to "L",
                Rect(left, topOffset + cardH + gap, left + cardW, topOffset + totalStackH) to "R"
            )
        } else {
            val availW = (width - padX * 2f - gap).coerceAtLeast(120f)
            val perSlotW = availW / 2f
            val availH = (height - headerSpace - padY).coerceAtLeast(90f)
            val cardW = min(perSlotW, availH * VU_CARD_ASPECT)
            val cardH = cardW / VU_CARD_ASPECT
            val totalRowW = cardW * 2f + gap
            val startLeft = (width - totalRowW) * 0.5f
            val topOffset = headerSpace + ((availH - cardH) * 0.5f).coerceAtLeast(0f)
            listOf(
                Rect(startLeft, topOffset, startLeft + cardW, topOffset + cardH) to "L",
                Rect(startLeft + cardW + gap, topOffset, startLeft + totalRowW, topOffset + cardH) to "R"
            )
        }
    }

    /**
     * Renders the crisp static dial plate (without animated needle/dB value) into a Bitmap
     * so OpenGL ES 3.0 can tilt it in 3D perspective with live GPU shadows and Gaussian bloom.
     */
    fun rasterizeAnalogDialPlateBitmap(
        style: VisualizerStyle,
        widthPx: Int,
        heightPx: Int,
        isTrueStereo: Boolean,
        densityScale: Float,
        artVisibility: Float = 0.40f
    ): Bitmap {
        val w = widthPx.coerceIn(128, 1600)
        val h = heightPx.coerceIn(128, 1600)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val composeCanvas = ComposeCanvas(bmp.asImageBitmap())
        val drawScope = CanvasDrawScope()

        drawScope.draw(
            density = Density(densityScale.coerceIn(1f, 4f)),
            layoutDirection = LayoutDirection.Ltr,
            canvas = composeCanvas,
            size = Size(w.toFloat(), h.toFloat())
        ) {
            val dummyFrame = AudioAnalysisFrame(isTrueStereo = isTrueStereo)
            val slots = computeSlotBoundsList(size.width, size.height)
            when (style) {
                VisualizerStyle.VFD_STEREO_VU -> {
                    drawVfdBackgroundAndHeader(
                        dummyFrame.isTrueStereo,
                        isGlowPass = false,
                        firstSlotBounds = slots.firstOrNull()?.first,
                        artVisibility = artVisibility
                    )
                    slots.forEach { (bounds, _) ->
                        drawVfdDialFaceOnly(bounds)
                    }
                }
                VisualizerStyle.GOLD_WATTS_VU -> {
                    drawGoldWattsBackgroundAndHeader(
                        dummyFrame.isTrueStereo,
                        isGlowPass = false,
                        firstSlotBounds = slots.firstOrNull()?.first,
                        artVisibility = artVisibility
                    )
                    slots.forEach { (bounds, _) ->
                        drawGoldWattsDialFaceOnly(bounds)
                    }
                }
                else -> Unit
            }
        }
        return bmp
    }
}
