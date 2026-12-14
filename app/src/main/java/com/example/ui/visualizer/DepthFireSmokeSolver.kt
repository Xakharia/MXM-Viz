package com.example.ui.visualizer

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class FluidSolverMode {
    FIRE,
    SMOKE
}

internal data class FireSmokeParams(
    val mode: FluidSolverMode = FluidSolverMode.FIRE,
    val gravityX: Float = 0f,
    val gravityY: Float = -1f,
    val tiltVelX: Float = 0f,
    val tiltVelY: Float = 0f,
    val amount: Float = 1.0f,
    val weight: Float = 1.0f,
    val thickness: Float = 1.0f,
    val refillSpeed: Float = 1.0f,
    val intensity: Float = 1.0f,
    val sideOutflowOnly: Boolean = false
)

/**
 * Pure-Kotlin 2D Eulerian Stable Fluids solver at 128x256 resolution:
 * - Semi-Lagrangian velocity & scalar advection
 * - Vorticity confinement for authentic curling flames and billowing smoke vortices
 * - Incompressible Jacobi pressure projection (divergence -> pressure -> gradient subtract)
 * - Buoyancy opposite calibrated gravity (-gravityX, -gravityY) * weight
 *
 * Shared by both Fire (temperature + bottom fuel + Kick red burst + Snare blue flame shift)
 * and Smoke (slow-fading density + tilt drift + fast-tilt/swipe push-aside + Kick puff + Snare swirl + Hi-hat wisps).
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
    // FIRE mode: primary = fuel/heat, secondary = temperature, auxA = redShift (Kick), auxB = blueShift (Snare)
    // SMOKE mode: primary = smoke density, secondary = thermal lift, auxA = highlight/hat wisp, auxB = warm ember tint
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

    private var simTimeSec = 0f
    private var activeMode = FluidSolverMode.FIRE
    private var activeSideOutflow = false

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
        for (y in 0 until height) {
            val ny = y / (height - 1f)
            val row = y * width
            for (x in 0 until width) {
                val nx = x / (width - 1f)
                val w1 = 0.5f + 0.5f * sin(nx * 9.5f + ny * 4.2f)
                val w2 = 0.5f + 0.5f * sin(nx * 17.0f - ny * 11.3f)
                if (sideOutflowOnly) {
                    val leftBand = if (nx in 0.06f..0.22f) 1f - abs(nx - 0.16f) / 0.10f else 0f
                    val rightBand = if (nx in 0.78f..0.94f) 1f - abs(nx - 0.84f) / 0.10f else 0f
                    val vertFade = (1f - abs(ny * 2f - 1f) * 0.35f).coerceIn(0.2f, 1f)
                    val band = max(leftBand, rightBand).coerceIn(0f, 1f) * vertFade
                    val d = band * (0.40f + w1 * 0.25f + w2 * 0.15f)
                    val idx = row + x
                    primaryField[idx] = d
                    secondaryField[idx] = d * 0.35f
                    if (nx < 0.24f) velX[idx] = -6.5f * band else if (nx > 0.76f) velX[idx] = 6.5f * band
                } else {
                    val edgeFade = (1f - abs(nx * 2f - 1f) * 0.45f).coerceIn(0.25f, 1f)
                    val d = (0.34f + w1 * 0.24f + w2 * 0.14f) * edgeFade
                    primaryField[row + x] = d
                    secondaryField[row + x] = d * 0.45f
                }
            }
        }
    }

    fun triggerKick(
        mode: FluidSolverMode,
        strength: Float,
        intensity: Float = 1.0f,
        sideOutflowOnly: Boolean = false
    ) {
        val s = (strength * intensity).coerceIn(0f, 2.5f)
        if (s <= 0.01f) return
        if (mode == FluidSolverMode.FIRE) {
            // Burst of deep red fuel along the bottom emitter band
            val bandTop = (height * 0.20f).toInt().coerceIn(4, height - 1)
            for (y in 1..bandTop) {
                val falloff = 1f - y.toFloat() / bandTop
                val row = y * width
                for (x in 2 until width - 2) {
                    val nx = x / (width - 1f)
                    val plume = 0.55f + 0.45f * sin(nx * 14f + simTimeSec * 9f)
                    val idx = row + x
                    primaryField[idx] = min(2.4f, primaryField[idx] + s * falloff * plume * 1.15f)
                    secondaryField[idx] = min(2.4f, secondaryField[idx] + s * falloff * plume * 0.95f)
                    auxFieldA[idx] = min(1.5f, auxFieldA[idx] + s * falloff * 1.10f)
                    velY[idx] += s * falloff * 18f * plume
                }
            }
        } else if (sideOutflowOnly) {
            // Side-only Smoke Kick: puffs outward from left and right artwork edges
            val cy = height * 0.50f
            val leftCx = width * 0.18f
            val rightCx = width * 0.82f
            val rad = width * 0.20f
            val radSq = rad * rad
            for (y in 1 until height - 1) {
                val dy = y - cy
                val row = y * width
                for (x in 1 until width - 1) {
                    val isLeft = x < width / 2
                    val dx = x - (if (isLeft) leftCx else rightCx)
                    val d2 = dx * dx + dy * dy * 0.35f
                    if (d2 < radSq) {
                        val d = sqrt(d2).coerceAtLeast(1f)
                        val env = 1f - d / rad
                        val idx = row + x
                        primaryField[idx] = min(2.0f, primaryField[idx] + env * s * 0.45f)
                        secondaryField[idx] = min(1.8f, secondaryField[idx] + env * s * 0.25f)
                        velX[idx] += (if (isLeft) -1f else 1f) * env * s * 30f
                        velY[idx] += (dy / rad) * env * s * 10f
                    }
                }
            }
        } else {
            // Smoke Kick: central billowing puff outward
            val cx = width * 0.5f
            val cy = height * 0.42f
            val rad = width * 0.36f
            val radSq = rad * rad
            for (y in 1 until height - 1) {
                val dy = y - cy
                val row = y * width
                for (x in 1 until width - 1) {
                    val dx = x - cx
                    val d2 = dx * dx + dy * dy
                    if (d2 < radSq) {
                        val d = sqrt(d2).coerceAtLeast(1f)
                        val env = (1f - d / rad)
                        val idx = row + x
                        primaryField[idx] = min(2.0f, primaryField[idx] + env * s * 0.42f)
                        secondaryField[idx] = min(1.8f, secondaryField[idx] + env * s * 0.30f)
                        velX[idx] += (dx / d) * env * s * 28f
                        velY[idx] += ((dy / d) * 0.7f + 0.65f) * env * s * 28f
                    }
                }
            }
        }
    }

    fun triggerSnare(
        mode: FluidSolverMode,
        strength: Float,
        intensity: Float = 1.0f,
        sideOutflowOnly: Boolean = false
    ) {
        val s = (strength * intensity).coerceIn(0f, 2.5f)
        if (s <= 0.01f) return
        if (mode == FluidSolverMode.FIRE) {
            // Snare turns flames vivid blue and excites lateral curl
            val bandTop = (height * 0.62f).toInt().coerceIn(8, height - 1)
            for (y in 1..bandTop) {
                val falloff = 1f - (y.toFloat() / bandTop) * 0.55f
                val row = y * width
                for (x in 1 until width - 1) {
                    val idx = row + x
                    auxFieldB[idx] = min(1.8f, auxFieldB[idx] + s * falloff * 1.25f)
                    secondaryField[idx] = min(2.5f, secondaryField[idx] + s * falloff * 0.45f)
                    val wave = sin((x / width.toFloat()) * 16f + simTimeSec * 12f)
                    velX[idx] += wave * s * 10f
                }
            }
        } else if (sideOutflowOnly) {
            val cy = height * 0.50f
            val leftCx = width * 0.14f
            val rightCx = width * 0.86f
            val rad = width * 0.22f
            for (y in 1 until height - 1) {
                val dy = y - cy
                val row = y * width
                for (x in 1 until width - 1) {
                    val isLeft = x < width / 2
                    val dx = x - (if (isLeft) leftCx else rightCx)
                    val d = sqrt(dx * dx + dy * dy * 0.45f).coerceAtLeast(1f)
                    if (d < rad) {
                        val env = 1f - d / rad
                        val idx = row + x
                        velX[idx] += (-dy / d) * env * s * 24f + (if (isLeft) -1f else 1f) * env * s * 14f
                        velY[idx] += (dx / d) * env * s * 24f
                        auxFieldA[idx] = min(1.4f, auxFieldA[idx] + env * s * 0.45f)
                    }
                }
            }
        } else {
            // Smoke Snare: counter-rotating swirl vortex
            val cx = width * 0.5f
            val cy = height * 0.52f
            val rad = width * 0.45f
            for (y in 1 until height - 1) {
                val dy = y - cy
                val row = y * width
                for (x in 1 until width - 1) {
                    val dx = x - cx
                    val d = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                    if (d < rad) {
                        val env = (1f - d / rad)
                        val idx = row + x
                        velX[idx] += (-dy / d) * env * s * 36f
                        velY[idx] += (dx / d) * env * s * 36f
                        auxFieldA[idx] = min(1.4f, auxFieldA[idx] + env * s * 0.45f)
                    }
                }
            }
        }
    }

    fun triggerHatWisp(mode: FluidSolverMode, strength: Float) {
        if (mode != FluidSolverMode.SMOKE) return
        val s = strength.coerceIn(0f, 1.5f)
        if (s <= 0.05f) return
        for (y in 2 until height - 2 step 2) {
            val row = y * width
            for (x in 2 until width - 2 step 2) {
                val idx = row + x
                if (primaryField[idx] > 0.14f) {
                    auxFieldA[idx] = min(1.4f, auxFieldA[idx] + 0.35f * s)
                }
            }
        }
    }

    fun step(dtSec: Float, params: FireSmokeParams) {
        if (params.mode != activeMode || params.sideOutflowOnly != activeSideOutflow) {
            clear()
            activeMode = params.mode
            activeSideOutflow = params.sideOutflowOnly
            if (activeMode == FluidSolverMode.SMOKE) {
                seedInitialSmoke(params.sideOutflowOnly)
            }
        }

        val dt = dtSec.coerceIn(0.005f, 0.03f)
        simTimeSec += dt

        val amount = params.amount.coerceIn(0.15f, 1.5f)
        val weight = params.weight.coerceIn(0.2f, 2.5f)
        val thickness = params.thickness.coerceIn(0.2f, 2.0f)
        val refill = params.refillSpeed.coerceIn(0f, 3.0f)

        // Calibrated gravity direction in grid coordinates (gx right, gy down => up is -gy)
        val buoyDirX = -params.gravityX
        val buoyDirY = -params.gravityY

        if (params.mode == FluidSolverMode.FIRE) {
            injectFireSources(dt, amount, refill, params.intensity)
            applyBuoyancy(
                buoyDirX = buoyDirX,
                buoyDirY = buoyDirY,
                buoyancyStrength = 44f * weight,
                tiltDriftX = params.gravityX * 26f * weight,
                tiltDriftY = params.gravityY * 14f * weight,
                dt = dt
            )
            applyVorticityConfinement(strength = (8.5f / thickness.coerceAtLeast(0.45f)).coerceIn(3.5f, 16f), dt = dt)
        } else {
            if (params.sideOutflowOnly) {
                injectSideSmokeSources(dt, amount, refill)
            } else {
                injectSmokeSources(dt, amount, refill)
            }
            applySmokeTiltAndSwipeForces(
                tiltVelX = params.tiltVelX,
                tiltVelY = params.tiltVelY,
                gx = params.gravityX,
                gy = params.gravityY,
                weight = weight,
                dt = dt
            )
            applyBuoyancy(
                buoyDirX = buoyDirX,
                buoyDirY = buoyDirY,
                buoyancyStrength = 18f * weight,
                tiltDriftX = params.gravityX * 20f * weight,
                tiltDriftY = params.gravityY * 10f * weight,
                dt = dt
            )
            applyVorticityConfinement(strength = (5.2f / thickness.coerceAtLeast(0.45f)).coerceIn(2.0f, 11f), dt = dt)
        }

        // Viscous damping controlled by thickness
        val velDamp = (1f - (0.012f * thickness)).coerceIn(0.92f, 0.996f)
        for (i in 0 until size) {
            velX[i] *= velDamp
            velY[i] *= velDamp
        }

        // Pressure projection (keeps velocity field divergence-free so smoke & fire swirl organically)
        projectVelocity(iterations = 10)

        // Semi-Lagrangian velocity self-advection
        advectVelocities(dt)
        projectVelocity(iterations = 8)

        // Scalar advection + natural cooling / dissipation
        val primaryDecay = if (params.mode == FluidSolverMode.FIRE) {
            (1f - dt * (1.28f + 0.35f / amount.coerceAtLeast(0.3f))).coerceIn(0.84f, 0.99f)
        } else {
            // Smoke fades slowly
            (1f - dt * 0.24f).coerceIn(0.965f, 0.999f)
        }
        val secondaryDecay = if (params.mode == FluidSolverMode.FIRE) {
            (1f - dt * 1.42f).coerceIn(0.82f, 0.985f)
        } else {
            (1f - dt * 0.65f).coerceIn(0.92f, 0.995f)
        }
        val auxADecay = (1f - dt * 2.1f).coerceIn(0.75f, 0.98f)
        val auxBDecay = (1f - dt * 2.2f).coerceIn(0.75f, 0.98f)

        advectScalar(primaryField, primaryField0, dt, primaryDecay)
        swapPrimary()
        advectScalar(secondaryField, secondaryField0, dt, secondaryDecay)
        swapSecondary()
        advectScalar(auxFieldA, auxFieldA0, dt, auxADecay)
        swapAuxA()
        advectScalar(auxFieldB, auxFieldB0, dt, auxBDecay)
        swapAuxB()

        if (params.mode == FluidSolverMode.SMOKE && params.sideOutflowOnly) {
            maskInteriorCenterForSideOutflow()
        }
    }

    private fun maskInteriorCenterForSideOutflow() {
        // Keep interior artwork center clean while left/right edges release wisps outward to the sides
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

    private fun injectFireSources(dt: Float, amount: Float, refill: Float, intensity: Float) {
        val emission = (0.55f + amount * 0.65f) * (0.35f + refill * 0.65f) * intensity.coerceIn(0.6f, 1.5f)
        val emitterRows = (height * 0.045f).toInt().coerceIn(3, 12)
        for (y in 1..emitterRows) {
            val rowFade = 1f - (y - 1f) / emitterRows
            val row = y * width
            for (x in 2 until width - 2) {
                val nx = x / (width - 1f)
                val edgeTaper = (1f - abs(nx * 2f - 1f)).coerceIn(0f, 1f)
                val flicker = 0.55f +
                    0.28f * sin(nx * 19f + simTimeSec * 8.5f) +
                    0.17f * sin(nx * 41f - simTimeSec * 14.2f)
                val inject = emission * rowFade * edgeTaper * flicker * dt * 8.5f
                val idx = row + x
                primaryField[idx] = min(2.2f, primaryField[idx] + inject)
                secondaryField[idx] = min(2.2f, secondaryField[idx] + inject * 1.05f)
                velY[idx] += (16f + 18f * flicker) * emission * dt * rowFade
                velX[idx] += sin(nx * 13f + simTimeSec * 5.4f) * 6.5f * dt
            }
        }
    }

    private fun injectSmokeSources(dt: Float, amount: Float, refill: Float) {
        if (refill <= 0.005f) return
        val emitStrength = amount * refill * dt * 2.2f
        val emitterRows = (height * 0.06f).toInt().coerceIn(4, 14)
        for (y in 1..emitterRows) {
            val rowFade = 1f - (y - 1f) / emitterRows
            val row = y * width
            for (x in 3 until width - 3) {
                val nx = x / (width - 1f)
                val wave = 0.60f + 0.40f * sin(nx * 11f + simTimeSec * 2.4f)
                val idx = row + x
                val cap = (0.75f * amount).coerceIn(0.25f, 1.35f)
                if (primaryField[idx] < cap) {
                    primaryField[idx] = min(cap, primaryField[idx] + emitStrength * rowFade * wave)
                }
                secondaryField[idx] = min(1.2f, secondaryField[idx] + emitStrength * 0.55f * rowFade * wave)
                velY[idx] += 9.5f * rowFade * wave * dt
            }
        }
    }

    private fun injectSideSmokeSources(dt: Float, amount: Float, refill: Float) {
        val effRefill = max(0.30f, refill)
        val emitStrength = amount * effRefill * dt * 2.5f
        val leftStart = (width * 0.14f).toInt().coerceIn(2, width - 3)
        val leftEnd = (width * 0.22f).toInt().coerceIn(leftStart, width - 3)
        val rightStart = (width * 0.78f).toInt().coerceIn(2, width - 3)
        val rightEnd = (width * 0.86f).toInt().coerceIn(rightStart, width - 3)
        val cap = (0.78f * amount).coerceIn(0.28f, 1.35f)

        for (y in 4 until height - 4) {
            val ny = y / (height - 1f)
            val vertEnv = (1f - abs(ny * 2f - 1f) * 0.30f).coerceIn(0.2f, 1f)
            val wave = 0.60f + 0.40f * sin(ny * 13f + simTimeSec * 2.8f)
            val row = y * width

            for (x in leftStart..leftEnd) {
                val bandFrac = 1f - abs((x / (width - 1f)) - 0.18f) / 0.05f
                val w = bandFrac.coerceIn(0f, 1f) * vertEnv * wave
                val idx = row + x
                if (primaryField[idx] < cap) {
                    primaryField[idx] = min(cap, primaryField[idx] + emitStrength * w)
                }
                secondaryField[idx] = min(1.0f, secondaryField[idx] + emitStrength * 0.38f * w)
                velX[idx] -= 15.5f * w * dt
                velY[idx] += sin(ny * 9f + simTimeSec * 3.1f) * 4.5f * dt
            }

            for (x in rightStart..rightEnd) {
                val bandFrac = 1f - abs((x / (width - 1f)) - 0.82f) / 0.05f
                val w = bandFrac.coerceIn(0f, 1f) * vertEnv * wave
                val idx = row + x
                if (primaryField[idx] < cap) {
                    primaryField[idx] = min(cap, primaryField[idx] + emitStrength * w)
                }
                secondaryField[idx] = min(1.0f, secondaryField[idx] + emitStrength * 0.38f * w)
                velX[idx] += 15.5f * w * dt
                velY[idx] += sin(ny * 9f - simTimeSec * 3.1f) * 4.5f * dt
            }
        }
    }

    private fun applySmokeTiltAndSwipeForces(
        tiltVelX: Float,
        tiltVelY: Float,
        gx: Float,
        gy: Float,
        weight: Float,
        dt: Float
    ) {
        val speed = sqrt(tiltVelX * tiltVelX + tiltVelY * tiltVelY)
        val swipePushX = tiltVelX * 42f
        val swipePushY = -tiltVelY * 42f

        for (y in 1 until height - 1) {
            val ny = y / (height - 1f) * 2f - 1f
            val row = y * width
            for (x in 1 until width - 1) {
                val nx = x / (width - 1f) * 2f - 1f
                val idx = row + x
                // Ambient tilt drift + push aside when swiping or quickly tilting the phone
                velX[idx] += (gx * 16f * weight + swipePushX) * dt
                velY[idx] += (gy * 12f * weight + swipePushY) * dt
                if (speed > 0.35f) {
                    val radialDist = sqrt(nx * nx + ny * ny).coerceAtLeast(0.08f)
                    val pushFactor = min(1.8f, (speed - 0.35f) * 1.15f)
                    velX[idx] += (nx / radialDist) * pushFactor * 22f * dt
                    velY[idx] += (ny / radialDist) * pushFactor * 22f * dt
                }
            }
        }
    }

    private fun applyBuoyancy(
        buoyDirX: Float,
        buoyDirY: Float,
        buoyancyStrength: Float,
        tiltDriftX: Float,
        tiltDriftY: Float,
        dt: Float
    ) {
        // Normalize buoyancy vector while keeping upright upward (+Y) lift dominant even when level
        val bx = buoyDirX * 0.85f
        val by = (0.72f + buoyDirY * 0.65f).coerceIn(0.15f, 1.45f)
        for (i in 0 until size) {
            val lift = secondaryField[i].coerceIn(0f, 2f)
            if (lift > 0.002f) {
                velX[i] += (bx * lift * buoyancyStrength + tiltDriftX * lift) * dt
                velY[i] += (by * lift * buoyancyStrength + tiltDriftY * lift) * dt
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

    private fun projectVelocity(iterations: Int) {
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
        enforceBoundaryConditions()
    }

    private fun advectVelocities(dt: Float) {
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
        enforceBoundaryConditions()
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

    private fun enforceBoundaryConditions() {
        for (x in 0 until width) {
            velX[x] = 0f
            velY[x] = 0f
            val topIdx = (height - 1) * width + x
            velX[topIdx] = velX[topIdx - width] * 0.5f
            velY[topIdx] = max(0f, velY[topIdx - width])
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
