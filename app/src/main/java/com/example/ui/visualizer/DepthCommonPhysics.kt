package com.example.ui.visualizer

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import com.example.model.AudioAnalysisFrame
import com.example.model.RefillAudioDriver
import kotlin.math.abs
import kotlin.math.sqrt

internal data class CalibratedGravity(
    val gx: Float = 0f,
    val gy: Float = 0f,
    val gz: Float = -1f,
    val tiltX: Float = 0f,
    val tiltY: Float = 0f
)

/**
 * Pure-Kotlin screen-rotation gravity remapper and baseline ("open angle = level") calibrator.
 * Keeps all physics/calibration logic Android-unit-testable without hardware sensors.
 */
internal object GravityCalibrationMath {

    /**
     * Converts raw Android sensor readings (where stationary upward reaction is +9.81)
     * into screen-aligned downward gravity direction:
     * +X = screen right edge, +Y = screen top edge, -Z = into the screen.
     */
    fun sensorAccelerationToGravityDown(
        sensorX: Float,
        sensorY: Float,
        sensorZ: Float,
        displayRotation: Int
    ): Triple<Float, Float, Float> {
        val dx = -sensorX
        val dy = -sensorY
        val dz = -sensorZ
        return when (displayRotation) {
            Surface.ROTATION_90 -> Triple(-dy, dx, dz)
            Surface.ROTATION_180 -> Triple(-dx, -dy, dz)
            Surface.ROTATION_270 -> Triple(dy, -dx, dz)
            else -> Triple(dx, dy, dz) // Surface.ROTATION_0
        }
    }

    fun normalizeVector(x: Float, y: Float, z: Float): Triple<Float, Float, Float>? {
        val lenSq = x * x + y * y + z * z
        if (lenSq < 0.01f) return null
        val inv = 1f / sqrt(lenSq)
        return Triple(x * inv, y * inv, z * inv)
    }
}

/**
 * Tracks a captured opening pose as level (0, 0, -1) using shortest-arc quaternion rotation
 * so holding the phone upright, angled in a car mount, or flat on a desk all start level.
 */
internal class GravityCalibrator {
    private var hasBaseline = false
    private var baseX = 0f
    private var baseY = 0f
    private var baseZ = -1f

    private var smoothX = 0f
    private var smoothY = 0f
    private var smoothZ = -1f

    fun recalibrate() {
        hasBaseline = false
        smoothX = 0f
        smoothY = 0f
        smoothZ = -1f
    }

    fun isCalibrated(): Boolean = hasBaseline

    fun updateFromGravityDown(
        downX: Float,
        downY: Float,
        downZ: Float,
        tiltSensitivity: Float = 1.0f,
        smoothAlpha: Float = 0.25f
    ): CalibratedGravity {
        val norm = GravityCalibrationMath.normalizeVector(downX, downY, downZ)
            ?: return currentOutput(tiltSensitivity)

        val ux = norm.first
        val uy = norm.second
        val uz = norm.third

        if (!hasBaseline) {
            baseX = ux
            baseY = uy
            baseZ = uz
            hasBaseline = true
            smoothX = 0f
            smoothY = 0f
            smoothZ = -1f
            return CalibratedGravity(gx = 0f, gy = 0f, gz = -1f, tiltX = 0f, tiltY = 0f)
        }

        // Shortest-arc rotation from captured baseline `base` to level reference `ref = (0, 0, -1)`
        // cross(base, ref) = (-baseY, baseX, 0), dot(base, ref) = -baseZ
        val dot = (-baseZ).coerceIn(-1f, 1f)
        val rotX: Float
        val rotY: Float
        val rotZ: Float

        if (dot < -0.9995f) {
            // Antiparallel edge case (baseline was pointing straight toward viewer +Z): rotate 180 deg about Y
            rotX = -ux
            rotY = uy
            rotZ = -uz
        } else {
            val qxRaw = -baseY
            val qyRaw = baseX
            val qwRaw = 1f + dot
            val qLen = sqrt(qxRaw * qxRaw + qyRaw * qyRaw + qwRaw * qwRaw).coerceAtLeast(1e-5f)
            val qx = qxRaw / qLen
            val qy = qyRaw / qLen
            val qw = qwRaw / qLen

            // Rotate u by q = (qx, qy, 0, qw):
            // t = 2 * cross(q.xyz, u)
            val tx = 2f * (qy * uz)
            val ty = 2f * (-qx * uz)
            val tz = 2f * (qx * uy - qy * ux)
            // u' = u + qw * t + cross(q.xyz, t)
            rotX = ux + qw * tx + (qy * tz)
            rotY = uy + qw * ty + (-qx * tz)
            rotZ = uz + qw * tz + (qx * ty - qy * tx)
        }

        val sens = tiltSensitivity.coerceIn(0.2f, 2.5f)
        val rawScaledX = rotX * sens
        val rawScaledY = rotY * sens
        val rawScaledZ = rotZ
        val scaledNorm = sqrt(rawScaledX * rawScaledX + rawScaledY * rawScaledY + rawScaledZ * rawScaledZ)
            .coerceAtLeast(1e-5f)
        val targetX = (rawScaledX / scaledNorm).coerceIn(-0.98f, 0.98f)
        val targetY = (rawScaledY / scaledNorm).coerceIn(-0.98f, 0.98f)
        val targetZ = (rawScaledZ / scaledNorm).coerceIn(-1f, 0.5f)

        val alpha = smoothAlpha.coerceIn(0.05f, 1.0f)
        smoothX += (targetX - smoothX) * alpha
        smoothY += (targetY - smoothY) * alpha
        smoothZ += (targetZ - smoothZ) * alpha

        return currentOutput(sens)
    }

    fun currentOutput(tiltSensitivity: Float = 1.0f): CalibratedGravity {
        // Camera/lyric parallax tilt angles stay comfortably within [-0.55, 0.55] radians
        val cameraGain = 0.52f
        val tiltX = (smoothX * cameraGain).coerceIn(-0.55f, 0.55f)
        val tiltY = (-smoothY * cameraGain).coerceIn(-0.52f, 0.52f)
        return CalibratedGravity(
            gx = smoothX,
            gy = smoothY,
            gz = smoothZ,
            tiltX = tiltX,
            tiltY = tiltY
        )
    }
}

/**
 * Fixed-timestep physics accumulator decoupled from display FPS (30/60/90 FPS).
 */
internal class FixedTimestepStepper(
    val fixedDtSec: Float = DEFAULT_FIXED_DT,
    private val maxSubStepsPerTick: Int = 3
) {
    private var accumulatorSec = 0f

    fun reset() {
        accumulatorSec = 0f
    }

    fun advance(elapsedSec: Float, onStep: (Float) -> Unit): Int {
        val clamped = elapsedSec.coerceIn(0f, fixedDtSec * maxSubStepsPerTick)
        accumulatorSec += clamped
        var steps = 0
        while (accumulatorSec >= fixedDtSec && steps < maxSubStepsPerTick) {
            onStep(fixedDtSec)
            accumulatorSec -= fixedDtSec
            steps++
        }
        if (steps >= maxSubStepsPerTick && accumulatorSec > fixedDtSec) {
            // Avoid spiral of death on sustained heavy stalls
            accumulatorSec = fixedDtSec * 0.5f
        }
        return steps
    }

    companion object {
        const val DEFAULT_FIXED_DT = 1f / 60f
    }
}

internal fun computeAudioModulatedRefillSpeed(
    baseRefillSpeed: Float,
    driver: RefillAudioDriver,
    bass: Float,
    snare: Float,
    hat: Float
): Float {
    val safeBase = baseRefillSpeed.coerceIn(0f, 2.5f)
    if (safeBase <= 0.001f) return 0f
    return when (driver) {
        RefillAudioDriver.NONE -> safeBase
        RefillAudioDriver.BASS -> safeBase * (0.20f + bass.coerceIn(0f, 1.5f) * 2.25f)
        RefillAudioDriver.HIHAT -> safeBase * (0.16f + hat.coerceIn(0f, 1.5f) * 2.85f)
        RefillAudioDriver.SNARE -> safeBase * (0.16f + snare.coerceIn(0f, 1.5f) * 2.85f)
    }
}

internal fun computeAudioModulatedRefillSpeed(
    baseRefillSpeed: Float,
    driver: RefillAudioDriver,
    frame: AudioAnalysisFrame
): Float = computeAudioModulatedRefillSpeed(
    baseRefillSpeed = baseRefillSpeed,
    driver = driver,
    bass = frame.bass,
    snare = frame.snare,
    hat = frame.hat
)

/**
 * Hardware gravity tracker for Depth Stage:
 * Prefers Sensor.TYPE_GRAVITY, falling back automatically to a low-pass filtered
 * Sensor.TYPE_ACCELEROMETER, adjusted for current Display rotation.
 */
internal class DepthGravitySensorTracker(private val context: Context) : SensorEventListener {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gravitySensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val accelerometerSensor: Sensor? =
        if (gravitySensor == null) sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null

    private val isLowPassFallback = gravitySensor == null && accelerometerSensor != null
    private var hasAccelFilter = false
    private var accelLpX = 0f
    private var accelLpY = 0f
    private var accelLpZ = 0f

    private var lastDisplayRotation = -1
    private var lastAppliedNonce = -1
    private var registered = false

    private val calibratorLock = Any()
    private val calibrator = GravityCalibrator()

    @Volatile
    var tiltSensitivity: Float = 1.0f

    @Volatile
    var latestGravity: CalibratedGravity = CalibratedGravity()
        private set

    fun start(resetBaseline: Boolean = false) {
        val mgr = sensorManager ?: return
        val sensor = gravitySensor ?: accelerometerSensor ?: return
        if (resetBaseline) {
            recalibrate()
        }
        if (registered) return
        hasAccelFilter = false
        lastDisplayRotation = readDisplayRotation()
        if (resetBaseline) {
            synchronized(calibratorLock) {
                calibrator.recalibrate()
            }
        }
        registered = runCatching {
            mgr.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }.getOrDefault(false)
    }

    fun stop() {
        if (!registered) return
        runCatching { sensorManager?.unregisterListener(this) }
        registered = false
    }

    fun recalibrate() {
        synchronized(calibratorLock) {
            calibrator.recalibrate()
            latestGravity = CalibratedGravity()
        }
    }

    fun syncRecalibrateNonce(nonce: Int) {
        if (nonce != lastAppliedNonce) {
            lastAppliedNonce = nonce
            recalibrate()
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val values = event.values
        if (values.size < 3) return

        val ax: Float
        val ay: Float
        val az: Float
        if (isLowPassFallback) {
            if (!hasAccelFilter) {
                accelLpX = values[0]
                accelLpY = values[1]
                accelLpZ = values[2]
                hasAccelFilter = true
            } else {
                val lpAlpha = 0.16f
                accelLpX += (values[0] - accelLpX) * lpAlpha
                accelLpY += (values[1] - accelLpY) * lpAlpha
                accelLpZ += (values[2] - accelLpZ) * lpAlpha
            }
            ax = accelLpX
            ay = accelLpY
            az = accelLpZ
        } else {
            ax = values[0]
            ay = values[1]
            az = values[2]
        }

        val rotation = readDisplayRotation()
        val (downX, downY, downZ) = GravityCalibrationMath.sensorAccelerationToGravityDown(
            sensorX = ax,
            sensorY = ay,
            sensorZ = az,
            displayRotation = rotation
        )

        synchronized(calibratorLock) {
            if (lastDisplayRotation != -1 && lastDisplayRotation != rotation) {
                calibrator.recalibrate()
            }
            lastDisplayRotation = rotation
            latestGravity = calibrator.updateFromGravityDown(
                downX = downX,
                downY = downY,
                downZ = downZ,
                tiltSensitivity = tiltSensitivity,
                smoothAlpha = if (abs(downX) + abs(downY) > 0.1f) 0.28f else 0.22f
            )
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @Suppress("DEPRECATION")
    private fun readDisplayRotation(): Int {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display.rotation
            } else {
                val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
            }
        }.getOrDefault(Surface.ROTATION_0)
    }
}
