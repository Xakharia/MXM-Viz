package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.SystemClock
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

internal object DepthTiltController {
    @Volatile
    var dragTiltX: Float = 0f
        private set

    @Volatile
    var dragTiltY: Float = 0f
        private set

    @Volatile
    var lastMultiTouchUptimeMs: Long = 0L
        private set

    fun addDragDelta(dxNorm: Float, dyNorm: Float) {
        dragTiltX = (dragTiltX + dxNorm * 1.45f).coerceIn(-0.78f, 0.78f)
        dragTiltY = (dragTiltY - dyNorm * 1.35f).coerceIn(-0.68f, 0.68f)
    }

    fun markMultiTouchActive() {
        lastMultiTouchUptimeMs = SystemClock.uptimeMillis()
    }

    fun isRecentMultiTouch(windowMs: Long = 380L): Boolean =
        (SystemClock.uptimeMillis() - lastMultiTouchUptimeMs) < windowMs

    fun resetDragTilt() {
        dragTiltX = 0f
        dragTiltY = 0f
    }
}

/**
 * Intercepts two-finger drag gestures on the stage surface to tilt the 3D Depth camera
 * while leaving single-finger swipes (style cycling / volume gestures) untouched.
 */
fun Modifier.depthTwoFingerTiltGesture(enabled: Boolean): Modifier {
    if (!enabled) return this
    return this.pointerInput(Unit) {
        awaitPointerEventScope {
            var prevCenterX = 0f
            var prevCenterY = 0f
            var trackingTwoFingers = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.filter { it.pressed }
                if (pressed.size >= 2) {
                    DepthTiltController.markMultiTouchActive()
                    var sumX = 0f
                    var sumY = 0f
                    for (p in pressed) {
                        sumX += p.position.x
                        sumY += p.position.y
                    }
                    val cx = sumX / pressed.size
                    val cy = sumY / pressed.size
                    if (trackingTwoFingers) {
                        val w = size.width.coerceAtLeast(1).toFloat()
                        val h = size.height.coerceAtLeast(1).toFloat()
                        val dxNorm = (cx - prevCenterX) / w
                        val dyNorm = (cy - prevCenterY) / h
                        if (abs(dxNorm) < 0.25f && abs(dyNorm) < 0.25f) {
                            DepthTiltController.addDragDelta(dxNorm, dyNorm)
                        }
                    }
                    prevCenterX = cx
                    prevCenterY = cy
                    trackingTwoFingers = true
                    for (p in pressed) {
                        p.consume()
                    }
                } else {
                    if (trackingTwoFingers) {
                        DepthTiltController.markMultiTouchActive()
                    }
                    trackingTwoFingers = false
                }
            }
        }
    }
}

internal data class DepthParticleMesh(
    val side: Int,
    val particleCount: Int,
    val floatsPerVertex: Int,
    val vertexBuffer: FloatBuffer
)

internal class DepthAdaptiveQuality {
    var qualityTier: Int = 0
        private set

    private var smoothedFps: Float = -1f
    private var lastTargetFps: Int = -1
    private var lowFpsStreak: Int = 0
    private var goodFpsStreak: Int = 0

    val activeStrata: Int
        get() = when (qualityTier) {
            0 -> 4
            1 -> 3
            2 -> 2
            else -> 1
        }

    val activeSmokeLayers: Int
        get() = when (qualityTier) {
            0 -> 6
            1 -> 5
            2 -> 4
            else -> 2
        }

    val pointSizeMultiplier: Float
        get() = when (qualityTier) {
            0 -> 1.00f
            1 -> 1.12f
            2 -> 1.28f
            else -> 1.52f
        }

    fun activeParticleCount(totalParticles: Int): Int {
        if (totalParticles <= 0) return 0
        return ((totalParticles.toLong() * activeStrata) / 4L)
            .toInt()
            .coerceIn(1, totalParticles)
    }

    fun reset(targetFps: Int = lastTargetFps.coerceAtLeast(30)) {
        lastTargetFps = targetFps.coerceIn(30, 90)
        smoothedFps = lastTargetFps.toFloat()
        lowFpsStreak = 0
        goodFpsStreak = 0
    }

    fun recordFrame(frameIntervalMs: Float, targetFps: Int): Int {
        val safeTarget = targetFps.coerceIn(30, 90)
        if (safeTarget != lastTargetFps || smoothedFps <= 0f) {
            lastTargetFps = safeTarget
            smoothedFps = safeTarget.toFloat()
            lowFpsStreak = 0
            goodFpsStreak = 0
        }

        val clampedMs = frameIntervalMs.coerceIn(1f, 500f)
        val instFps = (1000f / clampedMs).coerceAtMost(safeTarget.toFloat())
        smoothedFps += (instFps - smoothedFps) * 0.14f

        val dropThreshold = safeTarget * 0.78f
        val recoverThreshold = safeTarget * 0.92f

        if (smoothedFps < dropThreshold) {
            lowFpsStreak++
            goodFpsStreak = 0
            if (lowFpsStreak >= STEP_DOWN_FRAMES && qualityTier < MAX_TIER) {
                qualityTier++
                lowFpsStreak = 0
                smoothedFps = safeTarget * 0.88f
            }
        } else if (smoothedFps >= recoverThreshold && qualityTier > 0) {
            goodFpsStreak++
            lowFpsStreak = 0
            if (goodFpsStreak >= STEP_UP_FRAMES) {
                qualityTier--
                goodFpsStreak = 0
            }
        } else {
            if (lowFpsStreak > 0) lowFpsStreak--
            if (goodFpsStreak > 0) goodFpsStreak--
        }
        return qualityTier
    }

    private companion object {
        const val MAX_TIER = 3
        const val STEP_DOWN_FRAMES = 20
        const val STEP_UP_FRAMES = 180
    }
}

internal object DepthFieldProcessor {
    const val DEFAULT_GRID_SIDE = 250
    const val FLOATS_PER_VERTEX = 7 // nx, ny, r, g, b, depth, seed

    fun buildParticleMesh(
        albumBitmap: Bitmap?,
        primaryRgb: FloatArray,
        secondaryRgb: FloatArray,
        gridSide: Int = DEFAULT_GRID_SIDE
    ): DepthParticleMesh {
        val side = gridSide.coerceIn(32, 256)
        val total = side * side
        val colors = FloatArray(total * 3)
        val luma = FloatArray(total)

        if (albumBitmap != null && !albumBitmap.isRecycled && albumBitmap.width > 0 && albumBitmap.height > 0) {
            val scaled = if (albumBitmap.width == side && albumBitmap.height == side) {
                albumBitmap
            } else {
                Bitmap.createScaledBitmap(albumBitmap, side, side, true)
            }
            val pixels = IntArray(total)
            scaled.getPixels(pixels, 0, side, 0, 0, side, side)
            if (scaled !== albumBitmap) {
                scaled.recycle()
            }
            for (i in 0 until total) {
                val px = pixels[i]
                val r = AndroidColor.red(px) / 255f
                val g = AndroidColor.green(px) / 255f
                val b = AndroidColor.blue(px) / 255f
                colors[i * 3] = r
                colors[i * 3 + 1] = g
                colors[i * 3 + 2] = b
                luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
            }
        } else {
            fillFallbackGradient(
                side = side,
                primaryRgb = primaryRgb,
                secondaryRgb = secondaryRgb,
                outColors = colors,
                outLuma = luma
            )
        }

        val depth = estimateDepthFromLumaWithCenterBias(luma, side, blurRadius = 5)
        val vertices = FloatArray(total * FLOATS_PER_VERTEX)

        // Store particles in 4 spatial strata (quincunx subgrids) so lowering particle count
        // dynamically keeps uniform full-image coverage without rebuilding the VBO.
        var writePtr = 0
        for (pass in 0 until 4) {
            val rowParity = when (pass) {
                0 -> 0
                1 -> 1
                2 -> 0
                else -> 1
            }
            val colParity = when (pass) {
                0 -> 0
                1 -> 1
                2 -> 1
                else -> 0
            }
            var y = rowParity
            while (y < side) {
                val ny = 1f - (y / (side - 1f)) * 2f // flip Y so top of album art is +Y in GL
                var x = colParity
                while (x < side) {
                    val nx = (x / (side - 1f)) * 2f - 1f
                    val idx = y * side + x
                    val cBase = idx * 3
                    vertices[writePtr++] = nx
                    vertices[writePtr++] = ny
                    vertices[writePtr++] = colors[cBase]
                    vertices[writePtr++] = colors[cBase + 1]
                    vertices[writePtr++] = colors[cBase + 2]
                    vertices[writePtr++] = depth[idx]
                    vertices[writePtr++] = hashSeed01(x, y)
                    x += 2
                }
                y += 2
            }
        }

        val bb = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder())
        val fb = bb.asFloatBuffer().put(vertices)
        fb.position(0)
        return DepthParticleMesh(
            side = side,
            particleCount = total,
            floatsPerVertex = FLOATS_PER_VERTEX,
            vertexBuffer = fb
        )
    }

    internal fun fillFallbackGradient(
        side: Int,
        primaryRgb: FloatArray,
        secondaryRgb: FloatArray,
        outColors: FloatArray,
        outLuma: FloatArray
    ) {
        val pR = primaryRgb.getOrElse(0) { 0f }.coerceIn(0f, 1f)
        val pG = primaryRgb.getOrElse(1) { 0.85f }.coerceIn(0f, 1f)
        val pB = primaryRgb.getOrElse(2) { 1f }.coerceIn(0f, 1f)
        val sR = secondaryRgb.getOrElse(0) { 0.55f }.coerceIn(0f, 1f)
        val sG = secondaryRgb.getOrElse(1) { 0.25f }.coerceIn(0f, 1f)
        val sB = secondaryRgb.getOrElse(2) { 1f }.coerceIn(0f, 1f)

        for (y in 0 until side) {
            val v = y / (side - 1f)
            val ny = v * 2f - 1f
            for (x in 0 until side) {
                val u = x / (side - 1f)
                val nx = u * 2f - 1f
                val dist = sqrt(nx * nx + ny * ny)
                val glow = exp((-dist * dist * 1.4f).toDouble()).toFloat()
                val ring = 0.5f + 0.5f * cos(dist * 7.5f - u * 1.8f)
                val mixT = (0.35f * u + 0.35f * v + 0.30f * ring).coerceIn(0f, 1f)

                val baseR = pR * (1f - mixT) + sR * mixT
                val baseG = pG * (1f - mixT) + sG * mixT
                val baseB = pB * (1f - mixT) + sB * mixT
                val gain = 0.28f + glow * 0.72f + ring * 0.16f

                val r = (baseR * gain + glow * 0.14f).coerceIn(0f, 1f)
                val g = (baseG * gain + glow * 0.14f).coerceIn(0f, 1f)
                val b = (baseB * gain + glow * 0.16f).coerceIn(0f, 1f)

                val idx = y * side + x
                outColors[idx * 3] = r
                outColors[idx * 3 + 1] = g
                outColors[idx * 3 + 2] = b
                outLuma[idx] = 0.299f * r + 0.587f * g + 0.114f * b
            }
        }
    }

    /**
     * Estimates normalized 0..1 per-pixel depth from separable blurred brightness
     * combined with a radial center bias so subjects pop forward in 3D relief.
     */
    internal fun estimateDepthFromLumaWithCenterBias(
        luma: FloatArray,
        side: Int,
        blurRadius: Int = 5
    ): FloatArray {
        val blurred = separableBoxBlur2Pass(luma, side, blurRadius)
        val out = FloatArray(side * side)
        val denom = (side - 1).coerceAtLeast(1).toFloat()
        for (y in 0 until side) {
            val ny = (y / denom) * 2f - 1f
            val row = y * side
            for (x in 0 until side) {
                val nx = (x / denom) * 2f - 1f
                val distSq = nx * nx + ny * ny
                val centerBias = exp((-distSq * 1.15f).toDouble()).toFloat()
                val idx = row + x
                out[idx] = (blurred[idx] * 0.65f + centerBias * 0.35f).coerceIn(0f, 1f)
            }
        }
        return out
    }

    private fun separableBoxBlur2Pass(src: FloatArray, side: Int, radius: Int): FloatArray {
        val temp = FloatArray(src.size)
        val dst = src.copyOf()
        val r = radius.coerceIn(1, 12)
        val window = (r * 2 + 1).toFloat()

        repeat(2) {
            // Horizontal pass
            for (y in 0 until side) {
                val row = y * side
                var sum = 0f
                for (k in -r..r) {
                    val cx = k.coerceIn(0, side - 1)
                    sum += dst[row + cx]
                }
                for (x in 0 until side) {
                    temp[row + x] = sum / window
                    val addIdx = (x + r + 1).coerceIn(0, side - 1)
                    val remIdx = (x - r).coerceIn(0, side - 1)
                    sum += dst[row + addIdx] - dst[row + remIdx]
                }
            }
            // Vertical pass
            for (x in 0 until side) {
                var sum = 0f
                for (k in -r..r) {
                    val cy = k.coerceIn(0, side - 1)
                    sum += temp[cy * side + x]
                }
                for (y in 0 until side) {
                    dst[y * side + x] = (sum / window).coerceIn(0f, 1f)
                    val addIdx = (y + r + 1).coerceIn(0, side - 1)
                    val remIdx = (y - r).coerceIn(0, side - 1)
                    sum += temp[addIdx * side + x] - temp[remIdx * side + x]
                }
            }
        }
        return dst
    }

    private fun hashSeed01(x: Int, y: Int): Float {
        var n = x * 374761393 + y * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return ((n ushr 8) and 0xFFFFFF) / 16777215f
    }
}
