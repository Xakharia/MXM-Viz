package com.example.ui.visualizer

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import com.example.model.AudioAnalysisFrame
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

internal fun DrawScope.drawPsychedelicPlasma(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float,
    bass: Float
) {
    val blobs = 6
    val maxR = min(size.width, size.height) * 0.45f
    for (i in 0 until blobs) {
        val a = phase * (0.6f + i * 0.15f) + i * 1.1f
        val cx = size.width * 0.5f + cos(a) * size.width * 0.22f
        val cy = size.height * 0.5f + sin(a * 1.3f) * size.height * 0.22f
        val mag = spec[(i * 9) % spec.size] * intensity
        val r = maxR * (0.45f + mag * 0.5f + bass * 0.25f)
        val c = when (i % 3) {
            0 -> palette.primary
            1 -> palette.secondary
            else -> palette.tertiary
        }
        drawCircle(
            brush = Brush.radialGradient(
                listOf(c.copy(alpha = 0.55f), Color.Transparent),
                center = Offset(cx, cy),
                radius = r
            ),
            radius = r,
            center = Offset(cx, cy)
        )
    }
}

internal fun DrawScope.drawWinampPeak(
    spec: FloatArray,
    peaks: FloatArray,
    palette: VisualizerPalette,
    intensity: Float
) {
    val cols = 24
    val segs = 16
    val gapX = size.width * 0.01f
    val colW = (size.width - gapX * (cols + 1)) / cols
    val gapY = 3f
    val totalH = size.height * 0.86f
    val segH = (totalH - gapY * segs) / segs
    val baseY = size.height * 0.93f
    val pillRadius = CornerRadius(min(colW, segH) * 0.42f, min(colW, segH) * 0.42f)

    for (c in 0 until cols) {
        val bin = (c * spec.size) / cols
        val level = ((spec[bin] * intensity).coerceIn(0f, 1f) * segs).toInt()
        val peakSeg = ((peaks[bin].coerceIn(0f, 1f)) * (segs - 1)).toInt()
        val x = gapX + c * (colW + gapX)
        for (s in 0 until segs) {
            val y = baseY - (s + 1) * (segH + gapY)
            val segColor = when {
                s >= 13 -> Color(0xFFFF3D00)
                s >= 9 -> Color(0xFFFFC400)
                else -> Color(0xFF00E676)
            }
            val active = s < level || s == peakSeg
            drawRoundRect(
                color = if (active) segColor else segColor.copy(alpha = 0.1f),
                topLeft = Offset(x, y),
                size = Size(colW, segH),
                cornerRadius = pillRadius
            )
        }
    }
}

internal fun DrawScope.drawCrtPhosphor(
    waveform: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val scale = min(size.width, size.height) * 0.42f * intensity
    val path = Path()
    val half = waveform.size / 2
    var prevPx = center.x
    var prevPy = center.y
    for (i in 0 until half) {
        val xSample = waveform[i]
        val ySample = waveform[i + half]
        val rotX = xSample * cos(phase * 0.4f) - ySample * sin(phase * 0.4f)
        val rotY = xSample * sin(phase * 0.4f) + ySample * cos(phase * 0.4f)
        val px = center.x + rotX * scale
        val py = center.y + rotY * scale
        if (i == 0) {
            path.moveTo(px, py)
        } else {
            path.quadraticTo(prevPx, prevPy, (prevPx + px) * 0.5f, (prevPy + py) * 0.5f)
        }
        prevPx = px
        prevPy = py
    }
    path.lineTo(prevPx, prevPy)
    drawPath(
        path,
        color = Color(0xFF00FF66).copy(alpha = 0.36f),
        style = Stroke(width = 9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path,
        color = Color(0xFFB9F6CA),
        style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    // Soft scanline vignette
    var y = 0f
    while (y < size.height) {
        drawLine(Color.Black.copy(alpha = 0.14f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f)
        y += 8f
    }
}

internal fun DrawScope.drawPixelMatrix(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float
) {
    val cols = 16
    val rows = 12
    val cellW = size.width / cols
    val cellH = size.height / rows
    val radius = min(cellW, cellH) * 0.34f
    for (c in 0 until cols) {
        val mag = (spec[(c * spec.size) / cols] * intensity).coerceIn(0f, 1f)
        val litRows = (mag * rows).toInt()
        for (r in 0 until rows) {
            val rowFromBottom = rows - 1 - r
            val lit = rowFromBottom < litRows
            val cx = (c + 0.5f) * cellW
            val cy = (r + 0.5f) * cellH
            val dotCenter = Offset(cx, cy)
            val color = lerp(palette.primary, palette.secondary, rowFromBottom / rows.toFloat())
            if (lit) {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(palette.highlight.copy(alpha = 0.92f), color.copy(alpha = 0.72f), Color.Transparent),
                        center = dotCenter,
                        radius = radius * 1.35f
                    ),
                    radius = radius * 1.35f,
                    center = dotCenter
                )
            } else {
                drawCircle(
                    color = color.copy(alpha = 0.08f),
                    radius = radius,
                    center = dotCenter
                )
            }
        }
    }
}

internal fun DrawScope.drawAutoMinimal(
    frame: AudioAnalysisFrame,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float
) {
    val midY = size.height * 0.55f
    val maxAmp = size.height * 0.25f * intensity
    val path = Path()
    var prevX = 0f
    var prevY = midY
    for (i in 0..48) {
        val t = i / 48f
        val x = t * size.width
        val env = sin(t * PI.toFloat())
        val specVal = frame.spectrum[(t * 63).toInt().coerceIn(0, 63)]
        val y = midY - specVal * maxAmp * env
        if (i == 0) {
            path.moveTo(x, y)
        } else {
            path.quadraticTo(prevX, prevY, (prevX + x) * 0.5f, (prevY + y) * 0.5f)
        }
        prevX = x
        prevY = y
    }
    path.lineTo(prevX, prevY)
    drawPath(
        path,
        brush = Brush.horizontalGradient(listOf(palette.primary, palette.highlight, palette.secondary)),
        style = Stroke(width = 5.5f + frame.beatIntensity * 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    val orbCenter = Offset(size.width * 0.5f, midY)
    val orbR = min(size.width, size.height) * (0.18f + frame.beatIntensity * 0.06f)
    drawCircle(
        brush = Brush.radialGradient(
            listOf(palette.primary.copy(alpha = 0.28f + frame.bass * 0.35f), Color.Transparent),
            center = orbCenter,
            radius = orbR
        ),
        radius = orbR,
        center = orbCenter
    )
}

internal class StereoMeterBallistics {
    var leftLed: Float = 0f
        private set
    var rightLed: Float = 0f
        private set
    var leftPeakHold: Float = 0f
        private set
    var rightPeakHold: Float = 0f
        private set
    private var leftHoldTimerSec: Float = 0f
    private var rightHoldTimerSec: Float = 0f
    var leftPeakDbSmooth: Float = -60f
        private set
    var rightPeakDbSmooth: Float = -60f
        private set

    var leftNeedle: Float = 0f
        private set
    var rightNeedle: Float = 0f
        private set
    var leftTrailNeedle: Float = 0f
        private set
    var rightTrailNeedle: Float = 0f
        private set
    private var leftVel: Float = 0f
    private var rightVel: Float = 0f
    var leftMaxLed: Float = 0f
        private set
    var rightMaxLed: Float = 0f
        private set
    var leftRmsDbSmooth: Float = -60f
        private set
    var rightRmsDbSmooth: Float = -60f
        private set

    private var lastStepNs: Long = 0L
    private var lastPeakLevels: StereoLevels? = null
    private var lastRmsLevels: StereoLevels? = null

    fun reset() {
        leftLed = 0f
        rightLed = 0f
        leftPeakHold = 0f
        rightPeakHold = 0f
        leftHoldTimerSec = 0f
        rightHoldTimerSec = 0f
        leftPeakDbSmooth = -60f
        rightPeakDbSmooth = -60f
        leftNeedle = 0f
        rightNeedle = 0f
        leftTrailNeedle = 0f
        rightTrailNeedle = 0f
        leftVel = 0f
        rightVel = 0f
        leftMaxLed = 0f
        rightMaxLed = 0f
        leftRmsDbSmooth = -60f
        rightRmsDbSmooth = -60f
        lastStepNs = 0L
        lastPeakLevels = null
        lastRmsLevels = null
    }

    /**
     * Computes true frame dt if caller does not supply one, and guards against
     * double-stepping when glow + foreground passes render within the same frame (<2ms).
     */
    fun resolveCanvasDtSec(nowNs: Long): Float? {
        if (lastStepNs == 0L) {
            lastStepNs = nowNs
            return 1f / 60f
        }
        val deltaNs = nowNs - lastStepNs
        if (deltaNs in 0L until 2_000_000L) {
            return null
        }
        lastStepNs = nowNs
        return (deltaNs / 1_000_000_000f).coerceIn(0.002f, 0.08f)
    }

    fun stepPeak(
        frame: AudioAnalysisFrame,
        intensity: Float,
        dtSec: Float,
        advanceState: Boolean = true
    ): StereoLevels {
        if (!advanceState) {
            lastPeakLevels?.let { return it }
        }
        val scale = intensity.coerceIn(0.3f, 2.15f)
        val isUnity = kotlin.math.abs(scale - 1.0f) < 0.02f

        val leftRaw = if (isUnity) frame.leftLevel.coerceIn(0f, 1f) else (frame.leftLevel * scale).coerceIn(0f, 1f)
        val rightRaw = if (isUnity) frame.rightLevel.coerceIn(0f, 1f) else (frame.rightLevel * scale).coerceIn(0f, 1f)
        val leftDbRaw = when {
            frame.leftDb <= -59.5f -> -60f
            isUnity -> frame.leftDb
            else -> (leftRaw * 48f - 48f).coerceIn(-60f, 0f)
        }
        val rightDbRaw = when {
            frame.rightDb <= -59.5f -> -60f
            isUnity -> frame.rightDb
            else -> (rightRaw * 48f - 48f).coerceIn(-60f, 0f)
        }

        // Crisp hardware LED response: instant attack and very quick turn-off when volume drops
        val dt = dtSec.coerceIn(0.001f, 0.08f)
        val atk = 1f - kotlin.math.exp(-36f * dt)
        val rel = 1f - kotlin.math.exp(-36f * dt)
        val dbAlpha = 1f - kotlin.math.exp(-22f * dt)

        leftLed = (leftLed + (leftRaw - leftLed) * (if (leftRaw >= leftLed) atk else rel)).coerceIn(0f, 1f)
        rightLed = (rightLed + (rightRaw - rightLed) * (if (rightRaw >= rightLed) atk else rel)).coerceIn(0f, 1f)
        if (leftRaw < leftLed && leftLed < 0.015f) leftLed = 0f
        if (rightRaw < rightLed && rightLed < 0.015f) rightLed = 0f

        if (leftRaw >= leftPeakHold) {
            leftPeakHold = leftRaw
            leftHoldTimerSec = 0.09f
        } else if (leftHoldTimerSec > 0f) {
            leftHoldTimerSec = (leftHoldTimerSec - dt).coerceAtLeast(0f)
        } else {
            leftPeakHold = (leftPeakHold - 1.75f * dt).coerceAtLeast(leftLed).coerceIn(0f, 1f)
        }

        if (rightRaw >= rightPeakHold) {
            rightPeakHold = rightRaw
            rightHoldTimerSec = 0.09f
        } else if (rightHoldTimerSec > 0f) {
            rightHoldTimerSec = (rightHoldTimerSec - dt).coerceAtLeast(0f)
        } else {
            rightPeakHold = (rightPeakHold - 1.75f * dt).coerceAtLeast(rightLed).coerceIn(0f, 1f)
        }

        leftPeakDbSmooth = (leftPeakDbSmooth + (leftDbRaw - leftPeakDbSmooth) * dbAlpha).coerceIn(-60f, 0f)
        rightPeakDbSmooth = (rightPeakDbSmooth + (rightDbRaw - rightPeakDbSmooth) * dbAlpha).coerceIn(-60f, 0f)

        return StereoLevels(
            left = leftLed,
            right = rightLed,
            leftPeak = leftPeakHold,
            rightPeak = rightPeakHold,
            leftNeedle = leftLed,
            rightNeedle = rightLed,
            leftTrailNeedle = leftLed,
            rightTrailNeedle = rightLed,
            leftDb = leftPeakDbSmooth,
            rightDb = rightPeakDbSmooth,
            isTrueStereo = frame.isTrueStereo,
            leftMaxLed = if (leftRaw >= 0.95f || leftLed >= 0.95f) 1f else 0f,
            rightMaxLed = if (rightRaw >= 0.95f || rightLed >= 0.95f) 1f else 0f
        ).also { lastPeakLevels = it }
    }

    fun stepRms(
        frame: AudioAnalysisFrame,
        intensity: Float,
        dtSec: Float,
        advanceState: Boolean = true
    ): StereoLevels {
        if (!advanceState) {
            lastRmsLevels?.let { return it }
        }
        val scale = intensity.coerceIn(0.3f, 2.15f)
        val isUnity = kotlin.math.abs(scale - 1.0f) < 0.02f

        val leftRaw = if (isUnity) frame.leftRmsLevel.coerceIn(0f, 1f) else (frame.leftRmsLevel * scale).coerceIn(0f, 1f)
        val rightRaw = if (isUnity) frame.rightRmsLevel.coerceIn(0f, 1f) else (frame.rightRmsLevel * scale).coerceIn(0f, 1f)
        val leftDbRaw = when {
            frame.leftRmsDb <= -59.5f -> -60f
            isUnity -> frame.leftRmsDb
            else -> (leftRaw * 48f - 48f).coerceIn(-60f, 0f)
        }
        val rightDbRaw = when {
            frame.rightRmsDb <= -59.5f -> -60f
            isUnity -> frame.rightRmsDb
            else -> (rightRaw * 48f - 48f).coerceIn(-60f, 0f)
        }

        // Asymmetric galvanometer ballistics: silky upward swing, strong downward magnetic pull
        val totalDt = dtSec.coerceIn(0.001f, 0.08f)
        val omegaUp = 14.5f
        val zetaUp = 0.92f
        val stiffnessUp = omegaUp * omegaUp
        val dampingUp = 2f * zetaUp * omegaUp

        val omegaDown = 30.0f
        val zetaDown = 0.96f
        val stiffnessDown = omegaDown * omegaDown
        val dampingDown = 2f * zetaDown * omegaDown

        var rem = totalDt
        while (rem > 0f) {
            val h = kotlin.math.min(rem, 0.004f)
            val errL = leftRaw - leftNeedle
            val accelL = if (errL < -0.002f) {
                stiffnessDown * errL - dampingDown * leftVel - 4.5f
            } else {
                stiffnessUp * errL - dampingUp * leftVel
            }
            leftVel += accelL * h
            leftNeedle += leftVel * h
            if (errL < 0f && leftNeedle < leftRaw && leftRaw > 0f) {
                leftNeedle = leftRaw
                if (leftVel < 0f) leftVel *= 0.25f
            }
            if (leftNeedle < 0f) {
                leftNeedle = 0f
                if (leftVel < 0f) leftVel = 0f
            } else if (leftNeedle > 1f) {
                leftNeedle = 1f
                if (leftVel > 0f) leftVel = 0f
            }

            val errR = rightRaw - rightNeedle
            val accelR = if (errR < -0.002f) {
                stiffnessDown * errR - dampingDown * rightVel - 4.5f
            } else {
                stiffnessUp * errR - dampingUp * rightVel
            }
            rightVel += accelR * h
            rightNeedle += rightVel * h
            if (errR < 0f && rightNeedle < rightRaw && rightRaw > 0f) {
                rightNeedle = rightRaw
                if (rightVel < 0f) rightVel *= 0.25f
            }
            if (rightNeedle < 0f) {
                rightNeedle = 0f
                if (rightVel < 0f) rightVel = 0f
            } else if (rightNeedle > 1f) {
                rightNeedle = 1f
                if (rightVel > 0f) rightVel = 0f
            }

            val tRateL = if (errL < 0f) 40f else 24f
            val tRateR = if (errR < 0f) 40f else 24f
            leftTrailNeedle = (leftTrailNeedle + (leftNeedle - leftTrailNeedle) * (1f - kotlin.math.exp(-tRateL * h))).coerceIn(0f, 1f)
            rightTrailNeedle = (rightTrailNeedle + (rightNeedle - rightTrailNeedle) * (1f - kotlin.math.exp(-tRateR * h))).coerceIn(0f, 1f)
            rem -= h
        }

        // Red max-VU indicator illuminates across the high-volume overload zone and turns off very quickly
        val leftAtMax = leftNeedle >= 0.78f || leftRaw >= 0.80f
        val rightAtMax = rightNeedle >= 0.78f || rightRaw >= 0.80f
        val maxOffDecay = kotlin.math.exp(-36f * totalDt)
        leftMaxLed = if (leftAtMax) 1f else (leftMaxLed * maxOffDecay).let { if (it < 0.04f) 0f else it }
        rightMaxLed = if (rightAtMax) 1f else (rightMaxLed * maxOffDecay).let { if (it < 0.04f) 0f else it }

        val dbAlpha = 1f - kotlin.math.exp(-16f * totalDt)
        leftRmsDbSmooth = (leftRmsDbSmooth + (leftDbRaw - leftRmsDbSmooth) * dbAlpha).coerceIn(-60f, 0f)
        rightRmsDbSmooth = (rightRmsDbSmooth + (rightDbRaw - rightRmsDbSmooth) * dbAlpha).coerceIn(-60f, 0f)

        return StereoLevels(
            left = leftNeedle,
            right = rightNeedle,
            leftPeak = leftNeedle,
            rightPeak = rightNeedle,
            leftNeedle = leftNeedle,
            rightNeedle = rightNeedle,
            leftTrailNeedle = leftTrailNeedle,
            rightTrailNeedle = rightTrailNeedle,
            leftDb = leftRmsDbSmooth,
            rightDb = rightRmsDbSmooth,
            isTrueStereo = frame.isTrueStereo,
            leftMaxLed = leftMaxLed,
            rightMaxLed = rightMaxLed
        ).also { lastRmsLevels = it }
    }
}

internal fun updateStereoPeakState(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean,
    dtSec: Float = 1f / 60f,
    ballistics: StereoMeterBallistics? = null
): StereoLevels {
    if (ballistics != null) {
        return ballistics.stepPeak(frame, intensity, dtSec, advanceState = !isGlowPass)
    }
    val scale = intensity.coerceIn(0.3f, 2.15f)
    val isUnity = kotlin.math.abs(scale - 1.0f) < 0.02f

    val leftRaw = if (isUnity) {
        frame.leftLevel.coerceIn(0f, 1f)
    } else {
        (frame.leftLevel * scale).coerceIn(0f, 1f)
    }
    val rightRaw = if (isUnity) {
        frame.rightLevel.coerceIn(0f, 1f)
    } else {
        (frame.rightLevel * scale).coerceIn(0f, 1f)
    }
    val leftDbAdjusted = when {
        frame.leftDb <= -59.5f -> -60f
        isUnity -> frame.leftDb
        else -> (leftRaw * 48f - 48f).coerceIn(-60f, 0f)
    }
    val rightDbAdjusted = when {
        frame.rightDb <= -59.5f -> -60f
        isUnity -> frame.rightDb
        else -> (rightRaw * 48f - 48f).coerceIn(-60f, 0f)
    }

    if (peaks.size < 68) {
        return StereoLevels(
            left = leftRaw,
            right = rightRaw,
            leftPeak = leftRaw,
            rightPeak = rightRaw,
            leftNeedle = leftRaw,
            rightNeedle = rightRaw,
            leftTrailNeedle = leftRaw,
            rightTrailNeedle = rightRaw,
            leftDb = leftDbAdjusted,
            rightDb = rightDbAdjusted,
            isTrueStereo = frame.isTrueStereo
        )
    }

    val dt = dtSec.coerceIn(0.001f, 0.08f)
    if (!isGlowPass) {
        peaks[64] = if (leftRaw >= peaks[64]) leftRaw else (peaks[64] - 1.75f * dt).coerceAtLeast(leftRaw)
        peaks[65] = if (rightRaw >= peaks[65]) rightRaw else (peaks[65] - 1.75f * dt).coerceAtLeast(rightRaw)
        val atk = 1f - kotlin.math.exp(-36f * dt)
        val rel = 1f - kotlin.math.exp(-36f * dt)
        peaks[66] = (peaks[66] + (leftRaw - peaks[66]) * (if (leftRaw >= peaks[66]) atk else rel)).coerceIn(0f, 1f)
        peaks[67] = (peaks[67] + (rightRaw - peaks[67]) * (if (rightRaw >= peaks[67]) atk else rel)).coerceIn(0f, 1f)
    }

    val smoothL = peaks[66].coerceIn(0f, 1f)
    val smoothR = peaks[67].coerceIn(0f, 1f)

    return StereoLevels(
        left = smoothL,
        right = smoothR,
        leftPeak = peaks[64].coerceIn(0f, 1f),
        rightPeak = peaks[65].coerceIn(0f, 1f),
        leftNeedle = smoothL,
        rightNeedle = smoothR,
        leftTrailNeedle = smoothL,
        rightTrailNeedle = smoothR,
        leftDb = leftDbAdjusted,
        rightDb = rightDbAdjusted,
        isTrueStereo = frame.isTrueStereo,
        leftMaxLed = if (leftRaw >= 0.80f || smoothL >= 0.78f) 1f else 0f,
        rightMaxLed = if (rightRaw >= 0.80f || smoothR >= 0.78f) 1f else 0f
    )
}

internal fun updateStereoRmsState(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean,
    dtSec: Float = 1f / 60f,
    ballistics: StereoMeterBallistics? = null
): StereoLevels {
    if (ballistics != null) {
        return ballistics.stepRms(frame, intensity, dtSec, advanceState = !isGlowPass)
    }
    val scale = intensity.coerceIn(0.3f, 2.15f)
    val isUnity = kotlin.math.abs(scale - 1.0f) < 0.02f

    val leftRaw = if (isUnity) {
        frame.leftRmsLevel.coerceIn(0f, 1f)
    } else {
        (frame.leftRmsLevel * scale).coerceIn(0f, 1f)
    }
    val rightRaw = if (isUnity) {
        frame.rightRmsLevel.coerceIn(0f, 1f)
    } else {
        (frame.rightRmsLevel * scale).coerceIn(0f, 1f)
    }
    val leftDbAdjusted = when {
        frame.leftRmsDb <= -59.5f -> -60f
        isUnity -> frame.leftRmsDb
        else -> (leftRaw * 48f - 48f).coerceIn(-60f, 0f)
    }
    val rightDbAdjusted = when {
        frame.rightRmsDb <= -59.5f -> -60f
        isUnity -> frame.rightRmsDb
        else -> (rightRaw * 48f - 48f).coerceIn(-60f, 0f)
    }

    if (peaks.size < 68) {
        return StereoLevels(
            left = leftRaw,
            right = rightRaw,
            leftPeak = leftRaw,
            rightPeak = rightRaw,
            leftNeedle = leftRaw,
            rightNeedle = rightRaw,
            leftTrailNeedle = leftRaw,
            rightTrailNeedle = rightRaw,
            leftDb = leftDbAdjusted,
            rightDb = rightDbAdjusted,
            isTrueStereo = frame.isTrueStereo,
            leftMaxLed = if (leftRaw >= 0.80f) 1f else 0f,
            rightMaxLed = if (rightRaw >= 0.80f) 1f else 0f
        )
    }

    val dt = dtSec.coerceIn(0.001f, 0.08f)
    if (!isGlowPass) {
        // dt-independent asymmetric VU tracking fallback when no persistent ballistics instance is supplied
        val lCoeff = 1f - kotlin.math.exp(-(if (leftRaw >= peaks[66]) 13f else 28f) * dt)
        val rCoeff = 1f - kotlin.math.exp(-(if (rightRaw >= peaks[67]) 13f else 28f) * dt)
        peaks[66] = (peaks[66] + (leftRaw - peaks[66]) * lCoeff).coerceIn(0f, 1f)
        peaks[67] = (peaks[67] + (rightRaw - peaks[67]) * rCoeff).coerceIn(0f, 1f)
    }

    val smoothLeft = peaks[66].coerceIn(0f, 1f)
    val smoothRight = peaks[67].coerceIn(0f, 1f)

    return StereoLevels(
        left = leftRaw,
        right = rightRaw,
        leftPeak = smoothLeft,
        rightPeak = smoothRight,
        leftNeedle = smoothLeft,
        rightNeedle = smoothRight,
        leftTrailNeedle = smoothLeft,
        rightTrailNeedle = smoothRight,
        leftDb = leftDbAdjusted,
        rightDb = rightDbAdjusted,
        isTrueStereo = frame.isTrueStereo,
        leftMaxLed = if (leftRaw >= 0.80f || smoothLeft >= 0.78f) 1f else 0f,
        rightMaxLed = if (rightRaw >= 0.80f || smoothRight >= 0.78f) 1f else 0f
    )
}

internal data class StereoLevels(
    val left: Float,
    val right: Float,
    val leftPeak: Float,
    val rightPeak: Float,
    val leftNeedle: Float,
    val rightNeedle: Float,
    val leftTrailNeedle: Float = leftNeedle,
    val rightTrailNeedle: Float = rightNeedle,
    val leftDb: Float,
    val rightDb: Float,
    val isTrueStereo: Boolean,
    val leftMaxLed: Float = if (leftNeedle >= 0.78f) 1f else 0f,
    val rightMaxLed: Float = if (rightNeedle >= 0.78f) 1f else 0f
)

internal fun formatDbReadout(db: Float): String {
    return if (db <= -59.5f) {
        "-∞ dB"
    } else if (db >= -0.05f) {
        "0.0 dB"
    } else {
        String.format(java.util.Locale.US, "%.1f dB", db)
    }
}

private object StereoLedPaints {
    val modePaint = android.graphics.Paint().apply {
        isAntiAlias = true
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        letterSpacing = 0.06f
    }
    val vertLabelPaint = android.graphics.Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.argb(230, 195, 220, 250)
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    val tickPaint = android.graphics.Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.argb(175, 160, 185, 220)
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = android.graphics.Typeface.MONOSPACE
    }
    val horizLabelPaint = android.graphics.Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.argb(230, 195, 220, 250)
        textAlign = android.graphics.Paint.Align.RIGHT
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    val horizDbPaint = android.graphics.Paint().apply {
        isAntiAlias = true
        textAlign = android.graphics.Paint.Align.LEFT
        typeface = android.graphics.Typeface.MONOSPACE
    }
}

internal fun DrawScope.drawStereoLedVertical(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean,
    glow: Float,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    stereo3dEnabled: Boolean = true,
    dtSec: Float = 1f / 60f,
    ballistics: StereoMeterBallistics? = null
) {
    val stereo = updateStereoPeakState(frame, peaks, intensity, isGlowPass, dtSec, ballistics)
    val segCount = 16
    val redLedStart = segCount - 2 // Top 2 LEDs in red (-6 dB .. 0 dB at 3 dB/LED)

    val minDim = min(size.width, size.height)
    val meterHeight = size.height * 0.66f
    val meterTop = size.height * 0.13f
    val colWidth = (minDim * 0.14f).coerceIn(24f, size.width * 0.22f)
    val colGap = (minDim * 0.12f).coerceIn(28f, size.width * 0.18f)
    val totalWidth = colWidth * 2f + colGap
    val startX = (size.width - totalWidth) / 2f
    val shadowOffset = StereoTiltMath.computeNeedleShadowOffsetPx(
        gravityX = gravityX,
        gravityY = gravityY,
        arcRadiusPx = minDim * 0.45f,
        stereo3dEnabled = stereo3dEnabled
    )

    val segGap = (meterHeight * 0.016f).coerceIn(3f, 8f)
    val segHeight = (meterHeight - segGap * (segCount - 1)) / segCount
    val corner = CornerRadius(4f, 4f)

    val levels = floatArrayOf(stereo.left, stereo.right)
    val peakVals = floatArrayOf(stereo.leftPeak, stereo.rightPeak)
    val dbs = floatArrayOf(stereo.leftDb, stereo.rightDb)
    val labels = arrayOf("L", "R")

    val blueBright = Color(0xFF29B6F6)
    val blueDeep = Color(0xFF0D6EFF)
    val blueOff = Color(0xFF0D2345).copy(alpha = 0.34f)
    val redBright = Color(0xFFFF2A4B)
    val redOff = Color(0xFF470C16).copy(alpha = 0.34f)

    if (!isGlowPass) {
        val modePaint = StereoLedPaints.modePaint
        modePaint.color = if (stereo.isTrueStereo) {
            android.graphics.Color.argb(215, 92, 225, 230)
        } else {
            android.graphics.Color.argb(190, 255, 196, 112)
        }
        modePaint.textSize = (minDim * 0.028f).coerceIn(16f, 24f)
        drawContext.canvas.nativeCanvas.drawText(
            if (stereo.isTrueStereo) "TRUE STEREO L/R • PEAK" else "Stereo • Peak",
            size.width / 2f,
            meterTop - 22f,
            modePaint
        )
    }

    for (ch in 0..1) {
        val x = startX + ch * (colWidth + colGap)
        if (!isGlowPass) {
            if (stereo3dEnabled) {
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.44f),
                    topLeft = Offset(x - 10f + shadowOffset.x, meterTop - 10f + shadowOffset.y),
                    size = Size(colWidth + 20f, meterHeight + 20f),
                    cornerRadius = CornerRadius(16f, 16f)
                )
            }
            drawRoundRect(
                color = Color(0xFF0B0E17).copy(alpha = 0.85f),
                topLeft = Offset(x - 10f, meterTop - 10f),
                size = Size(colWidth + 20f, meterHeight + 20f),
                cornerRadius = CornerRadius(16f, 16f)
            )
            drawRoundRect(
                color = Color(0xFF1F2A44),
                topLeft = Offset(x - 10f, meterTop - 10f),
                size = Size(colWidth + 20f, meterHeight + 20f),
                cornerRadius = CornerRadius(16f, 16f),
                style = Stroke(width = 1.5f)
            )
        }

        val litExact = levels[ch].coerceIn(0f, 1f) * segCount
        val fullLit = kotlin.math.floor(litExact).toInt().coerceIn(0, segCount)
        val rawFrac = (litExact - fullLit).coerceIn(0f, 1f)
        val smoothFrac = rawFrac * rawFrac * (3f - 2f * rawFrac)
        val peakVal = peakVals[ch].coerceIn(0f, 1f)
        val hasPeak = peakVal > 0.01f
        val peakSeg = (peakVal * (segCount - 1)).toInt().coerceIn(0, segCount - 1)
        val peakAlpha = ((peakVal - 0.01f) / 0.05f).coerceIn(0f, 1f)

        for (s in 0 until segCount) {
            val y = meterTop + meterHeight - (s + 1) * segHeight - s * segGap
            val isRedZone = s >= redLedStart
            val fillBright = when {
                s < fullLit -> 1f
                s == fullLit -> smoothFrac
                else -> 0f
            }
            val peakBright = if (hasPeak && s == peakSeg) peakAlpha else 0f
            val ledBright = maxOf(fillBright, peakBright)

            if (isGlowPass && ledBright <= 0.04f) continue

            val activeColor = if (isRedZone) {
                redBright
            } else {
                lerp(blueDeep, blueBright, s / redLedStart.toFloat().coerceAtLeast(1f))
            }
            val offColor = if (isRedZone) redOff else blueOff
            drawTexturedHardwareLedSegment(
                topLeft = Offset(x, y),
                segSize = Size(colWidth, segHeight),
                corner = corner,
                activeColor = activeColor,
                offColor = offColor,
                ledBright = ledBright,
                glow = glow,
                isGlowPass = isGlowPass,
                horizontalMesh = false
            )
        }

        if (!isGlowPass) {
            val labelPaint = StereoLedPaints.vertLabelPaint
            labelPaint.textSize = (minDim * 0.036f).coerceIn(18f, 30f)
            val labelText = "${labels[ch]}  ${formatDbReadout(dbs[ch])}"
            drawContext.canvas.nativeCanvas.drawText(
                labelText,
                x + colWidth / 2f,
                meterTop + meterHeight + labelPaint.textSize + 16f,
                labelPaint
            )
        }
    }

    if (!isGlowPass) {
        val tickPaint = StereoLedPaints.tickPaint
        tickPaint.textSize = (minDim * 0.025f).coerceIn(14f, 22f)
        val tickDbs = intArrayOf(0, -6, -12, -24, -36, -48)
        val centerX = size.width / 2f
        for (tick in tickDbs) {
            val norm = ((tick + 48f) / 48f).coerceIn(0f, 1f)
            val tickY = meterTop + meterHeight - norm * meterHeight + tickPaint.textSize * 0.35f
            drawContext.canvas.nativeCanvas.drawText(
                tick.toString(),
                centerX,
                tickY,
                tickPaint
            )
        }
    }
}

internal fun DrawScope.drawStereoLedHorizontal(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean,
    glow: Float,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    stereo3dEnabled: Boolean = true,
    dtSec: Float = 1f / 60f,
    ballistics: StereoMeterBallistics? = null
) {
    val stereo = updateStereoPeakState(frame, peaks, intensity, isGlowPass, dtSec, ballistics)
    val segCount = 18
    val redLedStart = segCount - 2 // Top (rightmost) 2 LEDs in red

    val minDim = min(size.width, size.height)
    val labelMargin = (minDim * 0.065f).coerceIn(26f, 46f)
    val dbMargin = (minDim * 0.17f).coerceIn(74f, 120f)
    val meterWidth = (size.width * 0.86f - labelMargin - dbMargin).coerceAtLeast(110f)
    val meterLeft = (size.width - meterWidth - dbMargin + labelMargin) / 2f
    val rowHeight = (minDim * 0.125f).coerceIn(22f, size.height * 0.21f)
    val rowGap = (minDim * 0.07f).coerceIn(14f, size.height * 0.14f)
    val totalHeight = rowHeight * 2f + rowGap
    val startY = (size.height - totalHeight) / 2f + minDim * 0.02f
    val shadowOffset = StereoTiltMath.computeNeedleShadowOffsetPx(
        gravityX = gravityX,
        gravityY = gravityY,
        arcRadiusPx = minDim * 0.45f,
        stereo3dEnabled = stereo3dEnabled
    )

    val segGap = (meterWidth * 0.012f).coerceIn(3f, 8f)
    val segWidth = (meterWidth - segGap * (segCount - 1)) / segCount
    val corner = CornerRadius(4f, 4f)

    val levels = floatArrayOf(stereo.left, stereo.right)
    val peakVals = floatArrayOf(stereo.leftPeak, stereo.rightPeak)
    val dbs = floatArrayOf(stereo.leftDb, stereo.rightDb)
    val labels = arrayOf("L", "R")

    val blueBright = Color(0xFF29B6F6)
    val blueDeep = Color(0xFF0D6EFF)
    val blueOff = Color(0xFF0D2345).copy(alpha = 0.34f)
    val redBright = Color(0xFFFF2A4B)
    val redOff = Color(0xFF470C16).copy(alpha = 0.34f)

    if (!isGlowPass) {
        val modePaint = StereoLedPaints.modePaint
        modePaint.color = if (stereo.isTrueStereo) {
            android.graphics.Color.argb(215, 92, 225, 230)
        } else {
            android.graphics.Color.argb(190, 255, 196, 112)
        }
        modePaint.textSize = (minDim * 0.028f).coerceIn(16f, 24f)
        drawContext.canvas.nativeCanvas.drawText(
            if (stereo.isTrueStereo) "TRUE STEREO L/R • PEAK" else "Stereo • Peak",
            size.width / 2f,
            startY - 26f,
            modePaint
        )
    }

    for (ch in 0..1) {
        val y = startY + ch * (rowHeight + rowGap)
        if (!isGlowPass) {
            if (stereo3dEnabled) {
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.44f),
                    topLeft = Offset(meterLeft - 10f + shadowOffset.x, y - 10f + shadowOffset.y),
                    size = Size(meterWidth + 20f, rowHeight + 20f),
                    cornerRadius = CornerRadius(12f, 12f)
                )
            }
            drawRoundRect(
                color = Color(0xFF0B0E17).copy(alpha = 0.85f),
                topLeft = Offset(meterLeft - 10f, y - 10f),
                size = Size(meterWidth + 20f, rowHeight + 20f),
                cornerRadius = CornerRadius(12f, 12f)
            )
            drawRoundRect(
                color = Color(0xFF1F2A44),
                topLeft = Offset(meterLeft - 10f, y - 10f),
                size = Size(meterWidth + 20f, rowHeight + 20f),
                cornerRadius = CornerRadius(12f, 12f),
                style = Stroke(width = 1.5f)
            )
        }

        val litExact = levels[ch].coerceIn(0f, 1f) * segCount
        val fullLit = kotlin.math.floor(litExact).toInt().coerceIn(0, segCount)
        val rawFrac = (litExact - fullLit).coerceIn(0f, 1f)
        val smoothFrac = rawFrac * rawFrac * (3f - 2f * rawFrac)
        val peakVal = peakVals[ch].coerceIn(0f, 1f)
        val hasPeak = peakVal > 0.01f
        val peakSeg = (peakVal * (segCount - 1)).toInt().coerceIn(0, segCount - 1)
        val peakAlpha = ((peakVal - 0.01f) / 0.05f).coerceIn(0f, 1f)

        for (s in 0 until segCount) {
            val x = meterLeft + s * (segWidth + segGap)
            val isRedZone = s >= redLedStart
            val fillBright = when {
                s < fullLit -> 1f
                s == fullLit -> smoothFrac
                else -> 0f
            }
            val peakBright = if (hasPeak && s == peakSeg) peakAlpha else 0f
            val ledBright = maxOf(fillBright, peakBright)

            if (isGlowPass && ledBright <= 0.04f) continue

            val activeColor = if (isRedZone) {
                redBright
            } else {
                lerp(blueDeep, blueBright, s / redLedStart.toFloat().coerceAtLeast(1f))
            }
            val offColor = if (isRedZone) redOff else blueOff
            drawTexturedHardwareLedSegment(
                topLeft = Offset(x, y),
                segSize = Size(segWidth, rowHeight),
                corner = corner,
                activeColor = activeColor,
                offColor = offColor,
                ledBright = ledBright,
                glow = glow,
                isGlowPass = isGlowPass,
                horizontalMesh = true
            )
        }

        if (!isGlowPass) {
            val labelPaint = StereoLedPaints.horizLabelPaint
            labelPaint.textSize = (minDim * 0.042f).coerceIn(20f, 34f)
            drawContext.canvas.nativeCanvas.drawText(
                labels[ch],
                meterLeft - 20f,
                y + rowHeight * 0.65f,
                labelPaint
            )

            val dbPaint = StereoLedPaints.horizDbPaint
            dbPaint.color = if (dbs[ch] >= -6f) {
                android.graphics.Color.argb(240, 255, 82, 102)
            } else {
                android.graphics.Color.argb(230, 195, 220, 250)
            }
            dbPaint.textSize = (minDim * 0.032f).coerceIn(16f, 26f)
            drawContext.canvas.nativeCanvas.drawText(
                formatDbReadout(dbs[ch]),
                meterLeft + meterWidth + 20f,
                y + rowHeight * 0.64f,
                dbPaint
            )
        }
    }
}

/**
 * Renders a natural VFD/LED hardware diffuser cell with recessed pocket, warm luminous inner core,
 * edge roll-off, and subtle phosphor micro-grid texture matching real hardware indicators.
 */
internal fun DrawScope.drawTexturedHardwareLedSegment(
    topLeft: Offset,
    segSize: Size,
    corner: CornerRadius,
    activeColor: Color,
    offColor: Color,
    ledBright: Float,
    glow: Float,
    isGlowPass: Boolean,
    horizontalMesh: Boolean = false
) {
    val bright = ledBright.coerceIn(0f, 1f)
    if (isGlowPass) {
        if (bright <= 0.04f) return
        drawRoundRect(
            color = activeColor.copy(alpha = (bright * (0.68f + glow * 0.32f)).coerceIn(0f, 1f)),
            topLeft = topLeft,
            size = segSize,
            cornerRadius = corner
        )
        return
    }

    // Recessed unlit lens pocket + base tint
    val cellBg = lerp(offColor, activeColor, bright)
    drawRoundRect(
        color = cellBg,
        topLeft = topLeft,
        size = segSize,
        cornerRadius = corner
    )

    // Translucent glass edge housing shadow so each lens has physical depth
    drawRoundRect(
        color = Color.Black.copy(alpha = if (bright > 0.2f) 0.24f else 0.40f),
        topLeft = topLeft,
        size = segSize,
        cornerRadius = corner,
        style = Stroke(width = (min(segSize.width, segSize.height) * 0.09f).coerceIn(1f, 2.5f))
    )

    // White-hot diffused phosphor inner core
    val center = Offset(topLeft.x + segSize.width * 0.5f, topLeft.y + segSize.height * 0.5f)
    if (bright > 0.05f) {
        val coreColor = lerp(activeColor, Color.White, 0.58f * bright)
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    coreColor.copy(alpha = (0.85f * bright).coerceIn(0f, 1f)),
                    activeColor.copy(alpha = (0.35f * bright).coerceIn(0f, 1f)),
                    Color.Transparent
                ),
                center = center,
                radius = maxOf(segSize.width, segSize.height) * 0.58f
            ),
            topLeft = topLeft,
            size = segSize,
            cornerRadius = corner
        )
    }

    // Subtle VFD/LED micro-grid phosphor texture lines across the diffuser window
    val gridAlpha = 0.14f + 0.10f * bright
    val gridCol = Color.Black.copy(alpha = gridAlpha)
    val rows = if (horizontalMesh) 3 else 2
    val cols = if (horizontalMesh) 2 else 4
    for (r in 1..rows) {
        val ly = topLeft.y + segSize.height * (r / (rows + 1f))
        drawLine(
            color = gridCol,
            start = Offset(topLeft.x + 1.5f, ly),
            end = Offset(topLeft.x + segSize.width - 1.5f, ly),
            strokeWidth = 1f
        )
    }
    for (c in 1..cols) {
        val lx = topLeft.x + segSize.width * (c / (cols + 1f))
        drawLine(
            color = gridCol,
            start = Offset(lx, topLeft.y + 1.5f),
            end = Offset(lx, topLeft.y + segSize.height - 1.5f),
            strokeWidth = 1f
        )
    }
}


