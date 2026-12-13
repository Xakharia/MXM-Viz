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

internal fun DrawScope.drawKaleidoscope(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float,
    rms: Float
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.45f
    val petals = 12
    for (i in 0 until petals) {
        val a = (i.toFloat() / petals) * 2f * PI.toFloat() + phase * 0.5f
        val mag = spec[(i * 4) % spec.size] * intensity
        val r = maxR * (0.3f + mag * 0.65f + rms * 0.15f)
        val spread = 0.22f + mag * 0.18f
        val p1 = Offset(center.x + cos(a - spread) * r * 0.55f, center.y + sin(a - spread) * r * 0.55f)
        val pTip = Offset(center.x + cos(a) * r, center.y + sin(a) * r)
        val p2 = Offset(center.x + cos(a + spread) * r * 0.55f, center.y + sin(a + spread) * r * 0.55f)
        val path = Path().apply {
            moveTo(center.x, center.y)
            quadraticTo(p1.x, p1.y, pTip.x, pTip.y)
            quadraticTo(p2.x, p2.y, center.x, center.y)
            close()
        }
        val c = lerp(palette.primary, palette.tertiary, i.toFloat() / petals)
        drawPath(
            path,
            brush = Brush.radialGradient(listOf(c.copy(alpha = 0.45f), c.copy(alpha = 0.12f)), center = center, radius = r.coerceAtLeast(12f))
        )
        drawPath(path, color = c.copy(alpha = 0.85f), style = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

internal fun DrawScope.drawHexMatrix(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float
) {
    val cols = 9
    val rows = 6
    val cellW = size.width / (cols + 0.5f)
    val cellH = size.height / (rows + 0.5f)
    val r = min(cellW, cellH) * 0.44f
    for (row in 0 until rows) {
        for (col in 0 until cols) {
            val offsetX = if (row % 2 == 1) cellW * 0.5f else 0f
            val cx = cellW * (col + 0.5f) + offsetX
            val cy = cellH * (row + 0.65f)
            val idx = ((row * cols + col) * spec.size) / (rows * cols)
            val mag = (spec[idx.coerceIn(0, spec.lastIndex)] * intensity).coerceIn(0.08f, 1f)
            val hexPath = Path()
            for (k in 0 until 6) {
                val ang = phase * 0.2f + (k * PI / 3.0).toFloat()
                val px = cx + cos(ang) * r * (0.45f + mag * 0.55f)
                val py = cy + sin(ang) * r * (0.45f + mag * 0.55f)
                if (k == 0) hexPath.moveTo(px, py) else hexPath.lineTo(px, py)
            }
            hexPath.close()
            val c = lerp(palette.secondary, palette.primary, mag)
            drawPath(hexPath, color = c.copy(alpha = 0.16f + mag * 0.58f))
            drawPath(hexPath, color = c.copy(alpha = 0.82f), style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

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

internal fun updateStereoPeakState(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean
): StereoLevels {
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
            leftDb = leftDbAdjusted,
            rightDb = rightDbAdjusted,
            isTrueStereo = frame.isTrueStereo
        )
    }

    if (!isGlowPass) {
        peaks[64] = if (leftRaw >= peaks[64]) leftRaw else (peaks[64] - 0.085f).coerceAtLeast(leftRaw)
        peaks[65] = if (rightRaw >= peaks[65]) rightRaw else (peaks[65] - 0.085f).coerceAtLeast(rightRaw)
    }

    return StereoLevels(
        left = leftRaw,
        right = rightRaw,
        leftPeak = peaks[64].coerceIn(0f, 1f),
        rightPeak = peaks[65].coerceIn(0f, 1f),
        leftNeedle = leftRaw,
        rightNeedle = rightRaw,
        leftDb = leftDbAdjusted,
        rightDb = rightDbAdjusted,
        isTrueStereo = frame.isTrueStereo
    )
}

internal fun updateStereoRmsState(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean
): StereoLevels {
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
            leftDb = leftDbAdjusted,
            rightDb = rightDbAdjusted,
            isTrueStereo = frame.isTrueStereo
        )
    }

    if (!isGlowPass) {
        // Fast attack and rapid drop so stereo meters reflect quick volume changes immediately
        val lCoeff = if (leftRaw >= peaks[66]) 0.78f else 0.74f
        val rCoeff = if (rightRaw >= peaks[67]) 0.78f else 0.74f
        val nextL = (peaks[66] + (leftRaw - peaks[66]) * lCoeff).coerceIn(0f, 1f)
        val nextR = (peaks[67] + (rightRaw - peaks[67]) * rCoeff).coerceIn(0f, 1f)
        peaks[66] = if (leftRaw < 0.015f && nextL < 0.04f) leftRaw else nextL
        peaks[67] = if (rightRaw < 0.015f && nextR < 0.04f) rightRaw else nextR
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
        leftDb = leftDbAdjusted,
        rightDb = rightDbAdjusted,
        isTrueStereo = frame.isTrueStereo
    )
}

internal data class StereoLevels(
    val left: Float,
    val right: Float,
    val leftPeak: Float,
    val rightPeak: Float,
    val leftNeedle: Float,
    val rightNeedle: Float,
    val leftDb: Float,
    val rightDb: Float,
    val isTrueStereo: Boolean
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

internal fun DrawScope.drawStereoLedVertical(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean,
    glow: Float,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    stereo3dEnabled: Boolean = true
) {
    val stereo = updateStereoPeakState(frame, peaks, intensity, isGlowPass)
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
        val modePaint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = if (stereo.isTrueStereo) {
                android.graphics.Color.argb(215, 92, 225, 230)
            } else {
                android.graphics.Color.argb(190, 255, 196, 112)
            }
            textSize = (minDim * 0.028f).coerceIn(16f, 24f)
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
        }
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

        val litCount = kotlin.math.round(levels[ch] * segCount).toInt().coerceIn(0, segCount)
        val hasPeak = peakVals[ch] > 0.01f
        val peakSeg = (peakVals[ch] * (segCount - 1)).toInt().coerceIn(0, segCount - 1)

        for (s in 0 until segCount) {
            val y = meterTop + meterHeight - (s + 1) * segHeight - s * segGap
            val isRedZone = s >= redLedStart
            val isLit = s < litCount || (hasPeak && s == peakSeg)

            if (isGlowPass && !isLit) continue

            val activeColor = if (isRedZone) {
                redBright
            } else {
                lerp(blueDeep, blueBright, s / redLedStart.toFloat().coerceAtLeast(1f))
            }
            val drawColor = if (isLit) {
                if (isGlowPass) activeColor.copy(alpha = (0.65f + glow * 0.35f).coerceIn(0f, 1f))
                else activeColor
            } else {
                if (isRedZone) redOff else blueOff
            }

            if (!isGlowPass && stereo3dEnabled && isLit) {
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.42f),
                    topLeft = Offset(x + shadowOffset.x * 0.42f, y + shadowOffset.y * 0.42f),
                    size = Size(colWidth, segHeight),
                    cornerRadius = corner
                )
            }
            drawRoundRect(
                color = drawColor,
                topLeft = Offset(x, y),
                size = Size(colWidth, segHeight),
                cornerRadius = corner
            )
        }

        if (!isGlowPass) {
            val labelPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                color = android.graphics.Color.argb(230, 195, 220, 250)
                textSize = (minDim * 0.036f).coerceIn(18f, 30f)
                textAlign = android.graphics.Paint.Align.CENTER
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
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
        val tickPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(175, 160, 185, 220)
            textSize = (minDim * 0.025f).coerceIn(14f, 22f)
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.MONOSPACE
        }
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
    stereo3dEnabled: Boolean = true
) {
    val stereo = updateStereoPeakState(frame, peaks, intensity, isGlowPass)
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
        val modePaint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = if (stereo.isTrueStereo) {
                android.graphics.Color.argb(215, 92, 225, 230)
            } else {
                android.graphics.Color.argb(190, 255, 196, 112)
            }
            textSize = (minDim * 0.028f).coerceIn(16f, 24f)
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
        }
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
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f, 12f)
                )
            }
            drawRoundRect(
                color = Color(0xFF0B0E17).copy(alpha = 0.85f),
                topLeft = Offset(meterLeft - 10f, y - 10f),
                size = Size(meterWidth + 20f, rowHeight + 20f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f, 12f)
            )
            drawRoundRect(
                color = Color(0xFF1F2A44),
                topLeft = Offset(meterLeft - 10f, y - 10f),
                size = Size(meterWidth + 20f, rowHeight + 20f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f, 12f),
                style = Stroke(width = 1.5f)
            )
        }

        val litCount = kotlin.math.round(levels[ch] * segCount).toInt().coerceIn(0, segCount)
        val hasPeak = peakVals[ch] > 0.01f
        val peakSeg = (peakVals[ch] * (segCount - 1)).toInt().coerceIn(0, segCount - 1)

        for (s in 0 until segCount) {
            val x = meterLeft + s * (segWidth + segGap)
            val isRedZone = s >= redLedStart
            val isLit = s < litCount || (hasPeak && s == peakSeg)

            if (isGlowPass && !isLit) continue

            val activeColor = if (isRedZone) {
                redBright
            } else {
                lerp(blueDeep, blueBright, s / redLedStart.toFloat().coerceAtLeast(1f))
            }
            val drawColor = if (isLit) {
                if (isGlowPass) activeColor.copy(alpha = (0.65f + glow * 0.35f).coerceIn(0f, 1f))
                else activeColor
            } else {
                if (isRedZone) redOff else blueOff
            }

            if (!isGlowPass && stereo3dEnabled && isLit) {
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.42f),
                    topLeft = Offset(x + shadowOffset.x * 0.42f, y + shadowOffset.y * 0.42f),
                    size = Size(segWidth, rowHeight),
                    cornerRadius = corner
                )
            }
            drawRoundRect(
                color = drawColor,
                topLeft = Offset(x, y),
                size = Size(segWidth, rowHeight),
                cornerRadius = corner
            )
        }

        if (!isGlowPass) {
            val labelPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                color = android.graphics.Color.argb(230, 195, 220, 250)
                textSize = (minDim * 0.042f).coerceIn(20f, 34f)
                textAlign = android.graphics.Paint.Align.RIGHT
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            drawContext.canvas.nativeCanvas.drawText(
                labels[ch],
                meterLeft - 20f,
                y + rowHeight * 0.65f,
                labelPaint
            )

            val dbPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                color = if (dbs[ch] >= -6f) {
                    android.graphics.Color.argb(240, 255, 82, 102)
                } else {
                    android.graphics.Color.argb(230, 195, 220, 250)
                }
                textSize = (minDim * 0.032f).coerceIn(16f, 26f)
                textAlign = android.graphics.Paint.Align.LEFT
                typeface = android.graphics.Typeface.MONOSPACE
            }
            drawContext.canvas.nativeCanvas.drawText(
                formatDbReadout(dbs[ch]),
                meterLeft + meterWidth + 20f,
                y + rowHeight * 0.64f,
                dbPaint
            )
        }
    }
}

