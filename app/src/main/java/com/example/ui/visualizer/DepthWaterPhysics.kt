package com.example.ui.visualizer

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

internal data class WaterPhysicsParams(
    val gravityX: Float = 0f,
    val gravityY: Float = -1f,
    val gravityZ: Float = 0f,
    val amount: Float = 1.0f,
    val weight: Float = 1.0f,
    val thickness: Float = 1.0f,
    val refillSpeed: Float = 1.0f,
    val intensity: Float = 1.0f
)

/**
 * Pure-Kotlin 2D Position Based Fluids (PBF) simulation with:
 * - Poly6 density estimator & Spiky kernel pressure-constraint Lagrange multipliers (lambda)
 * - Tensile-instability corrective pressure (S_corr) for realistic surface tension & droplet cohesion
 * - XSPH viscosity smoothing driven by `thickness`
 * - Gravity sloshing, pouring/draining off tilted edges, and top-stream refill driven by `refillSpeed`
 * - Kick upward/outward splashes, Snare concentric ripple waves, Hi-hat surface energy shimmer
 *
 * Used directly by unit tests and by the background worker [DepthWaterCpuWorker].
 */
internal class WaterPbfSimulation(
    val maxParticles: Int = DEFAULT_WATER_PARTICLES
) {
    val posX = FloatArray(maxParticles)
    val posY = FloatArray(maxParticles)
    private val prevX = FloatArray(maxParticles)
    private val prevY = FloatArray(maxParticles)
    val velX = FloatArray(maxParticles)
    val velY = FloatArray(maxParticles)
    val energy = FloatArray(maxParticles)
    val state = IntArray(maxParticles) // 0 = pooled, 1 = active on stage, 2 = draining off edge

    private val lambda = FloatArray(maxParticles)
    private val deltaX = FloatArray(maxParticles)
    private val deltaY = FloatArray(maxParticles)
    private val xsphX = FloatArray(maxParticles)
    private val xsphY = FloatArray(maxParticles)
    private val seed = FloatArray(maxParticles)

    private val cellHead = IntArray(GRID_CELL_COUNT)
    private val nextParticle = IntArray(maxParticles)

    private var activeCountTarget = maxParticles
    private var refillAccumulator = 0f
    private var simClockSec = 0f

    var activeOnStageCount = 0
        private set

    init {
        reset(WaterPhysicsParams())
    }

    fun reset(params: WaterPhysicsParams = WaterPhysicsParams()) {
        simClockSec = 0f
        refillAccumulator = 0f
        val target = targetCountForAmount(params.amount)
        activeCountTarget = target
        var active = 0
        val cols = sqrt(target.toFloat() * 1.45f).toInt().coerceAtLeast(12)
        val rows = ((target + cols - 1) / cols).coerceAtLeast(8)
        for (i in 0 until maxParticles) {
            val s = hash01(i, 103)
            val s2 = hash01(i, 719)
            seed[i] = s
            velX[i] = 0f
            velY[i] = 0f
            energy[i] = 0f
            if (i < target) {
                val col = i % cols
                val row = i / cols
                val u = (col + 0.5f + (s - 0.5f) * 0.45f) / cols
                val v = (row + 0.5f + (s2 - 0.5f) * 0.45f) / rows
                // Pool resting in the lower ~55% of the frame at startup so slosh/waves are immediately clear
                val x = ((u * 2f - 1f) * 0.90f).coerceIn(-WALL_BOUND, WALL_BOUND)
                val y = (-0.94f + v * 1.06f).coerceIn(-WALL_BOUND, WALL_BOUND)
                posX[i] = x
                posY[i] = y
                prevX[i] = x
                prevY[i] = y
                state[i] = STATE_ACTIVE
                active++
            } else {
                posX[i] = 0f
                posY[i] = 1.25f
                prevX[i] = 0f
                prevY[i] = 1.25f
                state[i] = STATE_POOLED
            }
        }
        activeOnStageCount = active
    }

    fun triggerKickSplash(strength: Float, intensity: Float = 1.0f) {
        val s = (strength * intensity).coerceIn(0f, 2.5f)
        if (s <= 0.01f) return
        for (i in 0 until maxParticles) {
            if (state[i] != STATE_ACTIVE) continue
            val rx = posX[i]
            val ry = posY[i]
            val d = sqrt(rx * rx + ry * ry).coerceAtLeast(0.02f)
            val centerBias = max(0.18f, 1.15f - d * 0.65f)
            val swirl = (seed[i] - 0.5f) * 0.55f
            velX[i] += ((rx / d) * 0.65f + swirl) * s * centerBias
            velY[i] += (0.85f + seed[i] * 0.55f) * s * centerBias
            energy[i] = max(energy[i], (0.55f + 0.45f * centerBias) * min(1f, s))
        }
    }

    fun triggerSnareRipple(strength: Float, intensity: Float = 1.0f) {
        val s = (strength * intensity).coerceIn(0f, 2.5f)
        if (s <= 0.01f) return
        for (i in 0 until maxParticles) {
            if (state[i] != STATE_ACTIVE) continue
            val d = sqrt(posX[i] * posX[i] + posY[i] * posY[i]).coerceAtLeast(0.01f)
            val wave = sin(d * 20f - simClockSec * 8f)
            val ripple = cos(d * 18f) * 0.48f * s
            velX[i] += (posX[i] / d) * ripple * 0.42f
            velY[i] += wave * 0.52f * s
            energy[i] = max(energy[i], abs(wave) * 0.78f * min(1f, s))
        }
    }

    fun triggerHatShimmer(strength: Float) {
        val s = strength.coerceIn(0f, 1.5f)
        if (s <= 0.04f) return
        for (i in 0 until maxParticles) {
            if (state[i] != STATE_ACTIVE) continue
            val glint = ((seed[i] * 17.3f + simClockSec * 9f) % 1f)
            if (glint > 0.72f) {
                energy[i] = max(energy[i], 0.65f * s)
            }
        }
    }

    fun step(
        dtSec: Float,
        params: WaterPhysicsParams,
        solverIterations: Int = 2
    ) {
        val dt = dtSec.coerceIn(0.004f, 0.025f)
        simClockSec += dt

        val target = targetCountForAmount(params.amount)
        activeCountTarget = target

        val weight = params.weight.coerceIn(0.2f, 2.5f)
        val thickness = params.thickness.coerceIn(0.2f, 2.0f)
        val viscosity = (0.045f * thickness).coerceIn(0.008f, 0.16f)

        // Screen gravity downward baseline + tilt X/Y slosh.
        // At level (CalibratedGravity gx=0, gy=0), liquid still experiences downward -Y pond gravity (-0.85)
        // plus horizontal tilt gx * 2.8 and vertical tilt gy * 2.8 so tilting sloshes vividly and pours off tilted edges.
        val gravX = (params.gravityX * 3.1f) * weight
        val gravY = (-0.95f + params.gravityY * 2.9f) * weight

        val tiltMag = sqrt(params.gravityX * params.gravityX + params.gravityY * params.gravityY)
        val allowDrain = tiltMag > 0.24f

        // 1. Predict velocities & positions + drain off edges if tilted strongly
        var currentActive = 0
        for (i in 0 until maxParticles) {
            when (state[i]) {
                STATE_POOLED -> Unit
                STATE_DRAINING -> {
                    velX[i] += gravX * dt * 1.4f
                    velY[i] += (gravY - 1.5f) * dt
                    posX[i] += velX[i] * dt
                    posY[i] += velY[i] * dt
                    if (abs(posX[i]) > 1.38f || abs(posY[i]) > 1.38f) {
                        state[i] = STATE_POOLED
                    }
                }
                else -> {
                    currentActive++
                    prevX[i] = posX[i]
                    prevY[i] = posY[i]
                    energy[i] = max(0f, energy[i] - dt * 1.65f)

                    val vx = velX[i] * 0.994f + gravX * dt
                    val vy = velY[i] * 0.994f + gravY * dt
                    velX[i] = vx
                    velY[i] = vy
                    posX[i] += vx * dt
                    posY[i] += vy * dt

                    if (allowDrain) {
                        val pouringOutX = (posX[i] > WALL_BOUND + 0.03f && params.gravityX > 0.24f) ||
                            (posX[i] < -WALL_BOUND - 0.03f && params.gravityX < -0.24f)
                        val pouringOutY = (posY[i] < -WALL_BOUND - 0.03f && params.gravityY < -0.18f) ||
                            (posY[i] > WALL_BOUND + 0.03f && params.gravityY > 0.35f)
                        if (pouringOutX || pouringOutY) {
                            state[i] = STATE_DRAINING
                            currentActive--
                            continue
                        }
                    }

                    // Soft wall clamp when not pouring over the tilted lip
                    if (posX[i] < -WALL_BOUND) {
                        posX[i] = -WALL_BOUND
                        if (velX[i] < 0f) velX[i] *= -0.18f
                    } else if (posX[i] > WALL_BOUND) {
                        posX[i] = WALL_BOUND
                        if (velX[i] > 0f) velX[i] *= -0.18f
                    }
                    if (posY[i] < -WALL_BOUND) {
                        posY[i] = -WALL_BOUND
                        if (velY[i] < 0f) velY[i] *= -0.18f
                    } else if (posY[i] > WALL_BOUND) {
                        posY[i] = WALL_BOUND
                        if (velY[i] > 0f) velY[i] *= -0.18f
                    }
                }
            }
        }

        // 2. Top-edge refill stream driven by `refillSpeed`
        val deficit = (activeCountTarget - currentActive).coerceAtLeast(0)
        if (deficit > 0 && params.refillSpeed > 0.005f) {
            val spawnRatePerSec = (180f + maxParticles * 0.20f) * params.refillSpeed.coerceIn(0f, 3.5f)
            refillAccumulator += spawnRatePerSec * dt
            val toSpawn = min(deficit, refillAccumulator.toInt())
            if (toSpawn > 0) {
                refillAccumulator -= toSpawn
                var spawned = 0
                for (i in 0 until maxParticles) {
                    if (spawned >= toSpawn) break
                    if (state[i] != STATE_POOLED) continue
                    val jitter = (hash01(i + (simClockSec * 120f).toInt(), 31) - 0.5f) * 0.14f
                    val streamX = (sin(simClockSec * 2.1f) * 0.12f + jitter).coerceIn(-0.45f, 0.45f)
                    val streamY = WALL_BOUND - 0.02f - hash01(i, 59) * 0.04f
                    posX[i] = streamX
                    posY[i] = streamY
                    prevX[i] = streamX
                    prevY[i] = streamY
                    velX[i] = jitter * 0.4f
                    velY[i] = -0.75f - seed[i] * 0.35f
                    energy[i] = 0.25f
                    state[i] = STATE_ACTIVE
                    spawned++
                    currentActive++
                }
            }
        }
        activeOnStageCount = currentActive

        // 3. PBF Spatial-Hash Density & Incompressibility Constraint Solver + Surface Tension (S_corr)
        val iters = solverIterations.coerceIn(1, 3)
        repeat(iters) {
            rebuildSpatialHash()
            computePbfLambdas()
            applyPbfPositionDeltas()
        }

        // 4. Velocity derivation + XSPH viscosity + final containment
        val invDt = 1f / dt
        rebuildSpatialHash()
        computeXsphViscosity(viscosity)

        for (i in 0 until maxParticles) {
            if (state[i] != STATE_ACTIVE) continue

            if (!allowDrain) {
                posX[i] = posX[i].coerceIn(-WALL_BOUND, WALL_BOUND)
                posY[i] = posY[i].coerceIn(-WALL_BOUND, WALL_BOUND)
            } else {
                posX[i] = posX[i].coerceIn(-1.05f, 1.05f)
                posY[i] = posY[i].coerceIn(-1.05f, 1.05f)
            }

            val vx = (((posX[i] - prevX[i]) * invDt) + xsphX[i]).coerceIn(-4.2f, 4.2f)
            val vy = (((posY[i] - prevY[i]) * invDt) + xsphY[i]).coerceIn(-4.2f, 4.2f)
            velX[i] = vx
            velY[i] = vy
        }
    }

    private fun computePbfLambdas() {
        val h = SMOOTH_H
        val h2 = h * h
        val poly6Norm = 4f / (Math.PI.toFloat() * h2 * h2 * h2 * h2)
        val spikyGradScale = -30f / (Math.PI.toFloat() * h2 * h2 * h)
        val restInv = 1f / REST_DENSITY

        for (i in 0 until maxParticles) {
            if (state[i] != STATE_ACTIVE) {
                lambda[i] = 0f
                continue
            }
            val px = posX[i]
            val py = posY[i]
            val cx = ((px + HASH_HALF) * HASH_INV).toInt().coerceIn(0, GRID_DIM - 1)
            val cy = ((py + HASH_HALF) * HASH_INV).toInt().coerceIn(0, GRID_DIM - 1)

            var rho = h2 * h2 * h2 * poly6Norm // self density contribution (r = 0)
            var sumGradSq = 0f
            var gradSelfX = 0f
            var gradSelfY = 0f

            for (dyCell in -1..1) {
                val ny = cy + dyCell
                if (ny !in 0 until GRID_DIM) continue
                val rowOff = ny * GRID_DIM
                for (dxCell in -1..1) {
                    val nx = cx + dxCell
                    if (nx !in 0 until GRID_DIM) continue
                    var j = cellHead[rowOff + nx]
                    var visited = 0
                    while (j != -1 && visited < 24) {
                        visited++
                        if (j != i && state[j] == STATE_ACTIVE) {
                            val rx = px - posX[j]
                            val ry = py - posY[j]
                            val r2 = rx * rx + ry * ry
                            if (r2 < h2 && r2 > 1e-8f) {
                                val diff = h2 - r2
                                rho += poly6Norm * diff * diff * diff
                                val r = sqrt(r2)
                                val hMinusR = h - r
                                val gradFactor = spikyGradScale * hMinusR * hMinusR / r * restInv
                                val gx = gradFactor * rx
                                val gy = gradFactor * ry
                                gradSelfX += gx
                                gradSelfY += gy
                                sumGradSq += gx * gx + gy * gy
                            }
                        }
                        j = nextParticle[j]
                    }
                }
            }

            sumGradSq += gradSelfX * gradSelfX + gradSelfY * gradSelfY
            val c = max(0f, rho * restInv - 1f)
            lambda[i] = -c / (sumGradSq + CFM_EPSILON)
        }
    }

    private fun applyPbfPositionDeltas() {
        val h = SMOOTH_H
        val h2 = h * h
        val spikyGradScale = -30f / (Math.PI.toFloat() * h2 * h2 * h)
        val poly6Norm = 4f / (Math.PI.toFloat() * h2 * h2 * h2 * h2)
        val qDist = 0.25f * h
        val qDiff = h2 - qDist * qDist
        val wQ = max(1e-6f, poly6Norm * qDiff * qDiff * qDiff)
        val restInv = 1f / REST_DENSITY

        for (i in 0 until maxParticles) {
            if (state[i] != STATE_ACTIVE) {
                deltaX[i] = 0f
                deltaY[i] = 0f
                continue
            }
            val px = posX[i]
            val py = posY[i]
            val li = lambda[i]
            val cx = ((px + HASH_HALF) * HASH_INV).toInt().coerceIn(0, GRID_DIM - 1)
            val cy = ((py + HASH_HALF) * HASH_INV).toInt().coerceIn(0, GRID_DIM - 1)

            var dxSum = 0f
            var dySum = 0f
            for (dyCell in -1..1) {
                val ny = cy + dyCell
                if (ny !in 0 until GRID_DIM) continue
                val rowOff = ny * GRID_DIM
                for (dxCell in -1..1) {
                    val nx = cx + dxCell
                    if (nx !in 0 until GRID_DIM) continue
                    var j = cellHead[rowOff + nx]
                    var visited = 0
                    while (j != -1 && visited < 24) {
                        visited++
                        if (j != i && state[j] == STATE_ACTIVE) {
                            val rx = px - posX[j]
                            val ry = py - posY[j]
                            val r2 = rx * rx + ry * ry
                            if (r2 < h2 && r2 > 1e-8f) {
                                val r = sqrt(r2)
                                val hMinusR = h - r
                                val diff = h2 - r2
                                val w = poly6Norm * diff * diff * diff
                                val ratio = w / wQ
                                // Tensile instability correction (surface tension clustering)
                                val sCorr = -0.0022f * ratio * ratio * ratio * ratio
                                val scale = (li + lambda[j] + sCorr) * (spikyGradScale * hMinusR * hMinusR / r) * restInv
                                dxSum += rx * scale
                                dySum += ry * scale
                            }
                        }
                        j = nextParticle[j]
                    }
                }
            }
            deltaX[i] = dxSum.coerceIn(-0.045f, 0.045f)
            deltaY[i] = dySum.coerceIn(-0.045f, 0.045f)
        }

        for (i in 0 until maxParticles) {
            if (state[i] != STATE_ACTIVE) continue
            posX[i] += deltaX[i]
            posY[i] += deltaY[i]
        }
    }

    private fun computeXsphViscosity(viscosity: Float) {
        val h = SMOOTH_H
        val h2 = h * h
        val poly6Norm = 4f / (Math.PI.toFloat() * h2 * h2 * h2 * h2)
        val restInv = 1f / REST_DENSITY

        for (i in 0 until maxParticles) {
            if (state[i] != STATE_ACTIVE) {
                xsphX[i] = 0f
                xsphY[i] = 0f
                continue
            }
            val px = posX[i]
            val py = posY[i]
            val vx = velX[i]
            val vy = velY[i]
            val cx = ((px + HASH_HALF) * HASH_INV).toInt().coerceIn(0, GRID_DIM - 1)
            val cy = ((py + HASH_HALF) * HASH_INV).toInt().coerceIn(0, GRID_DIM - 1)

            var sx = 0f
            var sy = 0f
            for (dyCell in -1..1) {
                val ny = cy + dyCell
                if (ny !in 0 until GRID_DIM) continue
                val rowOff = ny * GRID_DIM
                for (dxCell in -1..1) {
                    val nx = cx + dxCell
                    if (nx !in 0 until GRID_DIM) continue
                    var j = cellHead[rowOff + nx]
                    var visited = 0
                    while (j != -1 && visited < 20) {
                        visited++
                        if (j != i && state[j] == STATE_ACTIVE) {
                            val rx = px - posX[j]
                            val ry = py - posY[j]
                            val r2 = rx * rx + ry * ry
                            if (r2 < h2) {
                                val diff = h2 - r2
                                val w = poly6Norm * diff * diff * diff * restInv
                                sx += (velX[j] - vx) * w
                                sy += (velY[j] - vy) * w
                            }
                        }
                        j = nextParticle[j]
                    }
                }
            }
            xsphX[i] = (sx * viscosity).coerceIn(-0.8f, 0.8f)
            xsphY[i] = (sy * viscosity).coerceIn(-0.8f, 0.8f)
        }
    }

    private fun rebuildSpatialHash() {
        cellHead.fill(-1)
        for (i in 0 until maxParticles) {
            if (state[i] != STATE_ACTIVE) continue
            val cx = ((posX[i] + HASH_HALF) * HASH_INV).toInt().coerceIn(0, GRID_DIM - 1)
            val cy = ((posY[i] + HASH_HALF) * HASH_INV).toInt().coerceIn(0, GRID_DIM - 1)
            val cell = cy * GRID_DIM + cx
            nextParticle[i] = cellHead[cell]
            cellHead[cell] = i
        }
    }

    private fun targetCountForAmount(amount: Float): Int {
        val ratio = (amount / 1.35f).coerceIn(0.15f, 1.0f)
        return (maxParticles * ratio).toInt().coerceIn(64, maxParticles)
    }

    /**
     * Packs active & draining water particles into `[x, y, speedMag, energy]` (4 floats per particle).
     */
    fun packRenderBuffer(outArray: FloatArray, outBuffer: FloatBuffer): Int {
        var count = 0
        var ptr = 0
        val maxPack = min(maxParticles, outArray.size / FLOATS_PER_PARTICLE)
        for (i in 0 until maxPack) {
            val st = state[i]
            if (st == STATE_POOLED) continue
            val spd = sqrt(velX[i] * velX[i] + velY[i] * velY[i]).coerceIn(0f, 3f)
            outArray[ptr++] = posX[i]
            outArray[ptr++] = posY[i]
            outArray[ptr++] = spd
            outArray[ptr++] = energy[i]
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
        const val DEFAULT_WATER_PARTICLES = 1600
        const val FLOATS_PER_PARTICLE = 4 // x, y, speed, energy
        const val BYTES_PER_PARTICLE = FLOATS_PER_PARTICLE * 4

        const val STATE_POOLED = 0
        const val STATE_ACTIVE = 1
        const val STATE_DRAINING = 2
        const val WALL_BOUND = 0.96f

        private const val SMOOTH_H = 0.088f
        private const val REST_DENSITY = 420f
        private const val CFM_EPSILON = 280f
        private const val GRID_DIM = 32
        private const val GRID_CELL_COUNT = GRID_DIM * GRID_DIM
        private const val HASH_HALF = 1.25f
        private const val HASH_INV = GRID_DIM / (HASH_HALF * 2f)
    }
}

/**
 * Dedicated fixed-timestep background CPU worker thread for 2D PBF Water physics.
 */
internal class DepthWaterCpuWorker(
    initialParticles: Int = WaterPbfSimulation.DEFAULT_WATER_PARTICLES
) {
    private val sim = WaterPbfSimulation(maxParticles = initialParticles)
    private val stepper = FixedTimestepStepper(FixedTimestepStepper.DEFAULT_FIXED_DT, maxSubStepsPerTick = 3)

    private val paramsLock = ReentrantLock()
    private val wakeCondition = paramsLock.newCondition()

    @Volatile
    private var latestParams = WaterPhysicsParams()

    @Volatile
    private var paused = true

    @Volatile
    private var running = false

    @Volatile
    private var pendingKick = 0f

    @Volatile
    private var pendingSnare = 0f

    @Volatile
    private var pendingHat = 0f

    private val packArray = FloatArray(initialParticles * WaterPbfSimulation.FLOATS_PER_PARTICLE)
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
        val thread = Thread({ runLoop() }, "DepthWaterCpuWorker")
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

    fun updateParams(params: WaterPhysicsParams) {
        latestParams = params
    }

    fun enqueueKick(strength: Float) {
        pendingKick = max(pendingKick, strength)
    }

    fun enqueueSnare(strength: Float) {
        pendingSnare = max(pendingSnare, strength)
    }

    fun enqueueHat(strength: Float) {
        pendingHat = max(pendingHat, strength)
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

            val params = latestParams
            val kick = pendingKick
            if (kick > 0.01f) {
                pendingKick = 0f
                sim.triggerKickSplash(kick, params.intensity)
            }
            val snare = pendingSnare
            if (snare > 0.01f) {
                pendingSnare = 0f
                sim.triggerSnareRipple(snare, params.intensity)
            }
            val hat = pendingHat
            if (hat > 0.01f) {
                pendingHat = 0f
                sim.triggerHatShimmer(hat)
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
