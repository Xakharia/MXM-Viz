package com.example.ui.visualizer

import com.example.model.FireOrigin
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal enum class FluidSolverMode {
    FIRE,
    SMOKE
}

internal data class FireSmokeParams(
    val mode: FluidSolverMode = FluidSolverMode.FIRE,
    val fireOrigin: FireOrigin = FireOrigin.SIDES_AND_TOP,
    val gravityX: Float = 0f,
    val gravityY: Float = -1f,
    val tiltVelX: Float = 0f,
    val tiltVelY: Float = 0f,
    val amount: Float = 0.55f,
    val weight: Float = 1.0f,
    val thickness: Float = 1.0f,
    val refillSpeed: Float = 1.0f,
    val intensity: Float = 1.0f,
    val sideOutflowOnly: Boolean = false,
    val artRectUMin: Float = 0.18f,
    val artRectVMin: Float = 0.16f,
    val artRectUMax: Float = 0.82f,
    val artRectVMax: Float = 0.84f
)

/**
 * Pure-Kotlin 2D Eulerian Stable Fluids solver at 128x256 resolution:
 * - Semi-Lagrangian velocity & scalar advection
 * - Vorticity confinement for gentle curling flames and dense heavy gas eddies
 * - Incompressible Jacobi pressure projection (divergence -> pressure -> gradient subtract)
 *
 * Fire burns slowly along the artwork sides and/or top edge with zero beat/drum reactivity.
 * Smoke behaves as a heavy gas driven purely by gravity/tilting and viscous drift.
 */
internal class StableFluidSolver2D(
    val width: Int = DEFAULT_GRID_WIDTH,
    val height: Int = DEFAULT_GRID_HEIGHT
) {
    private val size = width * height

    var velX = FloatArray(size)
        private set
    private var velX0 = FloatArray(size)

    var velY = FloatArray(size)
        private set
    private var velY0 = FloatArray(size)

    private val curl = FloatArray(size)
    private val div = FloatArray(size)
    private val pressure = FloatArray(size)
    private val pressureTmp = FloatArray(size)

    // Primary transported scalar fields:
    // FIRE mode: primary = fuel/heat, secondary = temperature
    // SMOKE mode: primary = dense gas concentration, secondary = vapor weight/lift mask
    var primaryField = FloatArray(size)
        private set
    private var primaryField0 = FloatArray(size)

    var secondaryField = FloatArray(size)
        private set
    private var secondaryField0 = FloatArray(size)

    var auxFieldA = FloatArray(size)
        private set
    private var auxFieldA0 = FloatArray(size)

    var auxFieldB = FloatArray(size)
        private set
    private var auxFieldB0 = FloatArray(size)

    private val obsGradX = FloatArray(size)
    private val obsGradY = FloatArray(size)
    private val obsEdge = FloatArray(size)
    private var rawObsHeights: FloatArray? = null
    private var rawObsSide: Int = 0
    private var lastObsUMin = -1f
    private var lastObsVMin = -1f
    private var lastObsUMax = -1f
    private var lastObsVMax = -1f

    private var simTimeSec = 0f
    private var activeMode = FluidSolverMode.FIRE
    private var activeSideOutflow = false
    private var activeFireOrigin = FireOrigin.SIDES_AND_TOP

    private val smokeRng = Random(1337)
    private var smokeCycleTimerSec = 0f
    var smokeCycleCount = 0
        private set
    var smokeEntranceEdge = 0
        private set
    var smokeEntrancePos = 0.5f
        private set
    private var smokeAimDirX = 1f
    private var smokeAimDirY = 0f
    private var smokeEntranceSpread = 0.11f

    init {
        pickNextSmokeEntrance(initial = true)
    }

    fun setObstacleField(heights: FloatArray, side: Int) {
        if (side <= 1 || heights.size < side * side) return
        rawObsHeights = heights
        rawObsSide = side
        lastObsUMin = -1f
    }

    private fun rebuildObstacleMapIfNeeded(uMin: Float, vMin: Float, uMax: Float, vMax: Float) {
        if (abs(uMin - lastObsUMin) < 0.005f &&
            abs(vMin - lastObsVMin) < 0.005f &&
            abs(uMax - lastObsUMax) < 0.005f &&
            abs(vMax - lastObsVMax) < 0.005f
        ) {
            return
        }
        lastObsUMin = uMin
        lastObsVMin = vMin
        lastObsUMax = uMax
        lastObsVMax = vMax

        val heights = rawObsHeights
        val side = rawObsSide
        val spanU = max(0.05f, uMax - uMin)
        val spanV = max(0.05f, vMax - vMin)

        // Build scalar elevation field across the smoke grid (with a gentle image-frame bump around artRect)
        val elev = FloatArray(size)
        for (y in 0 until height) {
            val v = y / (height - 1f)
            val inV = (v - vMin) / spanV
            val row = y * width
            for (x in 0 until width) {
                val u = x / (width - 1f)
                val inU = (u - uMin) / spanU
                val idx = row + x
                if (inU in 0f..1f && inV in 0f..1f) {
                    val sampleH = if (heights != null && side > 1 && heights.size >= side * side) {
                        val fx = inU * (side - 1)
                        val fy = (1f - inV) * (side - 1)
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
                        (h00 + (h10 - h00) * tx) * (1f - ty) + (h01 + (h11 - h01) * tx) * ty
                    } else {
                        val dxC = (inU - 0.5f) * 2f
                        val dyC = (inV - 0.5f) * 2f
                        (1f - sqrt(dxC * dxC + dyC * dyC)).coerceIn(0f, 1f)
                    }
                    // Combine image silhouette step + internal relief height
                    val borderDist = min(min(inU, 1f - inU), min(inV, 1f - inV))
                    val borderRamp = (borderDist / 0.08f).coerceIn(0f, 1f)
                    elev[idx] = borderRamp * (0.28f + sampleH.coerceIn(0f, 1f) * 0.72f)
                } else {
                    elev[idx] = 0f
                }
            }
        }

        // Compute normalized gradients & contour edge magnitude
        obsGradX.fill(0f)
        obsGradY.fill(0f)
        obsEdge.fill(0f)
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val gx = (elev[idx + 1] - elev[idx - 1]) * 0.5f
                val gy = (elev[idx + width] - elev[idx - width]) * 0.5f
                val mag = sqrt(gx * gx + gy * gy)
                if (mag > 0.004f) {
                    obsGradX[idx] = gx / mag
                    obsGradY[idx] = gy / mag
                    obsEdge[idx] = (mag * 9.5f).coerceIn(0f, 1f)
                }
            }
        }
    }

    private fun pickNextSmokeEntrance(initial: Boolean = false) {
        val prevEdge = smokeEntranceEdge
        val nextEdge = if (initial) {
            smokeRng.nextInt(4)
        } else {
            // Pick a different edge so each 4s spot visibly originates from a fresh direction
            val offset = 1 + smokeRng.nextInt(3)
            (prevEdge + offset) % 4
        }
        smokeEntranceEdge = nextEdge
        smokeEntrancePos = 0.24f + smokeRng.nextFloat() * 0.52f
        smokeEntranceSpread = 0.11f + smokeRng.nextFloat() * 0.05f

        val startU: Float
        val startV: Float
        when (nextEdge) {
            0 -> { startU = 0.08f; startV = smokeEntrancePos } // Left edge
            1 -> { startU = 0.92f; startV = smokeEntrancePos } // Right edge
            2 -> { startU = smokeEntrancePos; startV = 0.08f } // Bottom edge
            else -> { startU = smokeEntrancePos; startV = 0.92f } // Top edge
        }
        // Aim smoothly through the artwork center with slight randomized angle offset
        val targetU = 0.5f + (smokeRng.nextFloat() - 0.5f) * 0.34f
        val targetV = 0.5f + (smokeRng.nextFloat() - 0.5f) * 0.34f
        val dx = targetU - startU
        val dy = targetV - startV
        val len = sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
        smokeAimDirX = dx / len
        smokeAimDirY = dy / len
        smokeCycleTimerSec = 0f
        if (!initial) {
            smokeCycleCount++
        }
    }

    fun clear() {
        velX.fill(0f)
        velX0.fill(0f)
        velY.fill(0f)
        velY0.fill(0f)
        curl.fill(0f)
        div.fill(0f)
        pressure.fill(0f)
        pressureTmp.fill(0f)
        primaryField.fill(0f)
        primaryField0.fill(0f)
        secondaryField.fill(0f)
        secondaryField0.fill(0f)
        auxFieldA.fill(0f)
        auxFieldA0.fill(0f)
        auxFieldB.fill(0f)
        auxFieldB0.fill(0f)
    }

    fun seedInitialSmoke(sideOutflowOnly: Boolean = false) {
        if (sideOutflowOnly) {
            for (y in 0 until height) {
                val ny = y / (height - 1f)
                val row = y * width
                for (x in 0 until width) {
                    val nx = x / (width - 1f)
                    val w1 = 0.5f + 0.5f * sin(nx * 7.5f + ny * 4.2f)
                    val w2 = 0.5f + 0.5f * sin(nx * 13.0f - ny * 9.1f)
                    val leftBand = if (nx in 0.06f..0.22f) 1f - abs(nx - 0.16f) / 0.10f else 0f
                    val rightBand = if (nx in 0.78f..0.94f) 1f - abs(nx - 0.84f) / 0.10f else 0f
                    val vertFade = (1f - abs(ny * 2f - 1f) * 0.35f).coerceIn(0.2f, 1f)
                    val band = max(leftBand, rightBand).coerceIn(0f, 1f) * vertFade
                    val d = band * (0.48f + w1 * 0.24f + w2 * 0.14f)
                    val idx = row + x
                    primaryField[idx] = d
                    secondaryField[idx] = d * 0.55f
                    if (nx < 0.24f) velX[idx] = -4.5f * band else if (nx > 0.76f) velX[idx] = 4.5f * band
                }
            }
        } else {
            // Start with an incoming mist plume already entering from the first random spot
            pickNextSmokeEntrance(initial = true)
            val startU = when (smokeEntranceEdge) {
                0 -> 0.06f
                1 -> 0.94f
                else -> smokeEntrancePos
            }
            val startV = when (smokeEntranceEdge) {
                2 -> 0.06f
                3 -> 0.94f
                else -> smokeEntrancePos
            }
            for (y in 1 until height - 1) {
                val ny = y / (height - 1f)
                val row = y * width
                for (x in 1 until width - 1) {
                    val nx = x / (width - 1f)
                    val dx = nx - startU
                    val dy = ny - startV
                    val dist = sqrt(dx * dx + dy * dy)
                    if (dist < 0.24f) {
                        val falloff = (1f - dist / 0.24f).coerceIn(0f, 1f)
                        val billow = 0.72f + 0.28f * sin(nx * 19f + ny * 14f)
                        val d = falloff * falloff * 0.92f * billow
                        val idx = row + x
                        primaryField[idx] = d
                        secondaryField[idx] = d * 0.6f
                        velX[idx] = smokeAimDirX * 1.6f * falloff
                        velY[idx] = smokeAimDirY * 1.6f * falloff
                    }
                }
            }
        }
    }

    /**
     * Beat/drum triggers are intentionally ignored for Fire & Smoke per tilt-only / slow-burn behavior.
     */
    fun triggerKick(
        mode: FluidSolverMode,
        strength: Float,
        intensity: Float = 1.0f,
        sideOutflowOnly: Boolean = false
    ) {
        // Intentional no-op: Smoke is tilt-only and Fire is slow-burning without beat reactivity.
    }

    fun triggerSnare(
        mode: FluidSolverMode,
        strength: Float,
        intensity: Float = 1.0f,
        sideOutflowOnly: Boolean = false
    ) {
        // Intentional no-op: Smoke is tilt-only and Fire is slow-burning without snare reactivity.
    }

    fun triggerHatWisp(mode: FluidSolverMode, strength: Float) {
        // Intentional no-op: Smoke is tilt-only and Fire is slow-burning without hi-hat reactivity.
    }

    fun step(dtSec: Float, params: FireSmokeParams) {
        if (params.mode != activeMode ||
            params.sideOutflowOnly != activeSideOutflow ||
            (params.mode == FluidSolverMode.FIRE && params.fireOrigin != activeFireOrigin)
        ) {
            clear()
            activeMode = params.mode
            activeSideOutflow = params.sideOutflowOnly
            activeFireOrigin = params.fireOrigin
            if (activeMode == FluidSolverMode.SMOKE) {
                seedInitialSmoke(params.sideOutflowOnly)
            }
        }

        val dt = dtSec.coerceIn(0.005f, 0.03f)
        simTimeSec += dt

        val amount = params.amount.coerceIn(0.10f, 1.5f)
        val weight = params.weight.coerceIn(0.2f, 2.5f)
        val thickness = params.thickness.coerceIn(0.2f, 2.0f)
        val refill = params.refillSpeed.coerceIn(0f, 3.0f)

        if (params.mode == FluidSolverMode.FIRE) {
            injectFireSources(dt, amount, refill, params.fireOrigin)
            // Steady upward buoyancy slightly influenced by tilt gravity, calm slow-burning curl
            val buoyDirX = -params.gravityX * 0.55f
            val buoyDirY = (-params.gravityY).coerceIn(0.35f, 1.25f)
            applyFireBuoyancy(
                buoyDirX = buoyDirX,
                buoyDirY = buoyDirY,
                buoyancyStrength = 21f * weight,
                dt = dt
            )
            applyVorticityConfinement(strength = (4.2f / thickness.coerceAtLeast(0.55f)).coerceIn(2.0f, 8.5f), dt = dt)
        } else {
            if (params.sideOutflowOnly) {
                injectSideSmokeSources(dt, amount, refill)
                applyHeavyGasTiltForces(
                    tiltVelX = params.tiltVelX,
                    tiltVelY = params.tiltVelY,
                    gx = params.gravityX,
                    gy = params.gravityY,
                    weight = weight,
                    dt = dt
                )
            } else {
                rebuildObstacleMapIfNeeded(
                    params.artRectUMin,
                    params.artRectVMin,
                    params.artRectUMax,
                    params.artRectVMax
                )
                smokeCycleTimerSec += dt
                if (smokeCycleTimerSec >= SMOKE_ENTRANCE_INTERVAL_SEC) {
                    pickNextSmokeEntrance(initial = false)
                }
                injectRandomEntranceSmoke(dt, amount, refill, weight)
                applySmokeCrossFlowAndObstacleMorph(
                    tiltVelX = params.tiltVelX,
                    tiltVelY = params.tiltVelY,
                    gx = params.gravityX,
                    gy = params.gravityY,
                    weight = weight,
                    thickness = thickness,
                    dt = dt
                )
            }
            applyVorticityConfinement(strength = (4.6f / thickness.coerceAtLeast(0.45f)).coerceIn(2.0f, 9.5f), dt = dt)
        }

        // Viscous damping controlled by thickness (heavy gas retains sluggish inertia)
        val velDamp = if (params.mode == FluidSolverMode.SMOKE) {
            if (params.sideOutflowOnly) {
                (1f - (0.018f * thickness)).coerceIn(0.90f, 0.992f)
            } else {
                // FPS-independent drag so smoke crosses the image lazily over ~3 seconds
                (1f - (1.25f * thickness) * dt).coerceIn(0.88f, 0.985f)
            }
        } else {
            (1f - (0.014f * thickness)).coerceIn(0.92f, 0.996f)
        }
        val clampSmokeVel = params.mode == FluidSolverMode.SMOKE && !params.sideOutflowOnly
        for (i in 0 until size) {
            var vx = velX[i] * velDamp
            var vy = velY[i] * velDamp
            if (clampSmokeVel) {
                val spdSq = vx * vx + vy * vy
                if (spdSq > 9.0f) {
                    val s = 3.0f / sqrt(spdSq)
                    vx *= s
                    vy *= s
                }
            }
            velX[i] = vx
            velY[i] = vy
        }

        val openBordersForSmoke = params.mode == FluidSolverMode.SMOKE && !params.sideOutflowOnly
        projectVelocity(iterations = 10, keepClosedVertical = params.mode == FluidSolverMode.SMOKE && !openBordersForSmoke)
        advectVelocities(dt, keepClosedVertical = params.mode == FluidSolverMode.SMOKE && !openBordersForSmoke)
        projectVelocity(iterations = 8, keepClosedVertical = params.mode == FluidSolverMode.SMOKE && !openBordersForSmoke)

        // Scalar advection + natural cooling / dissipation
        val primaryDecay = if (params.mode == FluidSolverMode.FIRE) {
            (1f - dt * (1.15f + 0.30f / amount.coerceAtLeast(0.25f))).coerceIn(0.84f, 0.99f)
        } else if (params.sideOutflowOnly) {
            (1f - dt * 0.18f).coerceIn(0.97f, 0.999f)
        } else {
            // Plumes linger nicely across the image and fade out naturally after crossing
            (1f - dt * 0.30f).coerceIn(0.96f, 0.998f)
        }
        val secondaryDecay = if (params.mode == FluidSolverMode.FIRE) {
            (1f - dt * 1.28f).coerceIn(0.82f, 0.985f)
        } else {
            (1f - dt * 0.44f).coerceIn(0.94f, 0.996f)
        }
        val auxADecay = (1f - dt * 1.8f).coerceIn(0.78f, 0.98f)
        val auxBDecay = (1f - dt * 1.8f).coerceIn(0.78f, 0.98f)

        advectScalar(primaryField, primaryField0, dt, primaryDecay)
        swapPrimary()
        advectScalar(secondaryField, secondaryField0, dt, secondaryDecay)
        swapSecondary()
        advectScalar(auxFieldA, auxFieldA0, dt, auxADecay)
        swapAuxA()
        advectScalar(auxFieldB, auxFieldB0, dt, auxBDecay)
        swapAuxB()

        if (params.mode == FluidSolverMode.SMOKE) {
            if (params.sideOutflowOnly) {
                maskInteriorCenterForSideOutflow()
            } else {
                fadeSmokeAtOuterExitMargins(dt)
            }
        }
    }

    private fun maskInteriorCenterForSideOutflow() {
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val nx = x / (width - 1f)
                val centerKeep = when {
                    nx <= 0.20f || nx >= 0.80f -> 1f
                    nx < 0.28f -> 1f - (nx - 0.20f) / 0.08f
                    nx > 0.72f -> (nx - 0.72f) / 0.08f
                    else -> 0f
                }.coerceIn(0f, 1f)
                val idx = row + x
                primaryField[idx] *= centerKeep
                secondaryField[idx] *= centerKeep
                auxFieldA[idx] *= centerKeep
            }
        }
    }

    /**
     * Slow-burning border fire originating from artwork Sides and/or Top edge rising upward.
     * In the expanded Fire quad (x in [-1.18..1.18]*sX, y in [-1.00..1.56]*sY), artwork sits at
     * u in [0.076..0.924], v in [0.00..0.781], leaving clean upward/side flame headroom.
     */
    private fun injectFireSources(dt: Float, amount: Float, refill: Float, fireOrigin: FireOrigin) {
        val emission = (0.35f + amount * 0.75f) * (0.30f + refill * 0.70f)
        val injectTop = fireOrigin == FireOrigin.TOP || fireOrigin == FireOrigin.SIDES_AND_TOP
        val injectSides = fireOrigin == FireOrigin.SIDES || fireOrigin == FireOrigin.SIDES_AND_TOP

        if (injectTop) {
            val yStart = (height * 0.73f).toInt().coerceIn(2, height - 4)
            val yEnd = (height * 0.81f).toInt().coerceIn(yStart, height - 3)
            val xStart = (width * 0.08f).toInt().coerceIn(2, width - 3)
            val xEnd = (width * 0.92f).toInt().coerceIn(xStart, width - 3)
            for (y in yStart..yEnd) {
                val yMid = (yStart + yEnd) * 0.5f
                val bandW = (1f - abs(y - yMid) / max(1f, (yEnd - yStart) * 0.6f)).coerceIn(0.2f, 1f)
                val row = y * width
                for (x in xStart..xEnd) {
                    val nx = (x / (width - 1f) - 0.5f) / 0.42f
                    val edgeTaper = (1f - abs(nx) * 0.25f).coerceIn(0.35f, 1f)
                    val slowFlame = 0.50f +
                        0.30f * sin(x * 0.34f + simTimeSec * 2.6f) +
                        0.20f * sin(x * 0.71f - simTimeSec * 4.1f)
                    val inj = emission * bandW * edgeTaper * slowFlame * dt * 4.2f
                    val idx = row + x
                    primaryField[idx] = min(1.7f, primaryField[idx] + inj)
                    secondaryField[idx] = min(1.8f, secondaryField[idx] + inj * 1.05f)
                    velY[idx] += (8.5f + 8.0f * slowFlame) * emission * dt * bandW
                    velX[idx] += sin(x * 0.25f + simTimeSec * 1.9f) * 2.6f * dt
                }
            }
        }

        if (injectSides) {
            val yMin = (height * 0.06f).toInt().coerceIn(2, height - 4)
            val yMax = (height * 0.78f).toInt().coerceIn(yMin, height - 3)
            val leftStart = (width * 0.055f).toInt().coerceIn(2, width - 4)
            val leftEnd = (width * 0.115f).toInt().coerceIn(leftStart, width - 4)
            val rightStart = (width * 0.885f).toInt().coerceIn(2, width - 4)
            val rightEnd = (width * 0.945f).toInt().coerceIn(rightStart, width - 4)

            for (y in yMin..yMax) {
                val ny = (y - yMin) / max(1f, (yMax - yMin).toFloat())
                val vertEnv = (0.35f + 0.65f * sin(ny * Math.PI.toFloat())).coerceIn(0.25f, 1f)
                val slowFlickerL = 0.52f + 0.28f * sin(ny * 10.5f - simTimeSec * 2.9f) +
                    0.20f * sin(ny * 21.0f + simTimeSec * 4.3f)
                val slowFlickerR = 0.52f + 0.28f * sin(ny * 11.2f - simTimeSec * 3.1f + 1.4f) +
                    0.20f * sin(ny * 19.0f - simTimeSec * 3.8f)
                val row = y * width

                for (x in leftStart..leftEnd) {
                    val band = (1f - abs((x / (width - 1f)) - 0.082f) / 0.036f).coerceIn(0.15f, 1f)
                    val inj = emission * band * vertEnv * slowFlickerL * dt * 4.4f
                    val idx = row + x
                    primaryField[idx] = min(1.75f, primaryField[idx] + inj)
                    secondaryField[idx] = min(1.85f, secondaryField[idx] + inj * 1.05f)
                    velY[idx] += (8.0f + 7.5f * slowFlickerL) * emission * dt * band
                    velX[idx] -= (2.4f + 2.2f * slowFlickerL) * emission * dt * band
                }

                for (x in rightStart..rightEnd) {
                    val band = (1f - abs((x / (width - 1f)) - 0.918f) / 0.036f).coerceIn(0.15f, 1f)
                    val inj = emission * band * vertEnv * slowFlickerR * dt * 4.4f
                    val idx = row + x
                    primaryField[idx] = min(1.75f, primaryField[idx] + inj)
                    secondaryField[idx] = min(1.85f, secondaryField[idx] + inj * 1.05f)
                    velY[idx] += (8.0f + 7.5f * slowFlickerR) * emission * dt * band
                    velX[idx] += (2.4f + 2.2f * slowFlickerR) * emission * dt * band
                }
            }
        }
    }

    private fun injectRandomEntranceSmoke(dt: Float, amount: Float, refill: Float, weight: Float) {
        if (refill <= 0.005f) return
        // Emit strongly during the first 2.9s of each 4s cycle, then taper cleanly so the plume crosses & fades out
        val cycleFrac = (smokeCycleTimerSec / SMOKE_ENTRANCE_INTERVAL_SEC).coerceIn(0f, 1f)
        val pulseEnv = when {
            cycleFrac < 0.12f -> cycleFrac / 0.12f
            cycleFrac < 0.72f -> 1f
            cycleFrac < 0.92f -> 1f - (cycleFrac - 0.72f) / 0.20f
            else -> 0f
        }.coerceIn(0f, 1f)
        if (pulseEnv <= 0.01f) return

        val startU = when (smokeEntranceEdge) {
            0 -> 0.09f
            1 -> 0.91f
            else -> smokeEntrancePos
        }
        val startV = when (smokeEntranceEdge) {
            2 -> 0.09f
            3 -> 0.91f
            else -> smokeEntrancePos
        }
        val perpX = -smokeAimDirY
        val perpY = smokeAimDirX
        val sway = sin(simTimeSec * 2.1f) * 0.025f
        val emitterU = (startU + perpX * sway).coerceIn(0.06f, 0.94f)
        val emitterV = (startV + perpY * sway).coerceIn(0.06f, 0.94f)

        val spread = smokeEntranceSpread
        val minX = ((emitterU - spread) * (width - 1)).toInt().coerceIn(2, width - 3)
        val maxX = ((emitterU + spread) * (width - 1)).toInt().coerceIn(minX, width - 3)
        val minY = ((emitterV - spread) * (height - 1)).toInt().coerceIn(2, height - 3)
        val maxY = ((emitterV + spread) * (height - 1)).toInt().coerceIn(minY, height - 3)

        val cap = (1.05f + 0.55f * amount).coerceIn(0.55f, 1.90f)
        val emitRate = (1.85f + amount * 1.65f) * (0.45f + refill * 0.55f) * pulseEnv * dt * 2.4f
        val jetSpeed = (3.8f + 1.8f * weight) * pulseEnv

        for (y in minY..maxY) {
            val v = y / (height - 1f)
            val dy = v - emitterV
            val row = y * width
            for (x in minX..maxX) {
                val u = x / (width - 1f)
                val dx = u - emitterU
                val dist = sqrt(dx * dx + dy * dy)
                if (dist >= spread) continue
                val falloff = (1f - dist / spread).coerceIn(0f, 1f)
                val billow = 0.68f + 0.32f * sin(simTimeSec * 4.0f + dist * 34f + (x + y) * 0.25f)
                val w = falloff * falloff * billow
                val idx = row + x
                if (primaryField[idx] < cap) {
                    primaryField[idx] = min(cap, primaryField[idx] + emitRate * w)
                }
                secondaryField[idx] = min(1.35f, secondaryField[idx] + emitRate * 0.62f * w)
                val fan = cos(dist * 14f) * 0.28f
                velX[idx] += (smokeAimDirX * jetSpeed + perpX * sin(simTimeSec * 2.8f + y * 0.14f) * 1.2f + perpX * fan) * falloff * dt
                velY[idx] += (smokeAimDirY * jetSpeed + perpY * sin(simTimeSec * 2.5f + x * 0.14f) * 1.2f + perpY * fan) * falloff * dt
            }
        }
    }

    private fun applySmokeCrossFlowAndObstacleMorph(
        tiltVelX: Float,
        tiltVelY: Float,
        gx: Float,
        gy: Float,
        weight: Float,
        thickness: Float,
        dt: Float
    ) {
        val swipePushX = tiltVelX * 9.0f
        val swipePushY = -tiltVelY * 9.0f
        val ambientDrift = 1.45f + 0.70f * weight

        for (y in 1 until height - 1) {
            val ny = y / (height - 1f) * 2f - 1f
            val row = y * width
            for (x in 1 until width - 1) {
                val nx = x / (width - 1f) * 2f - 1f
                val idx = row + x
                val d = primaryField[idx]
                if (d <= 0.008f && abs(velX[idx]) < 0.05f && abs(velY[idx]) < 0.05f) continue

                val swirlX = sin(ny * 5.0f + simTimeSec * 1.15f) * 0.95f
                val swirlY = cos(nx * 5.0f - simTimeSec * 0.95f) * 0.95f

                // Steady directional carry from entrance across the image + gentle tilt influence
                var vx = velX[idx] + (smokeAimDirX * ambientDrift + gx * 3.2f * weight + swipePushX + swirlX) * dt
                var vy = velY[idx] + (smokeAimDirY * ambientDrift + gy * 3.2f * weight + swipePushY + swirlY) * dt

                // When hitting image border or raised artwork contours, bend tangentially & curl to morph shape!
                val edge = obsEdge[idx]
                if (edge > 0.04f) {
                    val ox = obsGradX[idx]
                    val oy = obsGradY[idx]
                    val vDotN = vx * ox + vy * oy
                    // Only deflect incoming flow hitting a raised slope/contour
                    if (vDotN > 0f) {
                        val deflect = (0.58f + 0.34f * edge).coerceIn(0f, 0.92f)
                        vx -= ox * vDotN * deflect
                        vy -= oy * vDotN * deflect
                        // Peel around the contour tangentially + inject billowing curl so the plume splits & morphs
                        val speed = sqrt(vx * vx + vy * vy).coerceAtLeast(0.5f)
                        val tangSign = if (vx * (-oy) + vy * ox >= 0f) 1f else -1f
                        val curlBoost = (speed * 0.75f + 1.8f) * edge * dt * (1.25f / thickness.coerceAtLeast(0.5f))
                        vx += -oy * tangSign * curlBoost
                        vy += ox * tangSign * curlBoost
                    }
                    // Extra subtle turbulent breakup along detailed edges
                    val flutter = sin(nx * 14f + ny * 11f + simTimeSec * 3.2f) * edge * 1.6f * dt
                    vx += -oy * flutter
                    vy += ox * flutter
                }

                velX[idx] = vx
                velY[idx] = vy
            }
        }
    }

    private fun fadeSmokeAtOuterExitMargins(dt: Float) {
        val fadeRate = (1f - dt * 1.85f).coerceIn(0.84f, 0.985f)
        for (y in 0 until height) {
            val v = y / (height - 1f)
            val edgeY = min(v, 1f - v)
            val row = y * width
            for (x in 0 until width) {
                val u = x / (width - 1f)
                val edgeX = min(u, 1f - u)
                val marginDist = min(edgeX, edgeY)
                if (marginDist < 0.065f) {
                    // Don't fade out directly on top of the active emitter spot
                    val isNearEntrance = when (smokeEntranceEdge) {
                        0 -> u < 0.16f && abs(v - smokeEntrancePos) < smokeEntranceSpread * 1.6f
                        1 -> u > 0.84f && abs(v - smokeEntrancePos) < smokeEntranceSpread * 1.6f
                        2 -> v < 0.16f && abs(u - smokeEntrancePos) < smokeEntranceSpread * 1.6f
                        else -> v > 0.84f && abs(u - smokeEntrancePos) < smokeEntranceSpread * 1.6f
                    }
                    if (!isNearEntrance) {
                        val idx = row + x
                        primaryField[idx] *= fadeRate
                        secondaryField[idx] *= fadeRate
                    }
                }
            }
        }
    }

    private fun injectSideSmokeSources(dt: Float, amount: Float, refill: Float) {
        val effRefill = max(0.25f, refill)
        val emitStrength = amount * effRefill * dt * 1.8f
        val leftStart = (width * 0.14f).toInt().coerceIn(2, width - 3)
        val leftEnd = (width * 0.22f).toInt().coerceIn(leftStart, width - 3)
        val rightStart = (width * 0.78f).toInt().coerceIn(2, width - 3)
        val rightEnd = (width * 0.86f).toInt().coerceIn(rightStart, width - 3)
        val cap = (0.64f * amount).coerceIn(0.22f, 1.10f)

        for (y in 4 until height - 4) {
            val ny = y / (height - 1f)
            val vertEnv = (1f - abs(ny * 2f - 1f) * 0.30f).coerceIn(0.2f, 1f)
            val wave = 0.60f + 0.40f * sin(ny * 10f + simTimeSec * 1.6f)
            val row = y * width

            for (x in leftStart..leftEnd) {
                val bandFrac = 1f - abs((x / (width - 1f)) - 0.18f) / 0.05f
                val w = bandFrac.coerceIn(0f, 1f) * vertEnv * wave
                val idx = row + x
                if (primaryField[idx] < cap) {
                    primaryField[idx] = min(cap, primaryField[idx] + emitStrength * w)
                }
                secondaryField[idx] = min(0.95f, secondaryField[idx] + emitStrength * 0.38f * w)
                velX[idx] -= 9.5f * w * dt
                velY[idx] -= 1.8f * w * dt // heavy gas gently sinks/curls as it escapes the edge
            }

            for (x in rightStart..rightEnd) {
                val bandFrac = 1f - abs((x / (width - 1f)) - 0.82f) / 0.05f
                val w = bandFrac.coerceIn(0f, 1f) * vertEnv * wave
                val idx = row + x
                if (primaryField[idx] < cap) {
                    primaryField[idx] = min(cap, primaryField[idx] + emitStrength * w)
                }
                secondaryField[idx] = min(0.95f, secondaryField[idx] + emitStrength * 0.38f * w)
                velX[idx] += 9.5f * w * dt
                velY[idx] -= 1.8f * w * dt
            }
        }
    }

    /**
     * Heavy-gas dynamics driven exclusively by gravity/tilting and ambient swirling eddies.
     * Denser gas drifts slowly in the direction of gravity (+gx, +gy) and sloshes lazily on tilt.
     */
    private fun applyHeavyGasTiltForces(
        tiltVelX: Float,
        tiltVelY: Float,
        gx: Float,
        gy: Float,
        weight: Float,
        dt: Float
    ) {
        val speed = sqrt(tiltVelX * tiltVelX + tiltVelY * tiltVelY)
        val swipePushX = tiltVelX * 34f
        val swipePushY = -tiltVelY * 34f
        // Gentle downward settling pull when phone is level so smoke feels like heavy gas
        val heavySettleY = -3.6f * weight

        for (y in 1 until height - 1) {
            val ny = y / (height - 1f) * 2f - 1f
            val row = y * width
            for (x in 1 until width - 1) {
                val nx = x / (width - 1f) * 2f - 1f
                val idx = row + x
                val gasMass = (0.35f + primaryField[idx].coerceIn(0f, 1.2f) * 0.85f)
                // Soft ambient hovering swirl so the heavy gas drifts & floats lazily around
                val swirlX = sin(ny * 4.2f + simTimeSec * 0.9f) * 2.8f
                val swirlY = sin(nx * 4.5f - simTimeSec * 0.75f) * 2.2f

                velX[idx] += (gx * 26f * weight * gasMass + swipePushX + swirlX) * dt
                velY[idx] += ((gy * 22f * weight + heavySettleY) * gasMass + swipePushY + swirlY) * dt
                if (speed > 0.35f) {
                    val radialDist = sqrt(nx * nx + ny * ny).coerceAtLeast(0.08f)
                    val pushFactor = min(1.6f, (speed - 0.35f) * 1.05f)
                    velX[idx] += (nx / radialDist) * pushFactor * 18f * dt
                    velY[idx] += (ny / radialDist) * pushFactor * 18f * dt
                }
            }
        }
    }

    private fun applyFireBuoyancy(
        buoyDirX: Float,
        buoyDirY: Float,
        buoyancyStrength: Float,
        dt: Float
    ) {
        val bx = buoyDirX * 0.75f
        val by = buoyDirY.coerceIn(0.35f, 1.35f)
        for (i in 0 until size) {
            val lift = secondaryField[i].coerceIn(0f, 2f)
            if (lift > 0.002f) {
                velX[i] += bx * lift * buoyancyStrength * dt
                velY[i] += by * lift * buoyancyStrength * dt
            }
        }
    }

    private fun applyVorticityConfinement(strength: Float, dt: Float) {
        val invTwo = 0.5f
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val dVyDx = (velY[idx + 1] - velY[idx - 1]) * invTwo
                val dVxDy = (velX[idx + width] - velX[idx - width]) * invTwo
                curl[idx] = dVyDx - dVxDy
            }
        }

        for (y in 2 until height - 2) {
            val row = y * width
            for (x in 2 until width - 2) {
                val idx = row + x
                val dwDx = (abs(curl[idx + 1]) - abs(curl[idx - 1])) * invTwo
                val dwDy = (abs(curl[idx + width]) - abs(curl[idx - width])) * invTwo
                val len = sqrt(dwDx * dwDx + dwDy * dwDy).coerceAtLeast(1e-5f)
                val nx = dwDx / len
                val ny = dwDy / len
                val c = curl[idx]
                velX[idx] += (ny * c * strength) * dt
                velY[idx] += (-nx * c * strength) * dt
            }
        }
    }

    private fun projectVelocity(iterations: Int, keepClosedVertical: Boolean = false) {
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                div[idx] = -0.5f * (
                    velX[idx + 1] - velX[idx - 1] +
                        velY[idx + width] - velY[idx - width]
                    )
                pressure[idx] = 0f
            }
        }

        repeat(iterations) {
            for (y in 1 until height - 1) {
                val row = y * width
                for (x in 1 until width - 1) {
                    val idx = row + x
                    pressureTmp[idx] = (
                        div[idx] +
                            pressure[idx - 1] + pressure[idx + 1] +
                            pressure[idx - width] + pressure[idx + width]
                        ) * 0.25f
                }
            }
            for (y in 1 until height - 1) {
                val row = y * width
                System.arraycopy(pressureTmp, row + 1, pressure, row + 1, width - 2)
            }
        }

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                velX[idx] -= 0.5f * (pressure[idx + 1] - pressure[idx - 1])
                velY[idx] -= 0.5f * (pressure[idx + width] - pressure[idx - width])
            }
        }
        enforceBoundaryConditions(keepClosedVertical)
    }

    private fun advectVelocities(dt: Float, keepClosedVertical: Boolean = false) {
        val dtX = dt * width * 0.42f
        val dtY = dt * height * 0.42f
        val maxX = width - 1.5f
        val maxY = height - 1.5f

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val px = (x - dtX * velX[idx]).coerceIn(0.5f, maxX)
                val py = (y - dtY * velY[idx]).coerceIn(0.5f, maxY)
                velX0[idx] = sampleBilinear(velX, px, py)
                velY0[idx] = sampleBilinear(velY, px, py)
            }
        }
        val tx = velX; velX = velX0; velX0 = tx
        val ty = velY; velY = velY0; velY0 = ty
        enforceBoundaryConditions(keepClosedVertical)
    }

    private fun advectScalar(src: FloatArray, dst: FloatArray, dt: Float, decay: Float) {
        val dtX = dt * width * 0.42f
        val dtY = dt * height * 0.42f
        val maxX = width - 1.5f
        val maxY = height - 1.5f

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val px = (x - dtX * velX[idx]).coerceIn(0.5f, maxX)
                val py = (y - dtY * velY[idx]).coerceIn(0.5f, maxY)
                dst[idx] = (sampleBilinear(src, px, py) * decay).coerceIn(0f, 2.6f)
            }
        }
        // Clear outer 1-cell border so flames/smoke cleanly fade at perimeter
        for (x in 0 until width) {
            dst[x] = 0f
            dst[(height - 1) * width + x] = 0f
        }
        for (y in 0 until height) {
            dst[y * width] = 0f
            dst[y * width + width - 1] = 0f
        }
    }

    private fun enforceBoundaryConditions(keepClosedVertical: Boolean = false) {
        for (x in 0 until width) {
            velX[x] = velX[x + width] * 0.35f
            velY[x] = if (keepClosedVertical) -velY[x + width] * 0.25f else 0f
            val topIdx = (height - 1) * width + x
            velX[topIdx] = velX[topIdx - width] * 0.5f
            velY[topIdx] = if (keepClosedVertical) -velY[topIdx - width] * 0.25f else max(0f, velY[topIdx - width])
        }
        for (y in 0 until height) {
            val left = y * width
            val right = left + width - 1
            velX[left] = -velX[left + 1] * 0.25f
            velX[right] = -velX[right - 1] * 0.25f
            velY[left] = velY[left + 1] * 0.8f
            velY[right] = velY[right - 1] * 0.8f
        }
    }

    private fun sampleBilinear(field: FloatArray, x: Float, y: Float): Float {
        val x0 = x.toInt().coerceIn(0, width - 2)
        val y0 = y.toInt().coerceIn(0, height - 2)
        val tx = x - x0
        val ty = y - y0
        val row0 = y0 * width
        val row1 = row0 + width
        val a = field[row0 + x0]
        val b = field[row0 + x0 + 1]
        val c = field[row1 + x0]
        val d = field[row1 + x0 + 1]
        val top = a + (b - a) * tx
        val bot = c + (d - c) * tx
        return top + (bot - top) * ty
    }

    /**
     * Packs solver state into RGBA8 texture bytes:
     * - R: density / temperature (0..255)
     * - G: heat / illumination wisp (0..255)
     * - B: redShift (Kick deep red) in Fire / curl vorticity in Smoke
     * - A: blueShift (Snare blue flame) in Fire / secondary fade in Smoke
     * Note: row 0 (bottom) maps to GL texture row 0 cleanly so UV y=0 is the bottom edge.
     */
    fun packRgbaBytes(outBuffer: ByteBuffer, mode: FluidSolverMode) {
        outBuffer.position(0)
        for (i in 0 until size) {
            val r = if (mode == FluidSolverMode.FIRE) {
                (secondaryField[i] * 145f).toInt().coerceIn(0, 255)
            } else {
                (primaryField[i] * 210f).toInt().coerceIn(0, 255)
            }
            val g = if (mode == FluidSolverMode.FIRE) {
                (primaryField[i] * 145f).toInt().coerceIn(0, 255)
            } else {
                (auxFieldA[i] * 215f).toInt().coerceIn(0, 255)
            }
            val b = if (mode == FluidSolverMode.FIRE) {
                (auxFieldA[i] * 220f).toInt().coerceIn(0, 255)
            } else {
                (min(1f, abs(curl[i]) * 0.25f) * 255f).toInt().coerceIn(0, 255)
            }
            val a = if (mode == FluidSolverMode.FIRE) {
                (auxFieldB[i] * 220f).toInt().coerceIn(0, 255)
            } else {
                (secondaryField[i] * 210f).toInt().coerceIn(0, 255)
            }
            outBuffer.put(r.toByte())
            outBuffer.put(g.toByte())
            outBuffer.put(b.toByte())
            outBuffer.put(a.toByte())
        }
        outBuffer.position(0)
    }

    private fun swapPrimary() {
        val t = primaryField; primaryField = primaryField0; primaryField0 = t
    }

    private fun swapSecondary() {
        val t = secondaryField; secondaryField = secondaryField0; secondaryField0 = t
    }

    private fun swapAuxA() {
        val t = auxFieldA; auxFieldA = auxFieldA0; auxFieldA0 = t
    }

    private fun swapAuxB() {
        val t = auxFieldB; auxFieldB = auxFieldB0; auxFieldB0 = t
    }

    companion object {
        const val DEFAULT_GRID_WIDTH = 128
        const val DEFAULT_GRID_HEIGHT = 256
        const val SMOKE_ENTRANCE_INTERVAL_SEC = 4.0f
    }
}

/**
 * Dedicated background CPU worker thread for the 128x256 Stable Fluids Fire & Smoke solver.
 */
internal class DepthFireSmokeWorker(
    val width: Int = StableFluidSolver2D.DEFAULT_GRID_WIDTH,
    val height: Int = StableFluidSolver2D.DEFAULT_GRID_HEIGHT
) {
    private val solver = StableFluidSolver2D(width = width, height = height)
    private val stepper = FixedTimestepStepper(1f / 45f, maxSubStepsPerTick = 2)

    private val paramsLock = ReentrantLock()
    private val wakeCondition = paramsLock.newCondition()

    @Volatile
    private var latestParams = FireSmokeParams()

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

    @Volatile
    private var pendingObstacleHeights: FloatArray? = null

    @Volatile
    private var pendingObstacleSide = 0

    @Volatile
    private var pendingObstacleVersion = -1L

    private var appliedObstacleVersion = -1L

    private val byteCount = width * height * 4
    private val buffers = arrayOf(
        ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder()),
        ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
    )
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
        val thread = Thread({ runLoop() }, "DepthFireSmokeWorker")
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

    fun updateParams(params: FireSmokeParams) {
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

    fun submitObstacleField(heights: FloatArray, side: Int, version: Long) {
        if (side <= 1 || heights.size < side * side) return
        pendingObstacleHeights = heights
        pendingObstacleSide = side
        pendingObstacleVersion = version
    }

    fun readLatestSnapshot(consumer: (ByteBuffer, Long) -> Unit) {
        synchronized(snapshotLock) {
            val idx = frontIdx
            val buf = buffers[idx]
            buf.position(0)
            consumer(buf, snapshotVersion)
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

            val obsH = pendingObstacleHeights
            val obsVer = pendingObstacleVersion
            if (obsH != null && obsVer != appliedObstacleVersion) {
                solver.setObstacleField(obsH, pendingObstacleSide)
                appliedObstacleVersion = obsVer
            }

            val params = latestParams
            val kick = pendingKick
            if (kick > 0.01f) {
                pendingKick = 0f
                solver.triggerKick(params.mode, kick, params.intensity, params.sideOutflowOnly)
            }
            val snare = pendingSnare
            if (snare > 0.01f) {
                pendingSnare = 0f
                solver.triggerSnare(params.mode, snare, params.intensity, params.sideOutflowOnly)
            }
            val hat = pendingHat
            if (hat > 0.01f) {
                pendingHat = 0f
                solver.triggerHatWisp(params.mode, hat)
            }

            val stepped = stepper.advance(dtSec) { fixedDt ->
                solver.step(fixedDt, params)
            }
            if (stepped > 0) {
                val backIdx = 1 - frontIdx
                solver.packRgbaBytes(buffers[backIdx], params.mode)
                synchronized(snapshotLock) {
                    frontIdx = backIdx
                    snapshotVersion++
                }
            }

            val elapsedNs = System.nanoTime() - nowNs
            val targetNs = 22_000_000L
            val sleepNs = targetNs - elapsedNs
            if (sleepNs > 1_000_000L) {
                runCatching { Thread.sleep(sleepNs / 1_000_000L, (sleepNs % 1_000_000L).toInt()) }
            }
        }
    }
}
