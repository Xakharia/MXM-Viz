package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.example.ui.lyrics.globalLyric3dTiltAndShadow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Shared single-source-of-truth tilting engine for Depth Stage.
 * Combines phone rotation sensor (left/right & up/down), two-finger drag,
 * and automatic left-right parallax movement that activates after 5 seconds
 * of standing still. Drives both the OpenGL camera/materials and the Compose
 * lyric overlays sitting on top of the depth image.
 */
internal object DepthTiltController {
    const val AUTO_START_STILLNESS_SEC = 5.0f

    @Volatile
    var dragTiltX: Float = 0f
        private set

    @Volatile
    var dragTiltY: Float = 0f
        private set

    @Volatile
    var lastMultiTouchMs: Long = 0L
        private set

    @Volatile
    var currentYaw: Float = 0f
        private set

    @Volatile
    var currentPitch: Float = 0f
        private set

    @Volatile
    var userTiltX: Float = 0f
        private set

    @Volatile
    var userTiltY: Float = 0f
        private set

    @Volatile
    var tiltVelocityX: Float = 0f
        private set

    @Volatile
    var tiltVelocityY: Float = 0f
        private set

    @Volatile
    var stillSeconds: Float = 0f
        private set

    @Volatile
    var autoMotionBlend: Float = 0f
        private set

    private var hasPrevRawTilt = false
    private var prevSensorX = 0f
    private var prevSensorY = 0f
    private var prevDragX = 0f
    private var prevDragY = 0f
    private var autoPhase = 0f

    fun addDragDelta(dxNorm: Float, dyNorm: Float) {
        dragTiltX = (dragTiltX + dxNorm * 1.35f).coerceIn(-0.55f, 0.55f)
        dragTiltY = (dragTiltY - dyNorm * 1.25f).coerceIn(-0.48f, 0.48f)
    }

    fun markMultiTouchActive() {
        lastMultiTouchMs = System.nanoTime() / 1_000_000L
    }

    fun isRecentMultiTouch(windowMs: Long = 380L): Boolean {
        val last = lastMultiTouchMs
        if (last == 0L) return false
        val now = System.nanoTime() / 1_000_000L
        return (now - last) in 0L until windowMs
    }

    @Volatile
    var recalibrateNonce: Int = 0
        private set

    @Volatile
    var resetSandNonce: Int = 0
        private set

    fun requestRecalibrate() {
        resetDragTilt()
        recalibrateNonce++
    }

    fun requestResetSand() {
        resetSandNonce++
    }

    fun resetDragTilt() {
        dragTiltX = 0f
        dragTiltY = 0f
    }

    fun resetSimulation(initialStillSeconds: Float = 0f) {
        hasPrevRawTilt = false
        stillSeconds = initialStillSeconds.coerceAtLeast(0f)
        autoMotionBlend = if (stillSeconds >= AUTO_START_STILLNESS_SEC) 1f else 0f
        tiltVelocityX = 0f
        tiltVelocityY = 0f
    }

    fun stepFrame(
        sensorX: Float,
        sensorY: Float,
        dtSec: Float,
        movementAmount: Float,
        movementSpeed: Float
    ): Pair<Float, Float> {
        val safeDt = dtSec.coerceIn(0.001f, 0.1f)
        val safeDragX = dragTiltX
        val safeDragY = dragTiltY

        if (!hasPrevRawTilt) {
            prevSensorX = sensorX
            prevSensorY = sensorY
            prevDragX = safeDragX
            prevDragY = safeDragY
            hasPrevRawTilt = true
        }

        val dSensorX = sensorX - prevSensorX
        val dSensorY = sensorY - prevSensorY
        val dDragX = safeDragX - prevDragX
        val dDragY = safeDragY - prevDragY
        prevSensorX = sensorX
        prevSensorY = sensorY
        prevDragX = safeDragX
        prevDragY = safeDragY

        val sensorMoveMag = sqrt(dSensorX * dSensorX + dSensorY * dSensorY)
        val dragMoveMag = sqrt(dDragX * dDragX + dDragY * dDragY)

        // Ignore tiny sensor micro-jitter when phone is resting still, but respond immediately to deliberate tilt
        val userMoved = sensorMoveMag > 0.0045f || dragMoveMag > 0.0015f || isRecentMultiTouch(120L)

        val rawCombinedX = (sensorX + safeDragX).coerceIn(-0.62f, 0.62f)
        val rawCombinedY = (sensorY + safeDragY).coerceIn(-0.52f, 0.52f)
        val instVelX = ((dSensorX + dDragX) / safeDt).coerceIn(-4f, 4f)
        val instVelY = ((dSensorY + dDragY) / safeDt).coerceIn(-4f, 4f)

        val velAlpha = (safeDt * 8f).coerceAtMost(1f)
        tiltVelocityX += (instVelX - tiltVelocityX) * velAlpha
        tiltVelocityY += (instVelY - tiltVelocityY) * velAlpha
        userTiltX = rawCombinedX
        userTiltY = rawCombinedY

        if (userMoved) {
            stillSeconds = 0f
            autoMotionBlend = (autoMotionBlend - safeDt * 2.6f).coerceAtLeast(0f)
        } else {
            stillSeconds += safeDt
            if (stillSeconds >= AUTO_START_STILLNESS_SEC) {
                val ramp = ((stillSeconds - AUTO_START_STILLNESS_SEC) / 1.3f).coerceIn(0f, 1f)
                autoMotionBlend += (ramp - autoMotionBlend) * (safeDt * 3.5f).coerceAtMost(1f)
            } else {
                autoMotionBlend = (autoMotionBlend - safeDt * 2.0f).coerceAtLeast(0f)
            }
        }

        val safeSpeed = movementSpeed.coerceIn(0.2f, 2.5f)
        val safeAmount = movementAmount.coerceIn(0.0f, 2.0f)
        autoPhase += safeDt * safeSpeed * 1.08f
        val autoParallaxYaw = sin(autoPhase) * 0.22f * safeAmount * autoMotionBlend

        val totalYaw = (rawCombinedX + autoParallaxYaw).coerceIn(-0.25f, 0.25f)
        val totalPitch = rawCombinedY.coerceIn(-0.25f, 0.25f)
        currentYaw = totalYaw
        currentPitch = totalPitch
        return totalYaw to totalPitch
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

/**
 * Synchronizes any Compose lyric overlay placed above the Depth Stage with the exact live
 * DepthTiltController camera angles & parallax without modifying individual lyric engines.
 */
fun Modifier.depthLyricOverlayTilt(
    enabled: Boolean = true,
    depthStrength: Float = 1.0f,
    castShadowsAndWeight: Boolean = true
): Modifier {
    if (!enabled) return this
    return this.globalLyric3dTiltAndShadow(
        tiltEnabled = true,
        castShadows = castShadowsAndWeight,
        weightTexture = castShadowsAndWeight,
        depthStrength = depthStrength
    )
}

/**
 * Pure-Kotlin geometry data for the sharp indexed bottom image mesh.
 */
internal data class DepthImageGeometry(
    val side: Int,
    val vertexCount: Int,
    val indexCount: Int,
    val floatsPerVertex: Int,
    val vertices: FloatArray,
    val indices: ShortArray,
    val luma: FloatArray,
    val depth: FloatArray,
    val sandHeight: FloatArray,
    val sandCavity: FloatArray,
    val artworkAspect: Float = 1.0f
)

/**
 * Pure-Kotlin fallback gradient data (packed ARGB ints + normalized luma).
 */
internal data class FallbackGradientData(
    val side: Int,
    val argbPixels: IntArray,
    val luma: FloatArray
)

/**
 * Sharp indexed triangle mesh representing the bottom album-art image layer shaped by depth.
 */
internal data class DepthImageMesh(
    val side: Int,
    val vertexCount: Int,
    val indexCount: Int,
    val floatsPerVertex: Int,
    val vertexBuffer: FloatBuffer,
    val indexBuffer: ShortBuffer,
    val textureBitmap: Bitmap,
    val ownsTextureBitmap: Boolean,
    val depthField: FloatArray,
    val sandHeight: FloatArray,
    val sandCavity: FloatArray,
    val artworkAspect: Float = 1.0f
)

/**
 * Independent top-layer point geometry for Sand grains in front of the image.
 */
internal data class DepthSandMesh(
    val grainCount: Int,
    val floatsPerGrain: Int,
    val vertexBuffer: FloatBuffer
)

/**
 * Independent top-layer transparent triangle mesh for Water surface in front of the image.
 */
internal data class DepthWaterMesh(
    val side: Int,
    val vertexCount: Int,
    val indexCount: Int,
    val floatsPerVertex: Int,
    val vertexBuffer: FloatBuffer,
    val indexBuffer: ShortBuffer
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

    val activeFireLayers: Int
        get() = when (qualityTier) {
            0 -> 4
            1 -> 3
            2 -> 2
            else -> 1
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
    const val IMAGE_MESH_SIDE = 128
    const val IMAGE_FLOATS_PER_VERTEX = 5 // nx, ny, u, v, depth
    const val SAND_GRID_SIDE = 140 // 19,600 grains across 4 strata
    const val SAND_FLOATS_PER_VERTEX = 5 // nx, ny, depth, seed1, seed2
    const val WATER_GRID_SIDE = 80
    const val WATER_FLOATS_PER_VERTEX = 4 // nx, ny, baseDepth, seed

    /**
     * Computes planeScale so the image quad just covers the perspective viewport
     * without zoom scaling: tan(22 deg) * camDist * max(1, viewportAspect).
     */
    fun computeSafePlaneScale(
        depthStrength: Float = 1.0f,
        movementAmount: Float = 1.0f,
        viewportAspect: Float,
        camDist: Float = 2.05f
    ): Float {
        val tan22 = tan(22.0 * Math.PI / 180.0).toFloat()
        val safeAspect = max(1f, viewportAspect.coerceAtLeast(0.1f))
        return tan22 * camDist * safeAspect * 1.0f
    }

    /**
     * Computes uncropped letterboxed/pillarboxed (planeScaleX, planeScaleY) so 100% of the
     * album artwork and all 4 edges stay clearly visible inside the viewport even during tilt.
     */
    fun computeUncroppedPlaneDims(
        artworkAspect: Float,
        viewportAspect: Float,
        depthStrength: Float = 1.0f,
        camDist: Float = 2.05f
    ): Pair<Float, Float> {
        val artAsp = artworkAspect.coerceIn(0.35f, 3.0f)
        val vpAsp = viewportAspect.coerceAtLeast(0.1f)
        val effDepth = depthStrength.coerceIn(0f, 2f)
        val targetZ = 0.20f * effDepth
        val zMax = 0.58f * effDepth
        val minDist = (camDist - (zMax - targetZ)).coerceAtLeast(0.85f)
        val tan22 = tan(22.0 * Math.PI / 180.0).toFloat()
        val fillFactor = 0.80f
        val frustumHalfH = tan22 * minDist * fillFactor
        val frustumHalfW = frustumHalfH * vpAsp
        val halfX = if (artAsp >= 1f) 1f else artAsp
        val halfY = if (artAsp >= 1f) 1f / artAsp else 1f
        val uniformScale = min(frustumHalfW / halfX, frustumHalfH / halfY).coerceAtLeast(0.12f)
        return (uniformScale * halfX) to (uniformScale * halfY)
    }

    /**
     * Builds the pure-Kotlin vertices + triangle indices + luma array for a sharp depth-shaped image mesh.
     */
    fun buildImageGeometry(
        luma: FloatArray,
        gridSide: Int = IMAGE_MESH_SIDE,
        artworkAspect: Float = 1.0f
    ): DepthImageGeometry {
        val side = gridSide.coerceIn(24, 160)
        val total = side * side
        val safeLuma = if (luma.size == total) luma else FloatArray(total) { idx -> luma.getOrElse(idx) { 0.5f } }
        val depth = estimateDepthFromLumaWithCenterBias(safeLuma, side, blurRadius = 2)
        val (sandHeight, sandCavity) = buildSandCollisionAndCavityMaps(safeLuma, depth, side)
        val vertices = FloatArray(total * IMAGE_FLOATS_PER_VERTEX)
        var ptr = 0
        for (y in 0 until side) {
            val v = y / (side - 1f)
            val ny = 1f - v * 2f
            val row = y * side
            for (x in 0 until side) {
                val u = x / (side - 1f)
                val nx = u * 2f - 1f
                vertices[ptr++] = nx
                vertices[ptr++] = ny
                vertices[ptr++] = u
                vertices[ptr++] = v
                vertices[ptr++] = depth[row + x]
            }
        }

        val cells = side - 1
        val indexCount = cells * cells * 6
        val indices = ShortArray(indexCount)
        var iPtr = 0
        for (y in 0 until cells) {
            val rowA = y * side
            val rowB = (y + 1) * side
            for (x in 0 until cells) {
                val tl = (rowA + x).toShort()
                val tr = (rowA + x + 1).toShort()
                val bl = (rowB + x).toShort()
                val br = (rowB + x + 1).toShort()
                indices[iPtr++] = tl
                indices[iPtr++] = bl
                indices[iPtr++] = tr
                indices[iPtr++] = tr
                indices[iPtr++] = bl
                indices[iPtr++] = br
            }
        }

        return DepthImageGeometry(
            side = side,
            vertexCount = total,
            indexCount = indexCount,
            floatsPerVertex = IMAGE_FLOATS_PER_VERTEX,
            vertices = vertices,
            indices = indices,
            luma = safeLuma,
            depth = depth,
            sandHeight = sandHeight,
            sandCavity = sandCavity,
            artworkAspect = artworkAspect.coerceIn(0.35f, 3.0f)
        )
    }

    /**
     * Builds the sharp indexed textured triangle mesh for the bottom album-art layer
     * and estimates depth on-device purely from blurred brightness + center bias.
     */
    fun buildImageMesh(
        albumBitmap: Bitmap?,
        primaryRgb: FloatArray,
        secondaryRgb: FloatArray,
        gridSide: Int = IMAGE_MESH_SIDE
    ): DepthImageMesh {
        val side = gridSide.coerceIn(24, 160)
        val total = side * side
        val luma = FloatArray(total)

        val texBitmap: Bitmap
        val ownsTex: Boolean
        val artworkAspect: Float
        if (albumBitmap != null && !albumBitmap.isRecycled && albumBitmap.width > 0 && albumBitmap.height > 0) {
            artworkAspect = (albumBitmap.width.toFloat() / albumBitmap.height.toFloat()).coerceIn(0.35f, 3.0f)
            val maxDim = max(albumBitmap.width, albumBitmap.height)
            texBitmap = if (maxDim > 768) {
                val scale = 768f / maxDim
                val scaledW = (albumBitmap.width * scale).toInt().coerceAtLeast(16)
                val scaledH = (albumBitmap.height * scale).toInt().coerceAtLeast(16)
                Bitmap.createScaledBitmap(albumBitmap, scaledW, scaledH, true)
            } else {
                albumBitmap
            }
            ownsTex = texBitmap !== albumBitmap

            val scaledLumaBmp = Bitmap.createScaledBitmap(texBitmap, side, side, true)
            val pixels = IntArray(total)
            scaledLumaBmp.getPixels(pixels, 0, side, 0, 0, side, side)
            if (scaledLumaBmp !== texBitmap) {
                scaledLumaBmp.recycle()
            }
            for (i in 0 until total) {
                val px = pixels[i]
                val r = AndroidColor.red(px) / 255f
                val g = AndroidColor.green(px) / 255f
                val b = AndroidColor.blue(px) / 255f
                luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
            }
        } else {
            artworkAspect = 1.0f
            texBitmap = buildFallbackGradientBitmap(
                texSize = 512,
                primaryRgb = primaryRgb,
                secondaryRgb = secondaryRgb
            )
            ownsTex = true
            val gradientLuma = generateFallbackGradientData(
                texSize = side,
                primaryRgb = primaryRgb,
                secondaryRgb = secondaryRgb
            ).luma
            gradientLuma.copyInto(luma)
        }

        val geom = buildImageGeometry(luma = luma, gridSide = side, artworkAspect = artworkAspect)
        val vb = ByteBuffer.allocateDirect(geom.vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(geom.vertices)
        vb.position(0)

        val ib = ByteBuffer.allocateDirect(geom.indices.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .put(geom.indices)
        ib.position(0)

        return DepthImageMesh(
            side = geom.side,
            vertexCount = geom.vertexCount,
            indexCount = geom.indexCount,
            floatsPerVertex = geom.floatsPerVertex,
            vertexBuffer = vb,
            indexBuffer = ib,
            textureBitmap = texBitmap,
            ownsTextureBitmap = ownsTex,
            depthField = geom.depth,
            sandHeight = geom.sandHeight,
            sandCavity = geom.sandCavity,
            artworkAspect = artworkAspect
        )
    }

    /**
     * Builds the independent Sand grain points across 4 progressive spatial strata
     * floating in front of the image.
     */
    fun buildSandGrainMesh(gridSide: Int = SAND_GRID_SIDE): DepthSandMesh {
        val side = gridSide.coerceIn(40, 180)
        val total = side * side
        val vertices = FloatArray(total * SAND_FLOATS_PER_VERTEX)
        var ptr = 0
        for (pass in 0 until 4) {
            val rowParity = if (pass == 1 || pass == 3) 1 else 0
            val colParity = if (pass == 1 || pass == 2) 1 else 0
            var y = rowParity
            while (y < side) {
                val baseNy = 1f - (y / (side - 1f)) * 2f
                var x = colParity
                while (x < side) {
                    val baseNx = (x / (side - 1f)) * 2f - 1f
                    val s1 = hashSeed01(x, y)
                    val s2 = hashSeed01(x + 911, y + 357)
                    val jitterX = (s1 - 0.5f) * (2.1f / side)
                    val jitterY = (s2 - 0.5f) * (2.1f / side)
                    val nx = (baseNx + jitterX).coerceIn(-1.05f, 1.05f)
                    val ny = (baseNy + jitterY).coerceIn(-1.05f, 1.05f)
                    val radialBias = exp((-(nx * nx + ny * ny) * 0.7f).toDouble()).toFloat()
                    val grainDepth = (0.28f + radialBias * 0.38f + s1 * 0.34f).coerceIn(0f, 1f)

                    vertices[ptr++] = nx
                    vertices[ptr++] = ny
                    vertices[ptr++] = grainDepth
                    vertices[ptr++] = s1
                    vertices[ptr++] = s2
                    x += 2
                }
                y += 2
            }
        }

        val vb = ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(vertices)
        vb.position(0)

        return DepthSandMesh(
            grainCount = total,
            floatsPerGrain = SAND_FLOATS_PER_VERTEX,
            vertexBuffer = vb
        )
    }

    /**
     * Builds the independent transparent Water surface grid floating in front of the image.
     */
    fun buildWaterSurfaceMesh(gridSide: Int = WATER_GRID_SIDE): DepthWaterMesh {
        val side = gridSide.coerceIn(24, 128)
        val total = side * side
        val vertices = FloatArray(total * WATER_FLOATS_PER_VERTEX)
        var ptr = 0
        for (y in 0 until side) {
            val v = y / (side - 1f)
            val ny = 1f - v * 2f
            for (x in 0 until side) {
                val u = x / (side - 1f)
                val nx = u * 2f - 1f
                val distSq = nx * nx + ny * ny
                val dome = exp((-distSq * 0.8f).toDouble()).toFloat()
                vertices[ptr++] = nx
                vertices[ptr++] = ny
                vertices[ptr++] = dome
                vertices[ptr++] = hashSeed01(x, y)
            }
        }

        val cells = side - 1
        val indexCount = cells * cells * 6
        val indices = ShortArray(indexCount)
        var iPtr = 0
        for (y in 0 until cells) {
            val rowA = y * side
            val rowB = (y + 1) * side
            for (x in 0 until cells) {
                val tl = (rowA + x).toShort()
                val tr = (rowA + x + 1).toShort()
                val bl = (rowB + x).toShort()
                val br = (rowB + x + 1).toShort()
                indices[iPtr++] = tl
                indices[iPtr++] = bl
                indices[iPtr++] = tr
                indices[iPtr++] = tr
                indices[iPtr++] = bl
                indices[iPtr++] = br
            }
        }

        val vb = ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(vertices)
        vb.position(0)

        val ib = ByteBuffer.allocateDirect(indices.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .put(indices)
        ib.position(0)

        return DepthWaterMesh(
            side = side,
            vertexCount = total,
            indexCount = indexCount,
            floatsPerVertex = WATER_FLOATS_PER_VERTEX,
            vertexBuffer = vb,
            indexBuffer = ib
        )
    }

    internal fun generateFallbackGradientData(
        texSize: Int,
        primaryRgb: FloatArray,
        secondaryRgb: FloatArray
    ): FallbackGradientData {
        val side = texSize.coerceIn(24, 512)
        val total = side * side
        val pixels = IntArray(total)
        val luma = FloatArray(total)
        val pR = primaryRgb.getOrElse(0) { 0f }.coerceIn(0f, 1f)
        val pG = primaryRgb.getOrElse(1) { 0.85f }.coerceIn(0f, 1f)
        val pB = primaryRgb.getOrElse(2) { 1f }.coerceIn(0f, 1f)
        val sR = secondaryRgb.getOrElse(0) { 0.55f }.coerceIn(0f, 1f)
        val sG = secondaryRgb.getOrElse(1) { 0.25f }.coerceIn(0f, 1f)
        val sB = secondaryRgb.getOrElse(2) { 1f }.coerceIn(0f, 1f)

        for (y in 0 until side) {
            val v = y / (side - 1f)
            val ny = v * 2f - 1f
            val row = y * side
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
                val gain = 0.30f + glow * 0.72f + ring * 0.16f

                val rF = (baseR * gain + glow * 0.14f).coerceIn(0f, 1f)
                val gF = (baseG * gain + glow * 0.14f).coerceIn(0f, 1f)
                val bF = (baseB * gain + glow * 0.16f).coerceIn(0f, 1f)

                val rI = (rF * 255f).toInt()
                val gI = (gF * 255f).toInt()
                val bI = (bF * 255f).toInt()
                val idx = row + x
                pixels[idx] = (0xFF shl 24) or (rI shl 16) or (gI shl 8) or bI
                luma[idx] = 0.299f * rF + 0.587f * gF + 0.114f * bF
            }
        }
        return FallbackGradientData(side = side, argbPixels = pixels, luma = luma)
    }

    internal fun buildFallbackGradientBitmap(
        texSize: Int,
        primaryRgb: FloatArray,
        secondaryRgb: FloatArray
    ): Bitmap {
        val data = generateFallbackGradientData(
            texSize = texSize.coerceIn(64, 512),
            primaryRgb = primaryRgb,
            secondaryRgb = secondaryRgb
        )
        return Bitmap.createBitmap(data.argbPixels, data.side, data.side, Bitmap.Config.ARGB_8888)
    }

    /**
     * Estimates normalized 0..1 per-pixel depth from separable blurred brightness (radius 2)
     * combined with 0.20 radial center bias, then stretches the 2%..98% range to 0..1.
     */
    internal fun estimateDepthFromLumaWithCenterBias(
        luma: FloatArray,
        side: Int,
        blurRadius: Int = 2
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
                out[idx] = (blurred[idx] * 0.80f + centerBias * 0.20f).coerceIn(0f, 1f)
            }
        }
        return stretchPercentile01(out, clipFraction = 0.02f)
    }

    /**
     * Computes a fine-detail Sand collision height map (image depth + high-pass brightness detail
     * so dark creases become deeper pockets) and a 0..1 cavity map measuring how far each point
     * sits below its local neighborhood.
     */
    internal fun buildSandCollisionAndCavityMaps(
        luma: FloatArray,
        imageDepth: FloatArray,
        side: Int
    ): Pair<FloatArray, FloatArray> {
        val total = side * side
        if (side <= 1 || luma.size < total || imageDepth.size < total) {
            return FloatArray(total) { 0.5f } to FloatArray(total) { 0f }
        }
        val blurredLuma = separableBoxBlur2Pass(luma, side, radius = 2)
        val sandHeight = FloatArray(total)
        for (i in 0 until total) {
            val fineDetail = luma[i] - blurredLuma[i]
            sandHeight[i] = (imageDepth[i] + fineDetail * 0.55f).coerceIn(0f, 1f)
        }
        val localAvg = separableBoxBlur2Pass(sandHeight, side, radius = 3)
        val cavity = FloatArray(total)
        for (i in 0 until total) {
            val below = localAvg[i] - sandHeight[i]
            cavity[i] = if (below > 0f) (below * 8.0f).coerceIn(0f, 1f) else 0f
        }
        return sandHeight to cavity
    }

    private fun stretchPercentile01(values: FloatArray, clipFraction: Float = 0.02f): FloatArray {
        val n = values.size
        if (n <= 2) return values
        val sorted = values.copyOf()
        sorted.sort()
        val lowIdx = (n * clipFraction).toInt().coerceIn(0, n - 1)
        val highIdx = (n * (1f - clipFraction)).toInt().coerceIn(lowIdx, n - 1)
        val lowVal = sorted[lowIdx]
        val highVal = sorted[highIdx]
        val span = highVal - lowVal
        if (span < 1e-4f) return values
        val invSpan = 1f / span
        for (i in 0 until n) {
            values[i] = ((values[i] - lowVal) * invSpan).coerceIn(0f, 1f)
        }
        return values
    }

    private fun separableBoxBlur2Pass(src: FloatArray, side: Int, radius: Int): FloatArray {
        val temp = FloatArray(src.size)
        val dst = src.copyOf()
        val r = radius.coerceIn(1, 12)
        val window = (r * 2 + 1).toFloat()

        repeat(2) {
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
