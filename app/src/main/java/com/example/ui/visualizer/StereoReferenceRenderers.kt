package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.model.AudioAnalysisFrame
import com.example.model.VisualizerStyle
import kotlin.math.floor
import kotlin.math.min

private object StereoRefPaints {
    val neonChannelVert = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        letterSpacing = 0.42f
    }
    val dbSmall = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    val vfdScale = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val vfdFooter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }
    val consoleTickLeft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    val consoleTickRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
}

/**
 * Style 18: Twin vertical tapered Neon Dotted Bars (Teal/Cyan L, Amber/Gold R)
 * matching reference image 1 on pure black background.
 */
internal fun DrawScope.drawStereoNeonDots(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean,
    glow: Float,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    stereo3dEnabled: Boolean = true,
    dtSec: Float = 1f / 60f,
    ballistics: StereoMeterBallistics? = null,
    artVisibility: Float = 0.40f
) {
    val stereo = updateStereoPeakState(frame, peaks, intensity, isGlowPass, dtSec, ballistics)
    if (!isGlowPass) {
        val bgAlpha = if (artVisibility <= 0.005f) 1f else ((1f - artVisibility.coerceIn(0f, 1f)) * 0.28f)
        if (bgAlpha > 0.005f) {
            drawRect(color = Color.Black.copy(alpha = bgAlpha))
        }
    }

    val minDim = min(size.width, size.height)
    val dotCount = 20
    val colHeight = size.height * 0.72f
    val topY = size.height * 0.135f
    val bottomY = topY + colHeight
    val colGap = (minDim * 0.25f).coerceIn(58f, size.width * 0.36f)
    val leftCx = size.width * 0.5f - colGap * 0.5f
    val rightCx = size.width * 0.5f + colGap * 0.5f
    val maxDotR = (minDim * 0.024f).coerceIn(4.5f, 13f)

    val levels = floatArrayOf(stereo.left, stereo.right)
    val peakVals = floatArrayOf(stereo.leftPeak, stereo.rightPeak)
    val activeColors = arrayOf(Color(0xFF1CEEA8), Color(0xFFFFAE2B))
    val offColors = arrayOf(Color(0xFF0E4A39), Color(0xFF5A390C))
    val colX = floatArrayOf(leftCx, rightCx)

    val parallaxX = if (stereo3dEnabled) gravityX.coerceIn(-1f, 1f) * minDim * 0.012f else 0f
    val parallaxY = if (stereo3dEnabled) -gravityY.coerceIn(-1f, 1f) * minDim * 0.012f else 0f

    for (ch in 0..1) {
        val cx = colX[ch] + parallaxX
        val activeCol = activeColors[ch]
        val offCol = offColors[ch]

        val litExact = levels[ch].coerceIn(0f, 1f) * dotCount
        val fullLit = floor(litExact).toInt().coerceIn(0, dotCount)
        val frac = (litExact - fullLit).coerceIn(0f, 1f)
        val smoothFrac = frac * frac * (3f - 2f * frac)
        val pk = peakVals[ch].coerceIn(0f, 1f)
        val pkIdx = (pk * (dotCount - 1)).toInt().coerceIn(0, dotCount - 1)
        val hasPk = pk > 0.015f

        for (i in 0 until dotCount) {
            val t = i / (dotCount - 1f)
            val cy = bottomY - t * colHeight + parallaxY
            val radius = maxDotR * (0.34f + 0.66f * t)
            val fillBright = when {
                i < fullLit -> 1f
                i == fullLit -> smoothFrac
                else -> 0f
            }
            val pkBright = if (hasPk && i == pkIdx) ((pk - 0.015f) / 0.06f).coerceIn(0f, 1f) else 0f
            val bright = maxOf(fillBright, pkBright)

            if (isGlowPass) {
                if (bright <= 0.04f) continue
                val haloR = radius * (2.6f + glow * 0.8f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            activeCol.copy(alpha = (0.78f * bright).coerceIn(0f, 1f)),
                            activeCol.copy(alpha = (0.28f * bright).coerceIn(0f, 0.7f)),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = haloR
                    ),
                    radius = haloR,
                    center = Offset(cx, cy)
                )
            } else {
                if (bright > 0.04f) {
                    val outerHaloR = radius * 2.15f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                activeCol.copy(alpha = (0.48f * bright).coerceIn(0f, 0.85f)),
                                activeCol.copy(alpha = (0.14f * bright).coerceIn(0f, 0.4f)),
                                Color.Transparent
                            ),
                            center = Offset(cx, cy),
                            radius = outerHaloR
                        ),
                        radius = outerHaloR,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.96f * bright + 0.04f),
                                lerp(offCol, activeCol, bright),
                                activeCol.copy(alpha = 0.85f * bright)
                            ),
                            center = Offset(cx, cy),
                            radius = radius
                        ),
                        radius = radius,
                        center = Offset(cx, cy)
                    )
                } else {
                    drawCircle(
                        color = offCol.copy(alpha = 0.56f),
                        radius = radius,
                        center = Offset(cx, cy)
                    )
                }
            }
        }
    }

    if (!isGlowPass) {
        drawNeonDotsStaticLabels(
            width = size.width,
            height = size.height,
            leftDb = stereo.leftDb,
            rightDb = stereo.rightDb,
            drawDbReadout = true
        )
    }
}

internal fun DrawScope.drawNeonDotsStaticLabels(
    width: Float,
    height: Float,
    leftDb: Float = -60f,
    rightDb: Float = -60f,
    drawDbReadout: Boolean = false
) {
    val minDim = min(width, height)
    val colHeight = height * 0.72f
    val topY = height * 0.135f
    val bottomY = topY + colHeight
    val colGap = (minDim * 0.25f).coerceIn(58f, width * 0.36f)
    val leftCx = width * 0.5f - colGap * 0.5f
    val rightCx = width * 0.5f + colGap * 0.5f
    val maxDotR = (minDim * 0.024f).coerceIn(4.5f, 13f)

    val labelOffset = (maxDotR * 2.55f).coerceIn(14f, 34f)
    val midY = topY + colHeight * 0.5f
    val vertPaint = StereoRefPaints.neonChannelVert
    vertPaint.textSize = (minDim * 0.025f).coerceIn(10f, 18f)

    val colX = floatArrayOf(leftCx, rightCx)
    val channelWords = arrayOf("LEFT", "RIGHT")
    val labelColors = intArrayOf(
        android.graphics.Color.argb(215, 42, 224, 168),
        android.graphics.Color.argb(215, 240, 174, 62)
    )
    val dbs = floatArrayOf(leftDb, rightDb)

    for (ch in 0..1) {
        val textX = colX[ch] - labelOffset
        vertPaint.color = labelColors[ch]
        rotate(degrees = -90f, pivot = Offset(textX, midY)) {
            drawContext.canvas.nativeCanvas.drawText(
                channelWords[ch],
                textX,
                midY + vertPaint.textSize * 0.35f,
                vertPaint
            )
        }
        if (drawDbReadout) {
            val dbPaint = StereoRefPaints.dbSmall
            dbPaint.color = labelColors[ch]
            dbPaint.textSize = (minDim * 0.026f).coerceIn(11f, 18f)
            drawContext.canvas.nativeCanvas.drawText(
                formatDbReadout(dbs[ch]),
                colX[ch],
                bottomY + dbPaint.textSize * 1.6f,
                dbPaint
            )
        }
    }
}

/**
 * Style 19: Vintage Cassette Tape Deck Fluorescent VFD Twin Peak Meter (-40 .. +10 dB)
 * matching reference image 2 on pure black background.
 */
internal fun DrawScope.drawStereoVfdTapeDeck(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean,
    glow: Float,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    stereo3dEnabled: Boolean = true,
    dtSec: Float = 1f / 60f,
    ballistics: StereoMeterBallistics? = null,
    artVisibility: Float = 0.40f
) {
    val stereo = updateStereoPeakState(frame, peaks, intensity, isGlowPass, dtSec, ballistics)
    if (!isGlowPass) {
        val bgAlpha = if (artVisibility <= 0.005f) 1f else ((1f - artVisibility.coerceIn(0f, 1f)) * 0.28f)
        if (bgAlpha > 0.005f) {
            drawRect(color = Color.Black.copy(alpha = bgAlpha))
        }
    }

    val minDim = min(size.width, size.height)
    val segCount = 24
    val redStartIdx = 19 // Cells 19..23 correspond to 0, +1, +3, +5, +10 dB

    val meterW = (size.width * 0.86f).coerceIn(140f, size.height * 2.5f)
    val meterLeft = (size.width - meterW) * 0.5f
    val cellGap = (meterW * 0.0085f).coerceIn(2f, 6f)
    val cellW = (meterW - cellGap * (segCount - 1)) / segCount
    val cellH = (minDim * 0.068f).coerceIn(10f, 34f)
    val rowGap = (cellH * 0.92f).coerceIn(8f, 30f)
    val topBarY = size.height * 0.5f - rowGap * 0.5f - cellH
    val bottomBarY = size.height * 0.5f + rowGap * 0.5f

    val cyanLit = Color(0xFF7CE8FF)
    val cyanOff = Color(0xFF071A21).copy(alpha = 0.45f)
    val redLit = Color(0xFFFF2B1A)
    val redOff = Color(0xFF280706).copy(alpha = 0.45f)
    val corner = CornerRadius((cellW * 0.14f).coerceIn(1.5f, 4f))

    val levels = floatArrayOf(stereo.left, stereo.right)
    val peakVals = floatArrayOf(stereo.leftPeak, stereo.rightPeak)
    val rowYs = floatArrayOf(topBarY, bottomBarY)

    for (ch in 0..1) {
        val y = rowYs[ch]
        val lvl = levels[ch].coerceIn(0f, 1f)
        val pk = peakVals[ch].coerceIn(0f, 1f)
        val litExact = lvl * segCount
        val fullLit = floor(litExact).toInt().coerceIn(0, segCount)
        val rawFrac = (litExact - fullLit).coerceIn(0f, 1f)
        val smoothFrac = rawFrac * rawFrac * (3f - 2f * rawFrac)
        val pkSeg = (pk * (segCount - 1)).toInt().coerceIn(0, segCount - 1)
        val hasPk = pk > 0.015f

        for (s in 0 until segCount) {
            val x = meterLeft + s * (cellW + cellGap)
            val isRed = s >= redStartIdx
            val fillBright = when {
                s < fullLit -> 1f
                s == fullLit -> smoothFrac
                else -> 0f
            }
            val pkBright = if (hasPk && s == pkSeg) ((pk - 0.015f) / 0.05f).coerceIn(0f, 1f) else 0f
            val ledBright = maxOf(fillBright, pkBright)
            drawTexturedHardwareLedSegment(
                topLeft = Offset(x, y),
                segSize = Size(cellW, cellH),
                corner = corner,
                activeColor = if (isRed) redLit else cyanLit,
                offColor = if (isRed) redOff else cyanOff,
                ledBright = ledBright,
                glow = glow,
                isGlowPass = isGlowPass,
                horizontalMesh = true
            )
        }
    }

    if (!isGlowPass) {
        drawVfdTapeStaticLabels(
            width = size.width,
            height = size.height,
            leftDb = stereo.leftDb,
            rightDb = stereo.rightDb,
            drawLiveDb = true
        )
    }
}

internal fun DrawScope.drawVfdTapeStaticLabels(
    width: Float,
    height: Float,
    leftDb: Float = -60f,
    rightDb: Float = -60f,
    drawLiveDb: Boolean = false
) {
    val minDim = min(width, height)
    val segCount = 24
    val meterW = (width * 0.86f).coerceIn(140f, height * 2.5f)
    val meterLeft = (width - meterW) * 0.5f
    val cellGap = (meterW * 0.0085f).coerceIn(2f, 6f)
    val cellW = (meterW - cellGap * (segCount - 1)) / segCount
    val cellH = (minDim * 0.068f).coerceIn(10f, 34f)
    val rowGap = (cellH * 0.92f).coerceIn(8f, 30f)
    val topBarY = height * 0.5f - rowGap * 0.5f - cellH
    val bottomBarY = height * 0.5f + rowGap * 0.5f

    val scalePaint = StereoRefPaints.vfdScale
    scalePaint.textSize = (cellH * 0.62f).coerceIn(8f, 20f)
    val scaleY = topBarY - (cellH * 0.36f).coerceIn(5f, 14f)

    val scaleTicks = listOf(
        1 to "-40",
        4 to "-30",
        7 to "-20",
        10 to "-10",
        13 to "-5",
        15 to "-3",
        17 to "-1",
        19 to "0",
        20 to "+1",
        21 to "+3",
        22 to "+5",
        23 to "+10"
    )
    for ((idx, label) in scaleTicks) {
        val cx = meterLeft + idx * (cellW + cellGap) + cellW * 0.5f
        scalePaint.color = if (idx >= 19) {
            android.graphics.Color.rgb(255, 58, 36)
        } else {
            android.graphics.Color.rgb(142, 236, 255)
        }
        drawContext.canvas.nativeCanvas.drawText(label, cx, scaleY, scalePaint)
    }

    // Footer transport triangle + STEREO PEAK LEVEL
    val footerY = bottomBarY + cellH + (cellH * 1.45f).coerceIn(14f, 44f)
    val triR = (cellH * 0.50f).coerceIn(5.5f, 17f)
    val triLeft = if (drawLiveDb) meterLeft + meterW * 0.04f else meterLeft + meterW * 0.22f
    val triCenterY = footerY - triR * 0.42f
    val triPath = Path().apply {
        moveTo(triLeft, triCenterY - triR * 0.68f)
        lineTo(triLeft + triR * 1.25f, triCenterY)
        lineTo(triLeft, triCenterY + triR * 0.68f)
        close()
    }
    drawPath(
        path = triPath,
        color = Color(0xFF9AF0FF),
        style = Stroke(width = (triR * 0.22f).coerceIn(1.4f, 3.2f), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    val footerPaint = StereoRefPaints.vfdFooter
    footerPaint.color = android.graphics.Color.rgb(154, 240, 255)
    footerPaint.textSize = (cellH * (if (drawLiveDb) 0.54f else 0.62f)).coerceIn(8f, 19f)
    drawContext.canvas.nativeCanvas.drawText(
        if (drawLiveDb) "STEREO PEAK" else "STEREO   PEAK LEVEL",
        triLeft + triR * 1.75f,
        footerY,
        footerPaint
    )

    if (drawLiveDb) {
        val dbPaint = StereoRefPaints.dbSmall
        val prevAlign = dbPaint.textAlign
        dbPaint.textAlign = Paint.Align.RIGHT
        dbPaint.color = android.graphics.Color.argb(225, 132, 232, 252)
        dbPaint.textSize = (cellH * 0.52f).coerceIn(8f, 16f)
        drawContext.canvas.nativeCanvas.drawText(
            "L ${formatDbReadout(leftDb)}  R ${formatDbReadout(rightDb)}",
            meterLeft + meterW * 0.97f,
            footerY,
            dbPaint
        )
        dbPaint.textAlign = prevAlign
    }
}

/**
 * Style 20: Mixing Console Vertical Green Twin Stereo Bars with fine horizontal micro-slats,
 * flanking -6..-48 dB tick scales, yellow peak-hold ticks, and angled shallow-DOF neighbor strips
 * matching reference image 3.
 */
internal fun DrawScope.drawStereoConsoleGreen(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean,
    glow: Float,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    stereo3dEnabled: Boolean = true,
    dtSec: Float = 1f / 60f,
    ballistics: StereoMeterBallistics? = null,
    artVisibility: Float = 0.40f
) {
    val stereo = updateStereoPeakState(frame, peaks, intensity, isGlowPass, dtSec, ballistics)
    if (!isGlowPass) {
        val bgAlpha = if (artVisibility <= 0.005f) 1f else ((1f - artVisibility.coerceIn(0f, 1f)) * 0.28f)
        if (bgAlpha > 0.005f) {
            drawRect(color = Color(0xFF050706).copy(alpha = bgAlpha))
        }
    }

    val minDim = min(size.width, size.height)
    val tiltDeg = -2.8f
    val shiftX = if (stereo3dEnabled) gravityX.coerceIn(-1f, 1f) * minDim * 0.014f else 0f
    val shiftY = if (stereo3dEnabled) -gravityY.coerceIn(-1f, 1f) * minDim * 0.014f else 0f
    val pivot = Offset(size.width * 0.5f + shiftX, size.height * 0.5f + shiftY)

    withTransform({
        translate(left = shiftX, top = shiftY)
        rotate(degrees = tiltDeg, pivot = Offset(size.width * 0.5f, size.height * 0.5f))
    }) {
        val stripW = (minDim * 0.16f).coerceIn(32f, 92f)
        val baySpan = stripW * 2.35f
        val barTop = size.height * 0.08f
        val barBot = size.height * 0.92f
        val barH = barBot - barTop
        val centerX = size.width * 0.48f

        // Neighboring shallow-DOF out-of-focus studio console channels
        if (!isGlowPass) {
            drawConsoleChannelStrip(
                centerX = centerX - baySpan * 1.12f,
                stripW = stripW * 0.96f,
                barTop = barTop,
                barH = barH,
                leftLvl = (stereo.left * 0.86f).coerceIn(0f, 1f),
                rightLvl = (stereo.right * 0.82f).coerceIn(0f, 1f),
                leftPk = stereo.leftPeak * 0.88f,
                rightPk = stereo.rightPeak * 0.85f,
                bayAlpha = 0.24f,
                isHero = false,
                isGlowPass = false,
                glow = glow
            )
            drawConsoleChannelStrip(
                centerX = centerX + baySpan * 1.06f,
                stripW = stripW * 0.88f,
                barTop = barTop,
                barH = barH,
                leftLvl = (stereo.right * 0.92f).coerceIn(0f, 1f),
                rightLvl = (stereo.left * 0.88f).coerceIn(0f, 1f),
                leftPk = stereo.rightPeak * 0.92f,
                rightPk = stereo.leftPeak * 0.89f,
                bayAlpha = 0.22f,
                isHero = false,
                isGlowPass = false,
                glow = glow
            )
            drawConsoleChannelStrip(
                centerX = centerX + baySpan * 2.02f,
                stripW = stripW * 0.80f,
                barTop = barTop,
                barH = barH,
                leftLvl = stereo.left * 0.96f,
                rightLvl = stereo.right * 0.96f,
                leftPk = stereo.leftPeak,
                rightPk = stereo.rightPeak,
                bayAlpha = 0.12f,
                isHero = false,
                isGlowPass = false,
                glow = glow
            )
        }

        // Crisp center hero stereo meter channel strip
        drawConsoleChannelStrip(
            centerX = centerX,
            stripW = stripW,
            barTop = barTop,
            barH = barH,
            leftLvl = stereo.left,
            rightLvl = stereo.right,
            leftPk = stereo.leftPeak,
            rightPk = stereo.rightPeak,
            bayAlpha = 1.0f,
            isHero = true,
            isGlowPass = isGlowPass,
            glow = glow
        )
    }

    // Subtle console vignette at far left/right edges to emphasize shallow studio focus
    if (!isGlowPass) {
        val vignetteScale = (1f - artVisibility.coerceIn(0f, 1f) * 0.72f).coerceIn(0.18f, 1f)
        drawRect(
            brush = Brush.horizontalGradient(
                0.0f to Color.Black.copy(alpha = 0.55f * vignetteScale),
                0.24f to Color.Transparent,
                0.76f to Color.Transparent,
                1.0f to Color.Black.copy(alpha = 0.62f * vignetteScale)
            )
        )
    }
}

private fun DrawScope.drawConsoleChannelStrip(
    centerX: Float,
    stripW: Float,
    barTop: Float,
    barH: Float,
    leftLvl: Float,
    rightLvl: Float,
    leftPk: Float,
    rightPk: Float,
    bayAlpha: Float,
    isHero: Boolean,
    isGlowPass: Boolean,
    glow: Float
) {
    val barBot = barTop + barH
    val innerGap = (stripW * 0.045f).coerceIn(1.5f, 4f)
    val subW = (stripW - innerGap) * 0.5f
    val leftBarX = centerX - stripW * 0.5f
    val rightBarX = leftBarX + subW + innerGap

    if (!isGlowPass) {
        // Dark console meter well & crisp vertical chrome divider lines
        drawRect(
            color = Color(0xFF0A0D0B).copy(alpha = 0.90f * bayAlpha),
            topLeft = Offset(leftBarX - 3f, barTop),
            size = Size(stripW + 6f, barH)
        )
        val dividerCol = Color(0xFFD5DCD7).copy(alpha = (if (isHero) 0.55f else 0.18f) * bayAlpha)
        val divOffset = stripW * 0.58f
        drawLine(dividerCol, Offset(centerX - divOffset, barTop), Offset(centerX - divOffset, barBot), strokeWidth = if (isHero) 1.8f else 1.2f)
        drawLine(dividerCol, Offset(centerX + stripW * 0.92f, barTop), Offset(centerX + stripW * 0.92f, barBot), strokeWidth = if (isHero) 1.5f else 1.0f)
    }

    val levels = floatArrayOf(leftLvl, rightLvl)
    val pks = floatArrayOf(leftPk, rightPk)
    val xs = floatArrayOf(leftBarX, rightBarX)
    val slatStep = (barH / 120f).coerceIn(2.6f, 5.2f)
    val slatStroke = (slatStep * 0.66f).coerceIn(1.6f, 3.6f)

    for (ch in 0..1) {
        val bx = xs[ch]
        val lvl = levels[ch].coerceIn(0f, 1f)
        val litH = lvl * barH
        val litTop = barBot - litH

        if (isGlowPass) {
            if (lvl > 0.02f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color(0xFFFFD600).copy(alpha = (0.65f + glow * 0.30f) * bayAlpha),
                        0.22f to Color(0xFF1EFF24).copy(alpha = (0.62f + glow * 0.32f) * bayAlpha),
                        1.0f to Color(0xFF0AD814).copy(alpha = (0.48f + glow * 0.28f) * bayAlpha),
                        startY = litTop,
                        endY = barBot
                    ),
                    topLeft = Offset(bx, litTop),
                    size = Size(subW, litH)
                )
            }
            continue
        }

        // Fine horizontal micro-slats glowing acid-green -> chartreuse-yellow near peak
        var y = barBot - slatStep * 0.5f
        while (y >= litTop) {
            val normH = ((barBot - y) / barH).coerceIn(0f, 1f)
            val slatCol = when {
                normH >= 0.92f -> Color(0xFFFF6D1F)
                normH >= 0.80f -> lerp(Color(0xFF8CFF00), Color(0xFFFFD819), (normH - 0.80f) / 0.12f)
                else -> lerp(Color(0xFF00D612), Color(0xFF2EFF24), normH / 0.80f)
            }.copy(alpha = bayAlpha)
            drawLine(
                color = slatCol,
                start = Offset(bx, y),
                end = Offset(bx + subW, y),
                strokeWidth = slatStroke
            )
            y -= slatStep
        }

        // Thin horizontal yellow peak-hold marker above each channel
        val pk = pks[ch].coerceIn(0f, 1f)
        if (pk > 0.02f) {
            val pkY = (barBot - pk * barH).coerceIn(barTop, barBot - 2f)
            drawLine(
                color = Color(0xFFFFE026).copy(alpha = bayAlpha),
                start = Offset(bx, pkY),
                end = Offset(bx + subW, pkY),
                strokeWidth = (slatStep * 0.72f).coerceIn(2f, 4f)
            )
        }
    }

    if (!isGlowPass && isHero) {
        drawConsoleScaleTicks(
            centerX = centerX,
            stripW = stripW,
            barTop = barTop,
            barH = barH
        )
    }
}

internal fun DrawScope.drawConsoleScaleTicks(
    centerX: Float,
    stripW: Float,
    barTop: Float,
    barH: Float
) {
    val barBot = barTop + barH
    val tickCol = Color(0xFFBDC6C0).copy(alpha = 0.82f)
    val leftTickX = centerX - stripW * 0.62f
    val rightTickX = centerX + stripW * 0.54f

    val rightLabels = listOf(
        0.92f to "-6",
        0.79f to "-12",
        0.66f to "-18",
        0.53f to "-24",
        0.40f to "-30",
        0.27f to "-36",
        0.15f to "-42",
        0.05f to "-48"
    )
    val rPaint = StereoRefPaints.consoleTickRight
    rPaint.color = android.graphics.Color.argb(215, 198, 206, 200)
    rPaint.textSize = (stripW * 0.24f).coerceIn(9f, 16f)
    for ((frac, lbl) in rightLabels) {
        val ty = barBot - frac * barH
        drawLine(tickCol, Offset(rightTickX, ty), Offset(rightTickX + stripW * 0.11f, ty), strokeWidth = 1.6f)
        drawContext.canvas.nativeCanvas.drawText(lbl, rightTickX + stripW * 0.16f, ty + rPaint.textSize * 0.34f, rPaint)
    }

    val leftLabels = listOf(
        0.95f to "8",
        0.89f to "5",
        0.83f to "2",
        0.77f to "0",
        0.71f to "-1",
        0.58f to "-4",
        0.46f to "-7",
        0.35f to "-10",
        0.27f to "-13",
        0.20f to "-16",
        0.09f to "-22"
    )
    val lPaint = StereoRefPaints.consoleTickLeft
    lPaint.color = android.graphics.Color.argb(200, 184, 192, 186)
    lPaint.textSize = (stripW * 0.21f).coerceIn(8f, 14f)
    for ((frac, lbl) in leftLabels) {
        val ty = barBot - frac * barH
        drawLine(tickCol, Offset(leftTickX - stripW * 0.08f, ty), Offset(leftTickX, ty), strokeWidth = 1.4f)
        drawContext.canvas.nativeCanvas.drawText(lbl, leftTickX - stripW * 0.13f, ty + lPaint.textSize * 0.34f, lPaint)
    }

    // Crisp white console meter badge frame around the 0 / -1 unity reference
    val badgeTop = barBot - 0.80f * barH
    val badgeH = barH * 0.11f
    val badgeW = stripW * 0.36f
    drawRoundRect(
        color = Color(0xFFE6ECE8).copy(alpha = 0.88f),
        topLeft = Offset(leftTickX - badgeW - stripW * 0.08f, badgeTop),
        size = Size(badgeW, badgeH),
        cornerRadius = CornerRadius(3f, 3f),
        style = Stroke(width = (stripW * 0.045f).coerceIn(1.5f, 3f))
    )
}

/**
 * Generates a cached crisp static label/tick overlay bitmap for OpenGL rendering of styles 18..20,
 * allocated only on style/size change for 90 FPS performance.
 */
internal object StereoReferenceOverlayRasterizer {
    fun rasterizeOverlayBitmap(
        style: VisualizerStyle,
        widthPx: Int,
        heightPx: Int,
        densityScale: Float
    ): Bitmap {
        val w = widthPx.coerceIn(128, 1600)
        val h = heightPx.coerceIn(128, 1600)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val composeCanvas = ComposeCanvas(bmp.asImageBitmap())
        val drawScope = CanvasDrawScope()

        drawScope.draw(
            density = Density(densityScale.coerceIn(1f, 4f)),
            layoutDirection = LayoutDirection.Ltr,
            canvas = composeCanvas,
            size = Size(w.toFloat(), h.toFloat())
        ) {
            when (style) {
                VisualizerStyle.STEREO_NEON_DOTS -> {
                    drawNeonDotsStaticLabels(size.width, size.height, drawDbReadout = false)
                }
                VisualizerStyle.STEREO_VFD_TAPE -> {
                    drawVfdTapeStaticLabels(size.width, size.height, drawLiveDb = false)
                }
                VisualizerStyle.STEREO_CONSOLE_GREEN -> {
                    val minDim = min(size.width, size.height)
                    val stripW = (minDim * 0.16f).coerceIn(32f, 92f)
                    val barTop = size.height * 0.08f
                    val barH = size.height * 0.84f
                    val centerX = size.width * 0.48f
                    val pivot = Offset(size.width * 0.5f, size.height * 0.5f)
                    withTransform({
                        rotate(degrees = -2.8f, pivot = pivot)
                    }) {
                        val divCol = Color(0xFFD5DCD7).copy(alpha = 0.55f)
                        drawLine(divCol, Offset(centerX - stripW * 0.58f, barTop), Offset(centerX - stripW * 0.58f, barTop + barH), strokeWidth = 1.8f)
                        drawLine(divCol, Offset(centerX + stripW * 0.92f, barTop), Offset(centerX + stripW * 0.92f, barTop + barH), strokeWidth = 1.5f)
                        drawConsoleScaleTicks(centerX = centerX, stripW = stripW, barTop = barTop, barH = barH)
                    }
                }
                else -> Unit
            }
        }
        return bmp
    }
}
