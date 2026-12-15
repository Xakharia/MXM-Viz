package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal data class GaussianSplatCloudData(
    val splatCount: Int,
    val floatsPerSplat: Int,
    val floats: FloatArray,
    val artworkAspect: Float,
    val depthField: FloatArray,
    val fieldSide: Int
)

/**
 * Pure-Kotlin 50,000-splat anisotropic 3D Gaussian generator from album artwork + depth map.
 * Generates edge-aligned 3D Gaussian ellipsoids distributed with uniform stratified coverage
 * and gradient-oriented anisotropy, bucket-sorted back-to-front by normalized depth for
 * smooth volumetric compositing in OpenGL ES 3.0+ instanced rendering.
 */
internal object GaussianSplatGenerator {

    const val DEFAULT_SPLAT_COUNT = 50_000
    const val MAX_SPLAT_COUNT = 70_000 // 140% of 50,000
    const val FLOATS_PER_SPLAT = 12 // nx, ny, depth01, rotRad | scaleX, scaleY, opacity, edgeWeight | r, g, b, seed01
    const val BYTES_PER_SPLAT = FLOATS_PER_SPLAT * 4

    // Low-discrepancy R2 constants for hole-free stratified 2D artwork coverage
    private const val R2_A1 = 0.7548776662466927
    private const val R2_A2 = 0.5698402909980532

    fun generateFromBitmap(
        albumBitmap: Bitmap?,
        primaryRgb: FloatArray,
        secondaryRgb: FloatArray,
        splatCount: Int = DEFAULT_SPLAT_COUNT
    ): GaussianSplatCloudData {
        val sampleSide = 256
        val pixelTotal = sampleSide * sampleSide
        val rgb = FloatArray(pixelTotal * 3)
        val luma = FloatArray(pixelTotal)
        val artworkAspect: Float

        if (albumBitmap != null && !albumBitmap.isRecycled && albumBitmap.width > 0 && albumBitmap.height > 0) {
            artworkAspect = (albumBitmap.width.toFloat() / albumBitmap.height.toFloat()).coerceIn(0.35f, 3.0f)
            val sampled = Bitmap.createScaledBitmap(albumBitmap, sampleSide, sampleSide, true)
            val pixels = IntArray(pixelTotal)
            sampled.getPixels(pixels, 0, sampleSide, 0, 0, sampleSide, sampleSide)
            if (sampled !== albumBitmap) {
                sampled.recycle()
            }
            for (i in 0 until pixelTotal) {
                val px = pixels[i]
                val r = AndroidColor.red(px) / 255f
                val g = AndroidColor.green(px) / 255f
                val b = AndroidColor.blue(px) / 255f
                rgb[i * 3] = r
                rgb[i * 3 + 1] = g
                rgb[i * 3 + 2] = b
                luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
            }
        } else {
            artworkAspect = 1.0f
            val grad = DepthFieldProcessor.generateFallbackGradientData(
                texSize = sampleSide,
                primaryRgb = primaryRgb,
                secondaryRgb = secondaryRgb
            )
            for (i in 0 until pixelTotal) {
                val px = grad.argbPixels[i]
                rgb[i * 3] = AndroidColor.red(px) / 255f
                rgb[i * 3 + 1] = AndroidColor.green(px) / 255f
                rgb[i * 3 + 2] = AndroidColor.blue(px) / 255f
                luma[i] = grad.luma[i]
            }
        }

        return generateFromField(
            rgb = rgb,
            luma = luma,
            fieldSide = sampleSide,
            artworkAspect = artworkAspect,
            splatCount = splatCount
        )
    }

    fun generateFromField(
        rgb: FloatArray,
        luma: FloatArray,
        fieldSide: Int,
        artworkAspect: Float = 1.0f,
        splatCount: Int = DEFAULT_SPLAT_COUNT
    ): GaussianSplatCloudData {
        val count = splatCount.coerceIn(100, 80_000)
        val side = fieldSide.coerceAtLeast(16)
        val totalPixels = side * side
        val safeLuma = if (luma.size >= totalPixels) luma else FloatArray(totalPixels) { i ->
            luma.getOrElse(i) { 0.5f }
        }
        val safeRgb = if (rgb.size >= totalPixels * 3) rgb else FloatArray(totalPixels * 3) { 0.5f }

        // Smooth macro 3D relief + local plateau so surfaces glide smoothly without distortion
        val macroDepth = DepthFieldProcessor.estimateDepthFromLumaWithCenterBias(
            luma = safeLuma,
            side = side,
            blurRadius = 6
        )
        val plateauDepth = DepthFieldProcessor.separableBoxBlur2Pass(macroDepth, side, radius = 8)
        val localLumaAvg = DepthFieldProcessor.separableBoxBlur2Pass(safeLuma, side, radius = 4)

        // Identify sharp high-contrast glyph/text strokes vs smooth image body
        val strokeRaw = FloatArray(totalPixels)
        for (y in 0 until side) {
            val row = y * side
            val yPrev = max(y - 1, 0)
            val yNext = min(y + 1, side - 1)
            for (x in 0 until side) {
                val xPrev = max(x - 1, 0)
                val xNext = min(x + 1, side - 1)
                val idx = row + x
                val gx = safeLuma[row + xNext] - safeLuma[row + xPrev]
                val gy = safeLuma[yPrev * side + x] - safeLuma[yNext * side + x]
                val grad = sqrt(gx * gx + gy * gy)
                val contrast = abs(safeLuma[idx] - localLumaAvg[idx])
                strokeRaw[idx] = ((contrast * 2.9f + grad * 1.35f - 0.14f) * 3.1f).coerceIn(0f, 1f)
            }
        }
        val strokeCenter = DepthFieldProcessor.separableBoxBlur2Pass(strokeRaw, side, radius = 1)
        val bevelSkirt = DepthFieldProcessor.separableBoxBlur2Pass(strokeCenter, side, radius = 3)

        // Compose final depth: smooth 3D volume + flat-topped beveled relief for sharp text + edge falloff
        val depth = FloatArray(totalPixels)
        for (y in 0 until side) {
            val v = y / (side - 1).coerceAtLeast(1).toFloat()
            val edgeY = smoothstep01(0.0f, 0.18f, min(v, 1f - v))
            val row = y * side
            for (x in 0 until side) {
                val u = x / (side - 1).coerceAtLeast(1).toFloat()
                val edgeX = smoothstep01(0.0f, 0.18f, min(u, 1f - u))
                // Near artwork borders, attenuate 3D extrusion smoothly to prevent edge warping
                val edge3dMask = edgeX * edgeY
                val idx = row + x
                val stroke = strokeCenter[idx]
                val skirt = bevelSkirt[idx]
                val bevelPresence = max(stroke, skirt).coerceIn(0f, 1f)
                val baseSurface = macroDepth[idx] * (1f - bevelPresence * 0.85f) + plateauDepth[idx] * (bevelPresence * 0.85f)
                val bevelRelief = stroke * 0.11f + skirt * 0.055f
                depth[idx] = ((baseSurface + bevelRelief) * edge3dMask).coerceIn(0f, 1f)
            }
        }

        val rawFloats = FloatArray(count * FLOATS_PER_SPLAT)
        val depthBuckets = 128
        val bucketCounts = IntArray(depthBuckets)
        val splatBuckets = IntArray(count)

        val baseSize = (2.22f / sqrt(DEFAULT_SPLAT_COUNT.toFloat())) * 1.48f
        val maxIdx = side - 1

        var ptr = 0
        for (i in 0 until count) {
            val u = ((0.5 + i * R2_A1) % 1.0).toFloat().coerceIn(0.002f, 0.998f)
            val v = ((0.5 + i * R2_A2) % 1.0).toFloat().coerceIn(0.002f, 0.998f)
            val seed01 = hash01(i, 7919)
            val seedSub = hash01(i, 3571)

            // Normalized local quad space [-1, 1] matching Depth Stage mesh orientation (+Y = up)
            val nx = u * 2f - 1f
            val ny = 1f - v * 2f

            val fx = u * maxIdx
            val fy = v * maxIdx
            val ix = fx.toInt().coerceIn(0, maxIdx)
            val iy = fy.toInt().coerceIn(0, maxIdx)
            val ix1 = min(ix + 1, maxIdx)
            val iy1 = min(iy + 1, maxIdx)
            val tx = fx - ix
            val ty = fy - iy

            // Bilinear depth & RGB lookup
            val idx00 = iy * side + ix
            val idx10 = iy * side + ix1
            val idx01 = iy1 * side + ix
            val idx11 = iy1 * side + ix1

            val dTop = depth[idx00] + (depth[idx10] - depth[idx00]) * tx
            val dBot = depth[idx01] + (depth[idx11] - depth[idx01]) * tx
            val d01 = (dTop + (dBot - dTop) * ty).coerceIn(0f, 1f)

            val r = bilerpChannel(safeRgb, idx00, idx10, idx01, idx11, 0, tx, ty)
            val g = bilerpChannel(safeRgb, idx00, idx10, idx01, idx11, 1, tx, ty)
            val b = bilerpChannel(safeRgb, idx00, idx10, idx01, idx11, 2, tx, ty)

            val centerIdx = iy * side + ix
            val strokeWeight = strokeCenter[centerIdx].coerceIn(0f, 1f)
            val bevelWeight = max(strokeWeight, bevelSkirt[centerIdx] * 0.65f).coerceIn(0f, 1f)

            // Gentle smooth contour orientation only; keep crisp text/strokes un-sheared and circular
            val ixPrev = max(ix - 1, 0)
            val iyPrev = max(iy - 1, 0)
            val gx = localLumaAvg[iy * side + ix1] - localLumaAvg[iy * side + ixPrev]
            val gy = localLumaAvg[iyPrev * side + ix] - localLumaAvg[iy1 * side + ix]
            val gradMag = sqrt(gx * gx + gy * gy).coerceIn(0f, 1f)
            val rotRad = if (strokeWeight < 0.25f && gradMag > 0.02f) {
                atan2(gy.toDouble(), gx.toDouble()).toFloat() + (PI.toFloat() * 0.5f)
            } else {
                0f
            }

            // Smooth near-isotropic Gaussians in body (zero streaking distortion); crisp tight circular splats on text
            val anisotropy = if (strokeWeight > 0.25f) 1.0f else (1.0f + (gradMag * 0.45f).coerceIn(0f, 0.16f))
            val scaleFactor = if (strokeWeight > 0.25f) {
                0.80f + seedSub * 0.10f
            } else {
                1.08f + seedSub * 0.12f
            }
            val scaleX = (baseSize * scaleFactor * anisotropy).coerceIn(0.0045f, 0.042f)
            val scaleY = (baseSize * scaleFactor / anisotropy).coerceIn(0.0045f, 0.040f)
            val opacity = (0.86f + strokeWeight * 0.11f + d01 * 0.03f).coerceIn(0.82f, 0.98f)

            rawFloats[ptr++] = nx
            rawFloats[ptr++] = ny
            rawFloats[ptr++] = d01
            rawFloats[ptr++] = rotRad
            rawFloats[ptr++] = scaleX
            rawFloats[ptr++] = scaleY
            rawFloats[ptr++] = opacity
            rawFloats[ptr++] = bevelWeight
            rawFloats[ptr++] = r
            rawFloats[ptr++] = g
            rawFloats[ptr++] = b
            rawFloats[ptr++] = seed01

            val bIdx = (d01 * (depthBuckets - 1)).toInt().coerceIn(0, depthBuckets - 1)
            splatBuckets[i] = bIdx
            bucketCounts[bIdx]++
        }

        // O(N) back-to-front bucket sort by quantized depth (lowest z first, foreground highlights last)
        val bucketOffsets = IntArray(depthBuckets)
        var runningOffset = 0
        for (b in 0 until depthBuckets) {
            bucketOffsets[b] = runningOffset
            runningOffset += bucketCounts[b]
        }

        val sortedFloats = FloatArray(rawFloats.size)
        for (i in 0 until count) {
            val b = splatBuckets[i]
            val dstSlot = bucketOffsets[b]++
            System.arraycopy(rawFloats, i * FLOATS_PER_SPLAT, sortedFloats, dstSlot * FLOATS_PER_SPLAT, FLOATS_PER_SPLAT)
        }

        return GaussianSplatCloudData(
            splatCount = count,
            floatsPerSplat = FLOATS_PER_SPLAT,
            floats = sortedFloats,
            artworkAspect = artworkAspect.coerceIn(0.35f, 3.0f),
            depthField = depth,
            fieldSide = side
        )
    }

    fun toDirectFloatBuffer(data: GaussianSplatCloudData): FloatBuffer {
        return ByteBuffer.allocateDirect(data.floats.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data.floats)
                position(0)
            }
    }

    private fun smoothstep01(edge0: Float, edge1: Float, x: Float): Float {
        val span = (edge1 - edge0).coerceAtLeast(1e-4f)
        val t = ((x - edge0) / span).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun bilerpChannel(
        rgb: FloatArray,
        idx00: Int,
        idx10: Int,
        idx01: Int,
        idx11: Int,
        channel: Int,
        tx: Float,
        ty: Float
    ): Float {
        val v00 = rgb[idx00 * 3 + channel]
        val v10 = rgb[idx10 * 3 + channel]
        val v01 = rgb[idx01 * 3 + channel]
        val v11 = rgb[idx11 * 3 + channel]
        val top = v00 + (v10 - v00) * tx
        val bot = v01 + (v11 - v01) * tx
        return (top + (bot - top) * ty).coerceIn(0f, 1f)
    }

    private fun hash01(idx: Int, salt: Int): Float {
        var n = idx * 374761393 + salt * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return ((n ushr 8) and 0xFFFFFF) / 16777215f
    }
}
