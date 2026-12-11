package com.example.ui.visualizer

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal data class SandPhysicsParams(
    val depthStrength: Float = 1.0f,
    val planeScale: Float = 1.52f,
    val boundX: Float = 0.55f,
    val boundY: Float = 0.55f,
    val gravityX: Float = 0f,
    val gravityY: Float = 0f,
    val gravityZ: Float = -1f,
    val weight: Float = 1.0f,
    val thickness: Float = 1.0f,
    val amount: Float = 1.0f,
    val refillSpeed: Float = 1.0f,
    val intensity: Float = 1.0f
)

internal class DepthHeightField(
    val side: Int,
    private val heights: FloatArray
) {
    fun sampleNormalizedHeight(nx: Float, ny: Float): Float {
        if (side <= 1 || heights.size < side * side) return 0.5f
        val u = (nx * 0.5f + 0.5f).coerceIn(0f, 1f)
        val v = (0.5f - ny * 0.5f).coerceIn(0f, 1f)
        val fx = u * (side - 1)
        val fy = v * (side - 1)
        val x0 = fx.toInt().coerceIn(0, side - 1)
        val y0 = fy.toInt().coerceIn(0, side - 1)
        val x1 = (x0 + 1).coerceAtMost(side - 1)
        val y1 = (y0 + 1).coerceAtMost(side - 1)
        val tx = fx - x0
        val ty = fy - y0

        val h00 = heights[y0 * side + x0]
        val h10 = heights[y0 * side + x1]
        val h01 = heights[y1 * side + x0]
        val h11 = heights[y1 * side + x1]

        val top = h00 + (h10 - h00) * tx
        val bot = h01 + (h11 - h01) * tx
        return top + (bot - top) * ty
    }

    fun sampleWorldZ(nx: Float, ny: Float, depthStrength: Float): Float {
        return sampleNormalizedHeight(nx, ny) * depthStrength.coerceIn(0f, 2f) * IMAGE_DEPTH_Z_SCALE
    }

    companion object {
        const val IMAGE_DEPTH_Z_SCALE = 0.58f

        fun flatDefault(side: Int = 32, value: Float = 0.5f): DepthHeightField =
            DepthHeightField(side, FloatArray(side * side) { value })
    }
}

/**
 * Pure-Kotlin Position-Based Dynamics (PBD) Sand solver with:
 * - Image depth height-field resting & slope normals
 * - Spatial-hash grain-grain collisions
 * - Static & dynamic Coulomb friction (~33 deg angle of repose at thickness=1.0 -> piles & avalanches)
 * - Edge spill-out + thin top refill stream
 * - Kick bounce & expanding Snare shockwave ring
 *
 * Used both as the CPU background-thread solver fallback (when ES 3.1 compute isn't available)
 * and as the deterministic unit-test reference engine.
 */
internal class SandPbdSimulation(
    val maxGrains: Int = DEFAULT_CPU_GRAINS
) {
    val posX = FloatArray(maxGrains)
    val posY = FloatArray(maxGrains)
    val posZ = FloatArray(maxGrains)
    private val prevX = FloatArray(maxGrains)
    private val prevY = FloatArray(maxGrains)
    private val prevZ = FloatArray(maxGrains)
    val velX = FloatArray(maxGrains)
    val velY = FloatArray(maxGrains)
    val velZ = FloatArray(maxGrains)
    val radius = FloatArray(maxGrains)
    val seed1 = FloatArray(maxGrains)
    val seed2 = FloatArray(maxGrains)
    val state = IntArray(maxGrains) // 0 = pooled, 1 = on-stage, 2 = falling off edge
    val groundZ = FloatArray(maxGrains)
    private val rippleGlow = FloatArray(maxGrains)

    private val cellHead = IntArray(GRID_CELL_COUNT)
    private val nextGrain = IntArray(maxGrains)

    private var heightField: DepthHeightField = DepthHeightField.flatDefault()
    private var rngState: Int = 0x517CC1B7

    private var refillCursor = 0
    private var refillBudget = 0f

    var snareWaveRadius = -1f
        private set
    private var snareWaveStrength = 0f

    var activeOnStageCount = 0
        private set

    init {
        initializeSeedField(initialParams = SandPhysicsParams(), fillRatio = 0.90f)
    }

    fun setHeightField(field: DepthHeightField) {
        heightField = field
    }

    fun initializeSeedField(
        initialParams: SandPhysicsParams,
        fillRatio: Float = 0.90f
    ) {
        val initialActive = (maxGrains * fillRatio.coerceIn(0f, 1f)).toInt().coerceIn(0, maxGrains)
        val densityScale = sqrt(20_000f / maxGrains.toFloat()).coerceIn(0.9f, 2.8f)
        val baseRadius = 0.0068f * densityScale
        val bx = initialParams.boundX.coerceIn(0.25f, 1.0f)
        val by = initialParams.boundY.coerceIn(0.25f, 1.0f)

        activeOnStageCount = 0
        for (i in 0 until maxGrains) {
            val s1 = hash01(i, 17)
            val s2 = hash01(i, 991)
            val s3 = hash01(i, 2137)
            seed1[i] = s1
            seed2[i] = s2
            radius[i] = baseRadius * (0.76f + s2 * 0.56f)
            rippleGlow[i] = 0f

            if (i < initialActive) {
                // Stratified quasi-random scatter with slightly denser central mound so initial surface shows crisp depth piling
                val rx = (s1 * 2f - 1f) * bx * 0.94f
                val ry = (s3 * 2f - 1f) * by * 0.94f
                val gz = heightField.sampleWorldZ(rx, ry, initialParams.depthStrength)
                posX[i] = rx
                posY[i] = ry
                posZ[i] = gz + radius[i] + s2 * 0.008f
                prevX[i] = posX[i]
                prevY[i] = posY[i]
                prevZ[i] = posZ[i]
                velX[i] = 0f
                velY[i] = 0f
                velZ[i] = 0f
                groundZ[i] = gz
                state[i] = STATE_ON_STAGE
                activeOnStageCount++
            } else {
                posX[i] = 0f
                posY[i] = by * 0.96f
                posZ[i] = -2f
                prevX[i] = 0f
                prevY[i] = by * 0.96f
                prevZ[i] = -2f
                velX[i] = 0f
                velY[i] = 0f
                velZ[i] = 0f
                groundZ[i] = 0f
                state[i] = STATE_POOLED
            }
        }
    }

    fun triggerKickImpulse(strength: Float, intensity: Float = 1.0f) {
        val s = (strength * intensity).coerceIn(0f, 2.5f)
        if (s <= 0.01f) return
        for (i in 0 until maxGrains) {
            if (state[i] != STATE_ON_STAGE) continue
            val angle = seed1[i] * (2f * PI.toFloat())
            val variance = 0.65f + seed2[i] * 0.70f
            velZ[i] += 0.68f * s * variance
            velX[i] += cos(angle) * 0.14f * s
            velY[i] += sin(angle) * 0.14f * s
        }
    }

    fun triggerSnareShockwave(strength: Float, intensity: Float = 1.0f) {
        snareWaveRadius = 0.01f
        snareWaveStrength = (strength * intensity).coerceIn(0f, 2.5f)
    }

    fun step(
        dtSec: Float,
        params: SandPhysicsParams,
        solverIterations: Int = 2
    ) {
        val dt = dtSec.coerceIn(0.004f, 0.025f)
        val planeScale = params.planeScale.coerceIn(1.0f, 2.6f)
        val invPlane = 1f / planeScale
        val bx = params.boundX.coerceIn(0.25f, 1.05f)
        val by = params.boundY.coerceIn(0.25f, 1.05f)
        val weight = params.weight.coerceIn(0.2f, 2.5f)
        val thickness = params.thickness.coerceIn(0.2f, 2.0f)

        // Coulomb friction coefficients:
        // tan(33 deg) = 0.649 -> at thickness=1.0, grains pile at ~30-35 degrees and avalanche past it.
        val muStatic = (0.65f * thickness).coerceIn(0.14f, 1.35f)
        val muDynamic = (0.45f * thickness).coerceIn(0.09f, 1.05f)

        // Scale target active grains by `amount` parameter
        val targetRatio = (params.amount.coerceIn(0.1f, 1.5f) / 1.15f).coerceIn(0.08f, 1.0f)
        val targetActive = (maxGrains * targetRatio).toInt().coerceIn(32, maxGrains)

        // 1. Thin top refill stream when grain count is below targetActive
        if (params.refillSpeed > 0.001f && activeOnStageCount < targetActive) {
            val grainsPerSec = (maxGrains * 0.036f) * params.refillSpeed.coerceIn(0f, 6f)
            refillBudget += grainsPerSec * dt
            val toSpawn = min(refillBudget.toInt(), (targetActive - activeOnStageCount).coerceAtMost(40))
            if (toSpawn > 0) {
                refillBudget -= toSpawn.toFloat()
                var spawned = 0
                var attempts = 0
                while (spawned < toSpawn && attempts < maxGrains) {
                    val idx = refillCursor
                    refillCursor = (refillCursor + 1) % maxGrains
                    attempts++
                    if (state[idx] == STATE_POOLED) {
                        val streamHalfW = (bx * 0.075f).coerceAtLeast(0.025f)
                        val sx = (nextRand01() - 0.5f) * 2f * streamHalfW
                        val sy = by * (0.93f + (nextRand01() - 0.5f) * 0.04f)
                        val gz = heightField.sampleWorldZ(sx, sy, params.depthStrength)
                        posX[idx] = sx
                        posY[idx] = sy
                        posZ[idx] = gz + radius[idx] + 0.035f + nextRand01() * 0.025f
                        prevX[idx] = posX[idx]
                        prevY[idx] = posY[idx]
                        prevZ[idx] = posZ[idx]
                        velX[idx] = (nextRand01() - 0.5f) * 0.04f
                        velY[idx] = -0.10f - nextRand01() * 0.06f
                        velZ[idx] = -0.02f
                        groundZ[idx] = gz
                        rippleGlow[idx] = 0f
                        state[idx] = STATE_ON_STAGE
                        activeOnStageCount++
                        spawned++
                    }
                }
            }
        } else {
            refillBudget = 0f
        }

        // Advance Snare radial shockwave if active
        var activeRing = false
        val ringR = snareWaveRadius
        val ringHalfWidth = 0.12f
        if (snareWaveRadius > 0f && snareWaveStrength > 0.01f) {
            activeRing = true
            snareWaveRadius += dt * 1.85f
            snareWaveStrength *= 0.94f
            if (snareWaveRadius > 1.75f || snareWaveStrength <= 0.02f) {
                snareWaveRadius = -1f
                snareWaveStrength = 0f
            }
        }

        // 2. Gravity & external impulse prediction step
        val gravAccel = BASE_GRAVITY_ACCEL * weight
        val gWorldX = params.gravityX * gravAccel
        val gWorldY = params.gravityY * gravAccel
        val gWorldZ = params.gravityZ * gravAccel
        val velDamp = 0.986f
        val slopeEps = 2f / heightField.side.coerceAtLeast(16)

        for (i in 0 until maxGrains) {
            val st = state[i]
            if (st == STATE_POOLED) continue

            prevX[i] = posX[i]
            prevY[i] = posY[i]
            prevZ[i] = posZ[i]
            rippleGlow[i] = max(0f, rippleGlow[i] - dt * 2.8f)

            if (st == STATE_ON_STAGE) {
                var vx = velX[i] * velDamp + gWorldX * dt
                var vy = velY[i] * velDamp + gWorldY * dt
                var vz = velZ[i] * velDamp + gWorldZ * dt

                if (activeRing) {
                    val wx = posX[i] * planeScale
                    val wy = posY[i] * planeScale
                    val dist = sqrt(wx * wx + wy * wy).coerceAtLeast(0.0001f)
                    val deltaR = abs(dist - ringR)
                    if (deltaR < ringHalfWidth) {
                        val band = 1f - deltaR / ringHalfWidth
                        val shock = band * snareWaveStrength * 0.85f
                        vx += (wx / dist) * shock * 0.45f
                        vy += (wy / dist) * shock * 0.45f
                        vz += shock * 0.42f
                        rippleGlow[i] = max(rippleGlow[i], band)
                    }
                }

                // Height-field surface normal pushes sideways on steep contours
                val hL = heightField.sampleWorldZ(posX[i] - slopeEps, posY[i], params.depthStrength)
                val hR = heightField.sampleWorldZ(posX[i] + slopeEps, posY[i], params.depthStrength)
                val hD = heightField.sampleWorldZ(posX[i], posY[i] - slopeEps, params.depthStrength)
                val hU = heightField.sampleWorldZ(posX[i], posY[i] + slopeEps, params.depthStrength)
                val worldStep = max(1e-4f, 2f * slopeEps * planeScale)
                val dhdx = (hR - hL) / worldStep
                val dhdy = (hU - hD) / worldStep

                val normalLen = sqrt(dhdx * dhdx + dhdy * dhdy + 1f)
                val nx = -dhdx / normalLen
                val ny = -dhdy / normalLen
                val nz = 1f / normalLen

                val surfZ = heightField.sampleWorldZ(posX[i], posY[i], params.depthStrength)
                groundZ[i] = surfZ

                // Predict position
                posX[i] += vx * invPlane * dt
                posY[i] += vy * invPlane * dt
                posZ[i] += vz * dt

                // Heightfield floor + Coulomb static/dynamic surface friction
                val minZ = surfZ + radius[i]
                if (posZ[i] <= minZ) {
                    posZ[i] = minZ
                    val ddx = (posX[i] - prevX[i]) * planeScale
                    val ddy = (posY[i] - prevY[i]) * planeScale
                    val ddz = posZ[i] - prevZ[i]

                    val dDotN = ddx * nx + ddy * ny + ddz * nz
                    val tanX = ddx - dDotN * nx
                    val tanY = ddy - dDotN * ny
                    val tanMag = sqrt(tanX * tanX + tanY * tanY)

                    // Normal contact force proportional to normal gravity component into surface
                    val normalGrav = max(0.05f, -(gWorldX * nx + gWorldY * ny + gWorldZ * nz))
                    val normalDisp = normalGrav * dt * dt * 1.15f + max(0f, minZ - (prevZ[i] + vz * dt))

                    if (tanMag > 1e-6f) {
                        val staticThresh = muStatic * normalDisp
                        if (tanMag <= staticThresh) {
                            // Static friction holds grain motionless on slopes <= ~30-35 deg
                            posX[i] = prevX[i]
                            posY[i] = prevY[i]
                        } else {
                            // Dynamic friction resists sliding smoothly
                            val slipScale = max(0f, 1f - (muDynamic * normalDisp) / tanMag)
                            posX[i] = prevX[i] + (tanX * slipScale) * invPlane
                            posY[i] = prevY[i] + (tanY * slipScale) * invPlane
                        }
                    }
                }

                // Check edge spill-out (pours off the tilted edges out of view)
                if (abs(posX[i]) > bx || abs(posY[i]) > by) {
                    state[i] = STATE_FALLING_OFF
                }
            } else {
                // STATE_FALLING_OFF: drop rapidly below image plane out of view, then recycle
                val vx = velX[i] * 0.992f + gWorldX * 1.2f * dt
                val vy = velY[i] * 0.992f + gWorldY * 1.2f * dt
                val vz = velZ[i] * 0.992f - (gravAccel * 1.45f) * dt
                posX[i] += vx * invPlane * dt
                posY[i] += vy * invPlane * dt
                posZ[i] += vz * dt
                groundZ[i] -= 1.2f * dt

                val rSq = posX[i] * posX[i] + posY[i] * posY[i]
                if (posZ[i] < -1.15f || rSq > 2.6f) {
                    state[i] = STATE_POOLED
                    activeOnStageCount = max(0, activeOnStageCount - 1)
                    posZ[i] = -2f
                    velX[i] = 0f
                    velY[i] = 0f
                    velZ[i] = 0f
                }
            }
        }

        // 3. Spatial-hash PBD grain-grain collisions + Coulomb pile friction
        val iters = solverIterations.coerceIn(1, 3)
        repeat(iters) {
            rebuildSpatialHash()
            for (i in 0 until maxGrains) {
                if (state[i] != STATE_ON_STAGE) continue
                val cx = ((posX[i] + HASH_HALF_EXTENT) * HASH_INV_CELL).toInt().coerceIn(0, GRID_DIM - 1)
                val cy = ((posY[i] + HASH_HALF_EXTENT) * HASH_INV_CELL).toInt().coerceIn(0, GRID_DIM - 1)

                for (dyCell in -1..1) {
                    val nyCell = cy + dyCell
                    if (nyCell !in 0 until GRID_DIM) continue
                    val rowOffset = nyCell * GRID_DIM
                    for (dxCell in -1..1) {
                        val nxCell = cx + dxCell
                        if (nxCell !in 0 until GRID_DIM) continue
                        var j = cellHead[rowOffset + nxCell]
                        var visited = 0
                        while (j != -1 && visited < 16) {
                            visited++
                            if (j > i && state[j] == STATE_ON_STAGE) {
                                resolveGrainPairPbd(i, j, planeScale, invPlane, muStatic, muDynamic, params.depthStrength)
                            }
                            j = nextGrain[j]
                        }
                    }
                }
            }
        }

        // 4. Final PBD velocity update & height-field re-clamp
        val invDt = 1f / dt
        for (i in 0 until maxGrains) {
            if (state[i] == STATE_POOLED) continue
            if (state[i] == STATE_ON_STAGE) {
                val minZ = groundZ[i] + radius[i]
                if (posZ[i] < minZ) {
                    posZ[i] = minZ
                }
            }
            velX[i] = ((posX[i] - prevX[i]) * planeScale * invDt).coerceIn(-4.5f, 4.5f)
            velY[i] = ((posY[i] - prevY[i]) * planeScale * invDt).coerceIn(-4.5f, 4.5f)
            velZ[i] = ((posZ[i] - prevZ[i]) * invDt).coerceIn(-4.5f, 4.5f)
        }
    }

    private fun resolveGrainPairPbd(
        i: Int,
        j: Int,
        planeScale: Float,
        invPlane: Float,
        muStatic: Float,
        muDynamic: Float,
        depthStrength: Float
    ) {
        val dxW = (posX[i] - posX[j]) * planeScale
        val dyW = (posY[i] - posY[j]) * planeScale
        val dz = posZ[i] - posZ[j]
        val minDist = radius[i] + radius[j]
        val distSq = dxW * dxW + dyW * dyW + dz * dz
        if (distSq >= minDist * minDist) return

        val dist = sqrt(distSq)
        val nx: Float
        val ny: Float
        val nz: Float
        val pen: Float
        if (dist > 1e-5f) {
            val invD = 1f / dist
            nx = dxW * invD
            ny = dyW * invD
            nz = dz * invD
            pen = minDist - dist
        } else {
            nx = (seed1[i] - 0.5f) * 0.6f
            ny = (seed2[i] - 0.5f) * 0.6f
            nz = 0.8f
            pen = minDist * 0.5f
        }

        val halfPen = pen * 0.44f
        val corrX = nx * halfPen * invPlane
        val corrY = ny * halfPen * invPlane
        val corrZ = nz * halfPen

        posX[i] += corrX
        posY[i] += corrY
        posZ[i] += corrZ
        posX[j] -= corrX
        posY[j] -= corrY
        posZ[j] -= corrZ

        // Inter-grain Coulomb friction so grains pile in 30-35 deg cones and avalanche cleanly
        val relDx = ((posX[i] - prevX[i]) - (posX[j] - prevX[j])) * planeScale
        val relDy = ((posY[i] - prevY[i]) - (posY[j] - prevY[j])) * planeScale
        val relDz = (posZ[i] - prevZ[i]) - (posZ[j] - prevZ[j])
        val dotN = relDx * nx + relDy * ny + relDz * nz
        val tanX = relDx - dotN * nx
        val tanY = relDy - dotN * ny
        val tanZ = relDz - dotN * nz
        val tanLen = sqrt(tanX * tanX + tanY * tanY + tanZ * tanZ)

        if (tanLen > 1e-6f) {
            val frictionFactor = if (tanLen <= muStatic * pen) {
                0.46f // Strong static friction grip
            } else {
                (muDynamic * pen / tanLen).coerceAtMost(0.42f)
            }
            posX[i] -= tanX * frictionFactor * invPlane
            posY[i] -= tanY * frictionFactor * invPlane
            posZ[i] -= tanZ * frictionFactor
            posX[j] += tanX * frictionFactor * invPlane
            posY[j] += tanY * frictionFactor * invPlane
            posZ[j] += tanZ * frictionFactor
        }

        // Keep ground height estimates fresh
        groundZ[i] = heightField.sampleWorldZ(posX[i], posY[i], depthStrength)
        groundZ[j] = heightField.sampleWorldZ(posX[j], posY[j], depthStrength)
    }

    private fun rebuildSpatialHash() {
        cellHead.fill(-1)
        for (i in 0 until maxGrains) {
            if (state[i] != STATE_ON_STAGE) continue
            val cx = ((posX[i] + HASH_HALF_EXTENT) * HASH_INV_CELL).toInt().coerceIn(0, GRID_DIM - 1)
            val cy = ((posY[i] + HASH_HALF_EXTENT) * HASH_INV_CELL).toInt().coerceIn(0, GRID_DIM - 1)
            val cellIdx = cy * GRID_DIM + cx
            nextGrain[i] = cellHead[cellIdx]
            cellHead[cellIdx] = i
        }
    }

    /**
     * Packs active and falling grains into the unified 12-float/grain vertex layout
     * shared identically with the ES 3.1 compute shader SSBO.
     */
    fun packRenderBuffer(outArray: FloatArray, outBuffer: FloatBuffer): Int {
        var count = 0
        var ptr = 0
        val maxPack = min(maxGrains, outArray.size / FLOATS_PER_GRAIN)
        for (i in 0 until maxPack) {
            if (state[i] == STATE_POOLED) continue
            outArray[ptr++] = posX[i]
            outArray[ptr++] = posY[i]
            outArray[ptr++] = posZ[i]
            outArray[ptr++] = radius[i]
            outArray[ptr++] = velX[i]
            outArray[ptr++] = velY[i]
            outArray[ptr++] = velZ[i]
            outArray[ptr++] = rippleGlow[i]
            outArray[ptr++] = seed1[i]
            outArray[ptr++] = seed2[i]
            outArray[ptr++] = if (state[i] == STATE_ON_STAGE) 1.0f else -1.0f
            outArray[ptr++] = groundZ[i]
            count++
        }
        outBuffer.position(0)
        if (ptr > 0) {
            outBuffer.put(outArray, 0, ptr)
        }
        outBuffer.position(0)
        return count
    }

    private fun nextRand01(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return ((x ushr 8) and 0xFFFFFF) / 16777215f
    }

    private fun hash01(idx: Int, salt: Int): Float {
        var n = idx * 374761393 + salt * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return ((n ushr 8) and 0xFFFFFF) / 16777215f
    }

    companion object {
        const val DEFAULT_CPU_GRAINS = 4200
        const val FLOATS_PER_GRAIN = 12
        const val BYTES_PER_GRAIN = FLOATS_PER_GRAIN * 4
        const val STATE_POOLED = 0
        const val STATE_ON_STAGE = 1
        const val STATE_FALLING_OFF = 2

        private const val BASE_GRAVITY_ACCEL = 3.25f
        private const val GRID_DIM = 64
        private const val GRID_CELL_COUNT = GRID_DIM * GRID_DIM
        private const val HASH_HALF_EXTENT = 1.2f
        private const val HASH_INV_CELL = GRID_DIM / (HASH_HALF_EXTENT * 2f)
    }
}

/**
 * Dedicated background CPU simulation thread used whenever GPU Compute (ES 3.1+)
 * is unavailable or disabled on older GPUs. Decoupled fixed-timestep stepping with
 * double-buffered direct FloatBuffer snapshots so the GL render thread never blocks.
 */
internal class DepthSandCpuWorker(
    initialGrains: Int = SandPbdSimulation.DEFAULT_CPU_GRAINS
) {
    private val sim = SandPbdSimulation(maxGrains = initialGrains)
    private val stepper = FixedTimestepStepper(FixedTimestepStepper.DEFAULT_FIXED_DT, maxSubStepsPerTick = 3)

    private val paramsLock = ReentrantLock()
    private val wakeCondition = paramsLock.newCondition()

    @Volatile
    private var latestParams = SandPhysicsParams()

    @Volatile
    private var paused = true

    @Volatile
    private var running = false

    @Volatile
    private var pendingKickStrength = 0f

    @Volatile
    private var pendingSnareStrength = 0f

    @Volatile
    private var pendingHeightField: DepthHeightField? = null

    @Volatile
    private var pendingHeightVersion = -1L

    private var appliedHeightVersion = -1L

    // Double-buffered render snapshots
    private val packArray = FloatArray(initialGrains * SandPbdSimulation.FLOATS_PER_GRAIN)
    private val buffers = arrayOf(
        ByteBuffer.allocateDirect(packArray.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer(),
        ByteBuffer.allocateDirect(packArray.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    )
    private val counts = IntArray(2)
    private val snapshotLock = Any()

    @Volatile
    private var frontIdx = 0

    @Volatile
    var snapshotVersion = 0L
        private set

    private var workerThread: Thread? = null

    fun start() {
        if (workerThread != null) return
        running = true
        val thread = Thread({ runLoop() }, "DepthSandCpuWorker")
        workerThread = thread
        thread.start()
    }

    fun stop() {
        running = false
        paramsLock.withLock {
            paused = false
            wakeCondition.signalAll()
        }
        runCatching { workerThread?.join(400L) }
        workerThread = null
    }

    fun setPaused(isPaused: Boolean) {
        paramsLock.withLock {
            paused = isPaused
            wakeCondition.signalAll()
        }
    }

    fun updateParams(params: SandPhysicsParams) {
        latestParams = params
    }

    fun submitHeightField(field: DepthHeightField, version: Long) {
        pendingHeightField = field
        pendingHeightVersion = version
    }

    fun enqueueKick(strength: Float) {
        pendingKickStrength = max(pendingKickStrength, strength)
    }

    fun enqueueSnare(strength: Float) {
        pendingSnareStrength = max(pendingSnareStrength, strength)
    }

    fun readLatestSnapshot(consumer: (FloatBuffer, Int, Long) -> Unit) {
        synchronized(snapshotLock) {
            val idx = frontIdx
            val buf = buffers[idx]
            val count = counts[idx]
            buf.position(0)
            consumer(buf, count, snapshotVersion)
        }
    }

    private fun runLoop() {
        var lastNs = System.nanoTime()
        while (running) {
            paramsLock.withLock {
                while (running && paused) {
                    runCatching { wakeCondition.await() }
                    lastNs = System.nanoTime()
                    stepper.reset()
                }
            }
            if (!running) break

            val nowNs = System.nanoTime()
            val dtSec = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            lastNs = nowNs

            val hf = pendingHeightField
            val hfVer = pendingHeightVersion
            if (hf != null && hfVer != appliedHeightVersion) {
                sim.setHeightField(hf)
                appliedHeightVersion = hfVer
            }

            val params = latestParams
            val kick = pendingKickStrength
            if (kick > 0.01f) {
                pendingKickStrength = 0f
                sim.triggerKickImpulse(kick, params.intensity)
            }
            val snare = pendingSnareStrength
            if (snare > 0.01f) {
                pendingSnareStrength = 0f
                sim.triggerSnareShockwave(snare, params.intensity)
            }

            val stepped = stepper.advance(dtSec) { fixedDt ->
                sim.step(fixedDt, params, solverIterations = 2)
            }
            if (stepped > 0) {
                val backIdx = 1 - frontIdx
                val count = sim.packRenderBuffer(packArray, buffers[backIdx])
                synchronized(snapshotLock) {
                    counts[backIdx] = count
                    frontIdx = backIdx
                    snapshotVersion++
                }
            }

            val elapsedNs = System.nanoTime() - nowNs
            val targetNs = 16_666_667L
            val sleepNs = targetNs - elapsedNs
            if (sleepNs > 1_000_000L) {
                runCatching { Thread.sleep(sleepNs / 1_000_000L, (sleepNs % 1_000_000L).toInt()) }
            }
        }
    }
}
