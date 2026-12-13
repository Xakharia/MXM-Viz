package com.example.ui.lyrics

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import com.example.ui.visualizer.DepthTiltController
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal object Lyric3dTiltMath {
    private const val RAD_TO_DEG = 180f / PI.toFloat()

    /**
     * Computes cast drop-shadow offset in dp underneath any lyric overlay so lyrics
     * visibly float above visualizers, artwork, Depth Stage, and Gaussian 3D Splat.
     */
    fun computeCastShadowOffsetDp(yawRad: Float, pitchRad: Float): Pair<Float, Float> {
        val y = yawRad.coerceIn(-0.25f, 0.25f)
        val p = pitchRad.coerceIn(-0.25f, 0.25f)
        val dx = (4.5f + y * 36f).coerceIn(-16f, 22f)
        val dy = (6.5f - p * 36f).coerceIn(-14f, 24f)
        return dx to dy
    }

    /**
     * Computes tight 3D extrusion bevel offset in dp for weighty dimensional lettering.
     */
    fun computeExtrusionOffsetDp(yawRad: Float, pitchRad: Float): Pair<Float, Float> {
        val y = yawRad.coerceIn(-0.25f, 0.25f)
        val p = pitchRad.coerceIn(-0.25f, 0.25f)
        val dx = (1.6f + y * 9.5f).coerceIn(-5f, 7f)
        val dy = (2.0f - p * 9.5f).coerceIn(-5f, 7f)
        return dx to dy
    }

    /**
     * Computes 3D rotation degrees (rotationY, rotationX) and parallax reach fraction.
     */
    fun computeTiltAnglesDeg(
        yawRad: Float,
        pitchRad: Float,
        depthStrength: Float
    ): Triple<Float, Float, Float> {
        val strength = depthStrength.coerceIn(0f, 2f)
        val yawDeg = yawRad.coerceIn(-0.25f, 0.25f) * RAD_TO_DEG
        val pitchDeg = pitchRad.coerceIn(-0.25f, 0.25f) * RAD_TO_DEG
        val rotY = (-yawDeg * (0.45f + strength * 0.16f)).coerceIn(-16f, 16f)
        val rotX = (-pitchDeg * (0.45f + strength * 0.16f)).coerceIn(-14f, 14f)
        val parallaxReach = 0.036f + strength * 0.030f
        return Triple(rotY, rotX, parallaxReach)
    }

    /**
     * Computes subtle weight-texture highlight focus bias (0..1, 0..1) from current tilt.
     */
    fun computeWeightTextureHighlightBias(yawRad: Float, pitchRad: Float): Pair<Float, Float> {
        val bx = (0.5f - yawRad.coerceIn(-0.25f, 0.25f) * 1.4f).coerceIn(0.12f, 0.88f)
        val by = (0.35f + pitchRad.coerceIn(-0.25f, 0.25f) * 1.4f).coerceIn(0.10f, 0.85f)
        return bx to by
    }
}

/**
 * Applies physical 3D tilt (yaw/pitch/parallax from [DepthTiltController]), dimensional
 * extruded bevel + cast drop shadow onto underlying visualizers/artwork/depth/Gaussian stages,
 * and a dynamic directional weight texture masked cleanly to the lyric glyphs.
 *
 * Works externally around any lyric engine (Modern, Kinetic, Classic) without altering
 * internal engine preset choreography.
 */
fun Modifier.globalLyric3dTiltAndShadow(
    tiltEnabled: Boolean = true,
    castShadows: Boolean = true,
    weightTexture: Boolean = true,
    depthStrength: Float = 1.0f
): Modifier {
    if (!tiltEnabled && !castShadows && !weightTexture) return this
    return composed {
        var yawRad by remember { mutableFloatStateOf(0f) }
        var pitchRad by remember { mutableFloatStateOf(0f) }
        val currentDepthStrength by rememberUpdatedState(depthStrength.coerceIn(0f, 2f))

        LaunchedEffect(tiltEnabled, castShadows, weightTexture) {
            while (true) {
                withFrameNanos {
                    yawRad = DepthTiltController.currentYaw
                    pitchRad = DepthTiltController.currentPitch
                }
            }
        }

        val castShadowPaint = remember {
            Paint().apply {
                alpha = 0.68f
                colorFilter = ColorFilter.tint(Color(0xFF020408), BlendMode.SrcIn)
            }
        }
        val extrudePaint = remember {
            Paint().apply {
                alpha = 0.84f
                colorFilter = ColorFilter.tint(Color(0xFF0D1422), BlendMode.SrcIn)
            }
        }
        val fgPaint = remember { Paint() }

        this
            .then(
                if (tiltEnabled) {
                    Modifier.graphicsLayer {
                        val (rotY, rotX, parallaxReach) = Lyric3dTiltMath.computeTiltAnglesDeg(
                            yawRad = yawRad,
                            pitchRad = pitchRad,
                            depthStrength = currentDepthStrength
                        )
                        cameraDistance = 14f * density
                        rotationY = rotY
                        rotationX = rotX
                        translationX = -sin(yawRad) * size.width * parallaxReach
                        translationY = sin(pitchRad) * size.height * parallaxReach
                    }
                } else {
                    Modifier
                }
            )
            .drawWithContent {
                if (size.width < 2f || size.height < 2f) {
                    drawContent()
                    return@drawWithContent
                }
                val pad = 12f * density
                val layerBounds = Rect(-pad, -pad, size.width + pad, size.height + pad)
                val canvas = drawContext.canvas

                if (castShadows) {
                    val (shXdp, shYdp) = Lyric3dTiltMath.computeCastShadowOffsetDp(yawRad, pitchRad)
                    val (exXdp, exYdp) = Lyric3dTiltMath.computeExtrusionOffsetDp(yawRad, pitchRad)
                    val shX = shXdp * density
                    val shY = shYdp * density
                    val exX = exXdp * density
                    val exY = exYdp * density

                    withTransform({ translate(shX, shY) }) {
                        canvas.saveLayer(layerBounds, castShadowPaint)
                        this@drawWithContent.drawContent()
                        canvas.restore()
                    }
                    withTransform({ translate(exX, exY) }) {
                        canvas.saveLayer(layerBounds, extrudePaint)
                        this@drawWithContent.drawContent()
                        canvas.restore()
                    }
                }

                if (weightTexture) {
                    canvas.saveLayer(layerBounds, fgPaint)
                    drawContent()
                    val (bx, by) = Lyric3dTiltMath.computeWeightTextureHighlightBias(yawRad, pitchRad)
                    val w = size.width
                    val h = size.height
                    val tiltIntensity = (0.14f + (abs(yawRad) + abs(pitchRad)) * 0.24f).coerceIn(0.14f, 0.26f)
                    val textureBrush = Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = tiltIntensity * 0.65f),
                        (bx * 0.45f).coerceIn(0.08f, 0.40f) to Color(0xFFBFE9FF).copy(alpha = tiltIntensity * 0.35f),
                        0.52f to Color.Black.copy(alpha = tiltIntensity * 0.22f),
                        (0.68f + by * 0.2f).coerceIn(0.62f, 0.88f) to Color.White.copy(alpha = tiltIntensity * 0.48f),
                        1.0f to Color(0xFF0A0F1A).copy(alpha = tiltIntensity * 0.72f),
                        start = Offset(0f, 0f),
                        end = Offset(w * (0.4f + bx * 0.8f), h * (0.5f + by * 0.6f))
                    )
                    drawRect(brush = textureBrush, blendMode = BlendMode.SrcAtop)
                    canvas.restore()
                } else {
                    drawContent()
                }
            }
    }
}
