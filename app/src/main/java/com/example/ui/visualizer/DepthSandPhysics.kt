package com.example.ui.visualizer

import com.example.model.SandBassPulseMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal data class SandPhysicsParams(
    val depthStrength: Float = 1.0f,
    val planeScale: Float = 0.93f,
    val planeScaleY: Float = planeScale,
    val boundX: Float = 0.98f,
    val boundY: Float = 0.98f,
    val gravityX: Float = 0f,
    val gravityY: Float = 0f,
    val gravityZ: Float = -1f,
    val weight: Float = 1.0f,
    val thickness: Float = 1.0f,
    val amount: Float = 1.0f,
    val refillSpeed: Float = 1.0f,
    val intensity: Float = 1.0f,
    val sideEmissionOnly: Boolean = false,
    val speed: Float = 1.0f,
    val bassPulseEnabled: Boolean = false,
    val bassPulseMode: SandBassPulseMode = SandBassPulseMode.RIPPLE,
    val bassPulseStrength: Float = 1.0f
)

internal class DepthHeightField(
    val side: Int,
    private val heights: FloatArray,
    private val cavities: FloatArray = FloatArray(heights.size)
) {
    fun sampleNormalizedHeight(nx: Float, ny: Float): Float =
        sampleBilinear(heights, nx, ny, fallback = 0.5f)

    fun sampleNormalizedCavity(nx: Float, ny: Float): Float =
        sampleBilinear(cavities, nx, ny, fallback = 0f).coerceIn(0f, 1f)

    fun sampleWorldZ(nx: Float, ny: Float, depthStrength: Float): Float {
        return sampleNormalizedHeight(nx, ny) * depthStrength.coerceIn(0f, 2f) * IMAGE_DEPTH_Z_SCALE
    }

    private fun sampleBilinear(arr: FloatArray, nx: Float, ny: Float, fallback: Float): Float {
        if (side <= 1 || arr.size < side * side) return fallback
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

        val h00 = arr[y0 * side + x0]
        val h10 = arr[y0 * side + x1]
        val h01 = arr[y1 * side + x0]
        val h11 = arr[y1 * side + x1]

        val top = h00 + (h10 - h00) * tx
        val bot = h01 + (h11 - h01) * tx
        return top + (bot - top) * ty
    }

    companion object {
        const val IMAGE_DEPTH_Z_SCALE = 0.58f

        fun flatDefault(side: Int = 32, value: Float = 0.5f): DepthHeightField =
            DepthHeightField(side, FloatArray(side * side) { value }, FloatArray(side * side))
    }
}

/**
 * Pure-Kotlin Position-Based Dynamics (PBD) Sand solver with:
 * - Fine-detail image height-field collision resolved along the 3D surface normal
 * - Cavity map trapping (higher friction + weaker drum/tilt forces in dark creases)
 * - Spatial-hash grain-grain collisions
 * - Static & dynamic Coulomb friction (~20 deg repose at thickness=1.0 -> slides downhill on steeper slopes)
 * - Solid walls at [-0.98, 0.98] keeping constant grain count on the image
 * - Vertical-only Kick hop & expanding vertical-lift Snare shockwave ring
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
    val state = IntArray(maxGrains) // 0 = inactive/pooled, 1 = on-stage
    val groundZ = FloatArray(maxGrains)
    private val surfNormalZ = FloatArray(maxGrains) { 1f }
    private val rippleGlow = FloatArray(maxGrains)

    private val cellHead = IntArray(GRID_CELL_COUNT)
    private val nextGrain = IntArray(maxGrains)

    private var heightField: DepthHeightField = DepthHeightField.flatDefault()

    var snareWaveRadius = -1f
        private set
    private var snareWaveStrength = 0f
    private var bassWaveDir = 1f

    var activeOnStageCount = 0
        private set

    init {
        initializeSeedField(initialParams = SandPhysicsParams(), fillRatio = 1.0f)
    }

    fun setHeightField(field: DepthHeightField) {
        heightField = field
    }

    fun reset(params: SandPhysicsParams) {
        snareWaveRadius = -1f
        snareWaveStrength = 0f
        initializeSeedField(initialParams = params, fillRatio = 1.0f)
    }

    fun initializeSeedField(
        initialParams: SandPhysicsParams,
        fillRatio: Float = 1.0f
    ) {
        val initialActive = (maxGrains * fillRatio.coerceIn(0f, 1f)).toInt().coerceIn(0, maxGrains)
        val densityScale = sqrt(20_000f / maxGrains.toFloat()).coerceIn(0.9f, 2.8f)
        val baseRadius = 0.0068f * densityScale

        activeOnStageCount = 0
        for (i in 0 until maxGrains) {
            val s1 = hash01(i, 17)
            val s2 = hash01(i, 991)
            seed1[i] = s1
            seed2[i] = s2
            radius[i] = baseRadius * (0.76f + s2 * 0.56f)
            rippleGlow[i] = 0f
            surfNormalZ[i] = 1f

            if (i < initialActive) {
                val rx: Float
                val ry: Float
                val initVx: Float
                if (initialParams.sideEmissionOnly) {
                    val sideSign = if ((i and 1) == 0) -1f else 1f
                    val uEdge = ((0.5 + (i / 2) * R2_ALPHA1) % 1.0).toFloat()
                    val uY = ((0.5 + (i / 2) * R2_ALPHA2) % 1.0).toFloat()
                    rx = sideSign * (0.85f + uEdge * 0.24f)
                    ry = ((uY * 2f - 1f) * 0.96f + (s2 - 0.5f) * 0.016f).coerceIn(-WALL_LIMIT, WALL_LIMIT)
                    initVx = sideSign * (0.06f + s1 * 0.08f)
                } else {
                    // 2D R2 low-discrepancy scatter across the whole image so all grains cover [-0.96, 0.96] evenly
                    val uX = ((0.5 + i * R2_ALPHA1) % 1.0).toFloat()
                    val uY = ((0.5 + i * R2_ALPHA2) % 1.0).toFloat()
                    val jitterX = (s1 - 0.5f) * 0.016f
                    val jitterY = (s2 - 0.5f) * 0.016f
                    rx = ((uX * 2f - 1f) * 0.96f + jitterX).coerceIn(-WALL_LIMIT, WALL_LIMIT)
                    ry = ((uY * 2f - 1f) * 0.96f + jitterY).coerceIn(-WALL_LIMIT, WALL_LIMIT)
                    initVx = 0f
                }
                val gz = heightField.sampleWorldZ(rx.coerceIn(-1f, 1f), ry.coerceIn(-1f, 1f), initialParams.depthStrength)
                posX[i] = rx
                posY[i] = ry
                posZ[i] = gz + radius[i] + s2 * 0.004f
                prevX[i] = posX[i]
                prevY[i] = posY[i]
                prevZ[i] = posZ[i]
                velX[i] = initVx
                velY[i] = 0f
                velZ[i] = 0f
                groundZ[i] = gz
                state[i] = STATE_ON_STAGE
                activeOnStageCount++
            } else {
                posX[i] = 0f
                posY[i] = 0f
                posZ[i] = -2f
                prevX[i] = 0f
                prevY[i] = 0f
                prevZ[i] = -2f
                velX[i] = 0f
                velY[i] = 0f
                velZ[i] = 0f
                groundZ[i] = 0f
                state[i] = STATE_POOLED
            }
        }
    }

    fun triggerKickImpulse(
        strength: Float,
        intensity: Float = 1.0f,
        bassPulseEnabled: Boolean = false,
        bassPulseMode: SandBassPulseMode = SandBassPulseMode.RIPPLE,
        bassPulseStrength: Float = 1.0f
    ) {
        val s = (strength * intensity).coerceIn(0f, 2.5f)
        if (s <= 0.01f) return
        val pulse = (s * bassPulseStrength.coerceIn(0.2f, 2.0f)).coerceIn(0f, 3.0f)
        val waveDir = bassWaveDir
        if (bassPulseEnabled && bassPulseMode == SandBassPulseMode.WAVE) {
            bassWaveDir = -bassWaveDir
        }
        for (i in 0 until maxGrains) {
            if (state[i] != STATE_ON_STAGE) continue
            val cavity = heightField.sampleNormalizedCavity(posX[i], posY[i])
            val cavityScale = ((1f - cavity * 0.84f) + max(0f, s - 0.85f) * 0.35f).coerceIn(0.10f, 1.0f)
            val variance = 0.72f + seed2[i] * 0.56f
            if (!bassPulseEnabled) {
                // Default kick: small hop straight up, zero sideways push
                velZ[i] += 0.34f * s * variance * cavityScale
            } else {
                val px = posX[i]
                val py = posY[i]
                val dist = sqrt(px * px + py * py).coerceAtLeast(0.04f)
                val nx = px / dist
                val ny = py / dist
                when (bassPulseMode) {
                    SandBassPulseMode.RIPPLE -> {
                        val radialFalloff = (1.15f - dist * 0.42f).coerceIn(0.45f, 1.15f)
                        val kickPush = 0.92f * pulse * radialFalloff * variance * cavityScale
                        velX[i] += nx * kickPush
                        velY[i] += ny * kickPush
                        velZ[i] += 0.38f * pulse * variance * cavityScale
                        rippleGlow[i] = max(rippleGlow[i], (0.65f * radialFalloff).coerceIn(0f, 1f))
                    }
                    SandBassPulseMode.WAVE -> {
                        val crest = 0.75f + 0.35f * sin(py * 4.5f + seed1[i] * 3.14f)
                        velX[i] += waveDir * 1.12f * pulse * crest * cavityScale
                        velY[i] += 0.22f * cos(px * 4.0f + seed2[i] * 2.5f) * pulse * cavityScale
                        velZ[i] += 0.30f * pulse * variance * cavityScale
                        rippleGlow[i] = max(rippleGlow[i], (0.50f * crest).coerceIn(0f, 1f))
                    }
                    SandBassPulseMode.SWIRL -> {
                        val tx = -ny
                        val ty = nx
                        val scatter = 0.52f * pulse * variance * cavityScale
                        velX[i] += (tx * 0.98f * pulse * cavityScale + (seed1[i] - 0.5f) * scatter)
                        velY[i] += (ty * 0.98f * pulse * cavityScale + (seed2[i] - 0.5f) * scatter)
                        velZ[i] += 0.50f * pulse * variance * cavityScale
                        rippleGlow[i] = max(rippleGlow[i], 0.72f)
                    }
                }
            }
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
        val speed = params.speed.coerceIn(0.0f, 2.0f)
        if (speed <= 0.001f) return
        val subSteps = if (speed > 1.05f) 2 else 1
        val subDt = (dtSec * speed / subSteps).coerceIn(0.002f, 0.025f)
        repeat(subSteps) {
            stepSingleSubstep(subDt, params, solverIterations)
        }
    }

    private fun stepSingleSubstep(
        dtSec: Float,
        params: SandPhysicsParams,
        solverIterations: Int
    ) {
        val dt = dtSec.coerceIn(0.002f, 0.025f)
        val planeScaleX = max(0.1f, params.planeScale)
        val planeScaleY = max(0.1f, params.planeScaleY)
        val invPlaneX = 1f / planeScaleX
        val invPlaneY = 1f / planeScaleY
        val weight = params.weight.coerceIn(0.2f, 2.5f)
        val thickness = params.thickness.coerceIn(0.2f, 2.0f)

        // Coulomb friction coefficients:
        // tan(20 deg) = 0.364 -> at thickness=1.0, grains slide on slopes steeper than ~20 degrees.
        val muStatic = (0.36f * thickness).coerceIn(0.08f, 1.05f)
        val muDynamic = (0.22f * thickness).coerceIn(0.05f, 0.80f)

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

        // 1. Gravity, cavity shielding, 3D normal surface collision, & solid wall clamp
        val gravAccel = BASE_GRAVITY_ACCEL * weight
        val gWorldX = params.gravityX * gravAccel
        val gWorldY = params.gravityY * gravAccel
        val gWorldZ = params.gravityZ * gravAccel
        val velDamp = 0.986f
        val slopeEps = 2f / heightField.side.coerceAtLeast(16)

        for (i in 0 until maxGrains) {
            if (state[i] != STATE_ON_STAGE) continue

            prevX[i] = posX[i]
            prevY[i] = posY[i]
            prevZ[i] = posZ[i]
            rippleGlow[i] = max(0f, rippleGlow[i] - dt * 2.8f)

            val sideMode = params.sideEmissionOnly
            val detachedSide = sideMode && abs(posX[i]) >= 0.99f
            val sideSign = if (posX[i] < 0f) -1f else 1f
            val cavity = if (detachedSide) 0f else heightField.sampleNormalizedCavity(posX[i], posY[i])
            val tiltShield = 1f - cavity * 0.82f
            val effGx = if (detachedSide) gWorldX * 0.35f else gWorldX * tiltShield
            val effGy = if (detachedSide) gWorldY * 0.35f else gWorldY * tiltShield
            val effGz = if (detachedSide) gWorldZ * 0.10f else gWorldZ

            var vx = velX[i] * (if (detachedSide) 0.968f else velDamp) + effGx * dt
            var vy = velY[i] * (if (detachedSide) 0.968f else velDamp) + effGy * dt
            var vz = velZ[i] * (if (detachedSide) 0.968f else velDamp) + effGz * dt

            if (sideMode) {
                // Separate horizontally off the left/right image edges and drift outward into open side margins
                val sepAccel = (0.48f + 0.38f * seed1[i]) * weight
                vx += sideSign * sepAccel * dt
                val wave = kotlin.math.sin((posY[i] * 4.5f + seed2[i] * 6.2831f).toDouble()).toFloat()
                vy += wave * 0.14f * dt
            }

            if (activeRing) {
                val wx = posX[i] * planeScaleX
                val wy = posY[i] * planeScaleY
                val dist = sqrt(wx * wx + wy * wy).coerceAtLeast(0.0001f)
                val deltaR = abs(dist - ringR)
                if (deltaR < ringHalfWidth) {
                    val band = 1f - deltaR / ringHalfWidth
                    val snareCavityScale = (1f - cavity * 0.86f).coerceIn(0.10f, 1.0f)
                    val shock = band * snareWaveStrength * 0.80f * snareCavityScale
                    // Snare: ripple lifts grains upward without pushing them outward
                    vz += shock * 0.34f
                    rippleGlow[i] = max(rippleGlow[i], band * snareCavityScale)
                }
            }

            // Height-field surface normal from detailed sand height map
            val hL = heightField.sampleWorldZ(posX[i] - slopeEps, posY[i], params.depthStrength)
            val hR = heightField.sampleWorldZ(posX[i] + slopeEps, posY[i], params.depthStrength)
            val hD = heightField.sampleWorldZ(posX[i], posY[i] - slopeEps, params.depthStrength)
            val hU = heightField.sampleWorldZ(posX[i], posY[i] + slopeEps, params.depthStrength)
            val worldStepX = max(1e-4f, 2f * slopeEps * planeScaleX)
            val worldStepY = max(1e-4f, 2f * slopeEps * planeScaleY)
            val dhdx = (hR - hL) / worldStepX
            val dhdy = (hU - hD) / worldStepY

            val normalLen = sqrt(dhdx * dhdx + dhdy * dhdy + 1f)
            val nx = -dhdx / normalLen
            val ny = -dhdy / normalLen
            val nz = 1f / normalLen
            surfNormalZ[i] = nz

            val surfZ = heightField.sampleWorldZ(posX[i].coerceIn(-1f, 1f), posY[i].coerceIn(-1f, 1f), params.depthStrength)
            groundZ[i] = surfZ

            // Predict position
            posX[i] += vx * invPlaneX * dt
            posY[i] += vy * invPlaneY * dt
            posZ[i] += vz * dt

            // Resolve surface collision along the 3D surface normal N while over the artwork image
            if (!detachedSide) {
                val signedDist = (posZ[i] - surfZ) * nz
                if (signedDist <= radius[i]) {
                    val pen = radius[i] - signedDist
                    posX[i] += nx * pen * invPlaneX
                    posY[i] += ny * pen * invPlaneY
                    posZ[i] += nz * pen

                    val ddx = (posX[i] - prevX[i]) * planeScaleX
                    val ddy = (posY[i] - prevY[i]) * planeScaleY
                    val ddz = posZ[i] - prevZ[i]

                    val dDotN = ddx * nx + ddy * ny + ddz * nz
                    val tanX = ddx - dDotN * nx
                    val tanY = ddy - dDotN * ny
                    val tanZ = ddz - dDotN * nz
                    val tanMag = sqrt(tanX * tanX + tanY * tanY + tanZ * tanZ)

                    val normalGrav = max(0.05f, -(effGx * nx + effGy * ny + effGz * nz))
                    val normalDisp = max(normalGrav * dt * dt, pen)
                    val effMuStatic = muStatic * (1f + cavity * 2.8f)
                    val effMuDynamic = muDynamic * (1f + cavity * 2.4f)

                    if (tanMag > 1e-6f) {
                        val staticThresh = effMuStatic * normalDisp
                        if (tanMag <= staticThresh && !sideMode) {
                            posX[i] = prevX[i]
                            posY[i] = prevY[i]
                            posZ[i] = prevZ[i]
                            val prevSigned = (posZ[i] - surfZ) * nz
                            if (prevSigned < radius[i]) {
                                posZ[i] = surfZ + radius[i] / nz
                            }
                        } else {
                            val slipScale = max(0f, 1f - (effMuDynamic * normalDisp) / tanMag)
                            posX[i] = prevX[i] + (tanX * slipScale) * invPlaneX
                            posY[i] = prevY[i] + (tanY * slipScale) * invPlaneY
                            posZ[i] = prevZ[i] + (tanZ * slipScale)
                        }
                    }
                }
            }

            if (!sideMode) {
                // Solid walls at [-0.98, 0.98]
                posX[i] = posX[i].coerceIn(-WALL_LIMIT, WALL_LIMIT)
                posY[i] = posY[i].coerceIn(-WALL_LIMIT, WALL_LIMIT)
            }
        }

        // 2. Spatial-hash PBD grain-grain collisions + Coulomb pile friction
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
                                resolveGrainPairPbd(
                                    i, j,
                                    planeScaleX, planeScaleY,
                                    invPlaneX, invPlaneY,
                                    muStatic, muDynamic, params.depthStrength,
                                    params.sideEmissionOnly
                                )
                            }
                            j = nextGrain[j]
                        }
                    }
                }
            }
        }

        // 3. Final wall / side-outflow boundary, height-field re-clamp, and velocity update
        val invDt = 1f / dt
        for (i in 0 until maxGrains) {
            if (state[i] != STATE_ON_STAGE) continue

            if (params.sideEmissionOnly) {
                val sideSign = if (posX[i] < 0f) -1f else 1f
                if (abs(posX[i]) > SIDE_OUTFLOW_LIMIT || abs(posY[i]) > 1.25f || posZ[i] < -0.5f || posZ[i] > 1.8f) {
                    val rx = sideSign * (0.86f + seed1[i] * 0.14f)
                    val ry = (hash01(i, 409) * 2f - 1f) * 0.96f
                    val gz = heightField.sampleWorldZ(rx.coerceIn(-1f, 1f), ry, params.depthStrength)
                    posX[i] = rx
                    posY[i] = ry
                    posZ[i] = gz + radius[i]
                    prevX[i] = rx
                    prevY[i] = ry
                    prevZ[i] = posZ[i]
                    velX[i] = sideSign * (0.05f + seed2[i] * 0.06f)
                    velY[i] = 0f
                    velZ[i] = 0f
                    groundZ[i] = gz
                    continue
                }
                if (abs(posX[i]) < 0.99f) {
                    val minZ = groundZ[i] + radius[i] / surfNormalZ[i].coerceAtLeast(0.25f)
                    if (posZ[i] < minZ) {
                        posZ[i] = minZ
                    }
                }
                velX[i] = ((posX[i] - prevX[i]) * planeScaleX * invDt).coerceIn(-4.5f, 4.5f)
                velY[i] = ((posY[i] - prevY[i]) * planeScaleY * invDt).coerceIn(-4.5f, 4.5f)
                velZ[i] = ((posZ[i] - prevZ[i]) * invDt).coerceIn(-4.5f, 4.5f)
                continue
            }

            posX[i] = posX[i].coerceIn(-WALL_LIMIT, WALL_LIMIT)
            posY[i] = posY[i].coerceIn(-WALL_LIMIT, WALL_LIMIT)

            val minZ = groundZ[i] + radius[i] / surfNormalZ[i].coerceAtLeast(0.25f)
            if (posZ[i] < minZ) {
                posZ[i] = minZ
            }

            var vxNew = ((posX[i] - prevX[i]) * planeScaleX * invDt).coerceIn(-4.5f, 4.5f)
            var vyNew = ((posY[i] - prevY[i]) * planeScaleY * invDt).coerceIn(-4.5f, 4.5f)
            val vzNew = ((posZ[i] - prevZ[i]) * invDt).coerceIn(-4.5f, 4.5f)

            val wallEps = 5e-5f
            if (posX[i] <= -WALL_LIMIT + wallEps && vxNew < 0f) vxNew = 0f
            if (posX[i] >= WALL_LIMIT - wallEps && vxNew > 0f) vxNew = 0f
            if (posY[i] <= -WALL_LIMIT + wallEps && vyNew < 0f) vyNew = 0f
            if (posY[i] >= WALL_LIMIT - wallEps && vyNew > 0f) vyNew = 0f

            velX[i] = vxNew
            velY[i] = vyNew
            velZ[i] = vzNew
        }
    }

    private fun resolveGrainPairPbd(
        i: Int,
        j: Int,
        planeScaleX: Float,
        planeScaleY: Float,
        invPlaneX: Float,
        invPlaneY: Float,
        muStatic: Float,
        muDynamic: Float,
        depthStrength: Float,
        sideEmissionOnly: Boolean
    ) {
        val dxW = (posX[i] - posX[j]) * planeScaleX
        val dyW = (posY[i] - posY[j]) * planeScaleY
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
        val corrX = nx * halfPen * invPlaneX
        val corrY = ny * halfPen * invPlaneY
        val corrZ = nz * halfPen
        val clampLimX = if (sideEmissionOnly) SIDE_OUTFLOW_LIMIT else WALL_LIMIT
        val clampLimY = if (sideEmissionOnly) 1.24f else WALL_LIMIT

        posX[i] = (posX[i] + corrX).coerceIn(-clampLimX, clampLimX)
        posY[i] = (posY[i] + corrY).coerceIn(-clampLimY, clampLimY)
        posZ[i] += corrZ
        posX[j] = (posX[j] - corrX).coerceIn(-clampLimX, clampLimX)
        posY[j] = (posY[j] - corrY).coerceIn(-clampLimY, clampLimY)
        posZ[j] -= corrZ

        // Inter-grain Coulomb friction
        val relDx = ((posX[i] - prevX[i]) - (posX[j] - prevX[j])) * planeScaleX
        val relDy = ((posY[i] - prevY[i]) - (posY[j] - prevY[j])) * planeScaleY
        val relDz = (posZ[i] - prevZ[i]) - (posZ[j] - prevZ[j])
        val dotN = relDx * nx + relDy * ny + relDz * nz
        val tanX = relDx - dotN * nx
        val tanY = relDy - dotN * ny
        val tanZ = relDz - dotN * nz
        val tanLen = sqrt(tanX * tanX + tanY * tanY + tanZ * tanZ)

        if (tanLen > 1e-6f) {
            val frictionFactor = if (tanLen <= muStatic * pen) {
                0.42f
            } else {
                (muDynamic * pen / tanLen).coerceAtMost(0.38f)
            }
            posX[i] = (posX[i] - tanX * frictionFactor * invPlaneX).coerceIn(-clampLimX, clampLimX)
            posY[i] = (posY[i] - tanY * frictionFactor * invPlaneY).coerceIn(-clampLimY, clampLimY)
            posZ[i] -= tanZ * frictionFactor
            posX[j] = (posX[j] + tanX * frictionFactor * invPlaneX).coerceIn(-clampLimX, clampLimX)
            posY[j] = (posY[j] + tanY * frictionFactor * invPlaneY).coerceIn(-clampLimY, clampLimY)
            posZ[j] += tanZ * frictionFactor
        }

        groundZ[i] = heightField.sampleWorldZ(posX[i].coerceIn(-1f, 1f), posY[i].coerceIn(-1f, 1f), depthStrength)
        groundZ[j] = heightField.sampleWorldZ(posX[j].coerceIn(-1f, 1f), posY[j].coerceIn(-1f, 1f), depthStrength)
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
     * Packs active grains into the unified 12-float/grain vertex layout
     * shared identically with the ES 3.1 compute shader SSBO.
     */
    fun packRenderBuffer(outArray: FloatArray, outBuffer: FloatBuffer): Int {
        var count = 0
        var ptr = 0
        val maxPack = min(maxGrains, outArray.size / FLOATS_PER_GRAIN)
        for (i in 0 until maxPack) {
            if (state[i] != STATE_ON_STAGE) continue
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
            outArray[ptr++] = 1.0f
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
        const val WALL_LIMIT = 0.98f
        const val SIDE_OUTFLOW_LIMIT = 1.62f

        private const val BASE_GRAVITY_ACCEL = 3.25f
        private const val GRID_DIM = 64
        private const val GRID_CELL_COUNT = GRID_DIM * GRID_DIM
        private const val HASH_HALF_EXTENT = 1.65f
        private const val HASH_INV_CELL = GRID_DIM / (HASH_HALF_EXTENT * 2f)

        // Plastic constant 2D R2 low-discrepancy constants for uniform whole-image grain scatter
        private const val R2_ALPHA1 = 0.7548776662466927
        private const val R2_ALPHA2 = 0.5698402909980532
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
    private var pendingResetNonce = -1

    private var appliedResetNonce = -1
    private var appliedSideEmissionOnly: Boolean? = null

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

    fun requestReset(nonce: Int) {
        pendingResetNonce = nonce
        paramsLock.withLock {
            wakeCondition.signalAll()
        }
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
            var forcePublish = false
            val resetNonce = pendingResetNonce
            if (resetNonce != appliedResetNonce || appliedSideEmissionOnly != params.sideEmissionOnly) {
                appliedResetNonce = resetNonce
                appliedSideEmissionOnly = params.sideEmissionOnly
                pendingKickStrength = 0f
                pendingSnareStrength = 0f
                sim.reset(params)
                stepper.reset()
                forcePublish = true
            }

            val kick = pendingKickStrength
            if (kick > 0.01f) {
                pendingKickStrength = 0f
                if (params.speed > 0.001f) {
                    sim.triggerKickImpulse(
                        strength = kick,
                        intensity = params.intensity,
                        bassPulseEnabled = params.bassPulseEnabled,
                        bassPulseMode = params.bassPulseMode,
                        bassPulseStrength = params.bassPulseStrength
                    )
                }
            }
            val snare = pendingSnareStrength
            if (snare > 0.01f) {
                pendingSnareStrength = 0f
                if (params.speed > 0.001f) {
                    sim.triggerSnareShockwave(snare, params.intensity)
                }
            }

            val stepped = if (params.speed > 0.001f) {
                stepper.advance(dtSec) { fixedDt ->
                    sim.step(fixedDt, params, solverIterations = 2)
                }
            } else {
                stepper.reset()
                0
            }
            if (stepped > 0 || forcePublish) {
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
