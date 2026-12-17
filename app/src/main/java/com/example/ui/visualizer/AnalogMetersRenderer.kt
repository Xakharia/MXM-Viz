package com.example.ui.visualizer

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import com.example.model.AudioAnalysisFrame
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private data class StereoMeterSlot(
    val bounds: Rect,
    val channelTag: String,
    val needleLevel: Float,
    val trailNeedleLevel: Float,
    val channelDb: Float,
    val maxLed: Float
)

private object AnalogMeterPaints {
    val vfdMode = Paint().apply {
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.06f
    }
    val vfdTopLabel = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.rgb(71, 216, 236)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    val vfdInnerLabel = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.rgb(66, 198, 220)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    val vfdSignCyan = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.rgb(71, 216, 236)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    val vfdSignRed = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.rgb(229, 56, 22)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    val vfdVu = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.rgb(34, 184, 131)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        letterSpacing = 0.08f
    }
    val vfdCh = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.argb(235, 71, 216, 236)
        textAlign = Paint.Align.LEFT
        typeface = Typeface.MONOSPACE
    }
    val goldMode = Paint().apply {
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.06f
    }
    val goldWattLabel = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.rgb(26, 17, 4)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.SERIF
    }
    val goldDbLabel = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.rgb(34, 22, 6)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    val goldWattsTitle = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.rgb(26, 17, 4)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }
    val goldStamp = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.rgb(214, 62, 14)
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
    }
    val goldCh = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.rgb(34, 22, 6)
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    val maxLabel = Paint().apply {
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        letterSpacing = 0.06f
    }
}

private fun computeStereoMeterSlots(
    canvasWidth: Float,
    canvasHeight: Float,
    stereo: StereoLevels
): List<StereoMeterSlot> {
    val slotRects = StereoTiltMath.computeSlotBoundsList(canvasWidth, canvasHeight)
    val first = slotRects.getOrNull(0)?.first ?: Rect(0f, 0f, canvasWidth, canvasHeight)
    val second = slotRects.getOrNull(1)?.first ?: first
    return listOf(
        StereoMeterSlot(
            bounds = first,
            channelTag = "L",
            needleLevel = stereo.leftNeedle,
            trailNeedleLevel = stereo.leftTrailNeedle,
            channelDb = stereo.leftDb,
            maxLed = stereo.leftMaxLed
        ),
        StereoMeterSlot(
            bounds = second,
            channelTag = "R",
            needleLevel = stereo.rightNeedle,
            trailNeedleLevel = stereo.rightTrailNeedle,
            channelDb = stereo.rightDb,
            maxLed = stereo.rightMaxLed
        )
    )
}

/**
 * Style 13: Dark VFD / Cyan-Red Stereo VU Meter matching the dark backlit cyan VU reference.
 * Portrait: L on top, R on bottom. Landscape: L on left, R on right (with identical card proportions).
 */
internal fun DrawScope.drawVfdStereoVu(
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
    val stereo = updateStereoRmsState(frame, peaks, intensity, isGlowPass, dtSec, ballistics)
    val slots = computeStereoMeterSlots(size.width, size.height, stereo)
    drawVfdBackgroundAndHeader(stereo.isTrueStereo, isGlowPass, slots.firstOrNull()?.bounds, artVisibility)

    slots.forEach { slot ->
        drawSingleVfdVuMeter(
            bounds = slot.bounds,
            channelTag = slot.channelTag,
            needleLevel = slot.needleLevel,
            trailNeedleLevel = slot.trailNeedleLevel,
            channelDb = slot.channelDb,
            maxLed = slot.maxLed,
            isGlowPass = isGlowPass,
            glow = glow,
            gravityX = gravityX,
            gravityY = gravityY,
            stereo3dEnabled = stereo3dEnabled
        )
    }
}

internal fun DrawScope.drawVfdBackgroundAndHeader(
    isTrueStereo: Boolean,
    isGlowPass: Boolean,
    firstSlotBounds: Rect? = null,
    artVisibility: Float = 0.40f
) {
    if (isGlowPass) return
    val bgAlpha = if (artVisibility <= 0.005f) 1f else ((1f - artVisibility.coerceIn(0f, 1f)) * 0.28f)
    if (bgAlpha > 0.005f) {
        drawRect(color = Color(0xFF0A0D0E).copy(alpha = bgAlpha))
    }
    val refH = firstSlotBounds?.height ?: (min(size.width, size.height) * 0.45f)
    val scanStep = (refH / 88f).coerceIn(4f, 11f)
    var y = 0f
    while (y < size.height) {
        drawLine(
            color = Color.White.copy(alpha = 0.024f),
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = (scanStep * 0.14f).coerceIn(1f, 2f)
        )
        y += scanStep
    }
    val modePaint = AnalogMeterPaints.vfdMode
    modePaint.color = if (isTrueStereo) {
        android.graphics.Color.argb(230, 82, 229, 247)
    } else {
        android.graphics.Color.argb(210, 180, 224, 232)
    }
    modePaint.textSize = (refH * 0.046f).coerceIn(13f, 22f)
    val headerY = firstSlotBounds?.let {
        (it.top - modePaint.textSize * 0.65f).coerceIn(modePaint.textSize + 2f, it.top - 4f)
    } ?: (size.height * 0.055f).coerceIn(20f, 34f)
    drawContext.canvas.nativeCanvas.drawText(
        if (isTrueStereo) "TRUE STEREO L/R • VFD VU (RMS)" else "Stereo • VFD VU (RMS)",
        size.width * 0.5f,
        headerY,
        modePaint
    )
}

internal fun DrawScope.drawVfdDialFaceOnly(bounds: Rect) {
    val boxW = bounds.width
    val boxH = bounds.height
    val corner = CornerRadius(min(boxW, boxH) * 0.06f)

    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF131719), Color(0xFF0C0F11), Color(0xFF090C0D)),
            startY = bounds.top,
            endY = bounds.bottom
        ),
        topLeft = Offset(bounds.left, bounds.top),
        size = Size(boxW, boxH),
        cornerRadius = corner
    )
    drawRoundRect(
        color = Color(0xFF1F343A),
        topLeft = Offset(bounds.left, bounds.top),
        size = Size(boxW, boxH),
        cornerRadius = corner,
        style = Stroke(width = 2f)
    )

    val arcR = min(boxW * 0.44f, boxH * 0.72f).coerceAtLeast(36f)
    val pivot = Offset(bounds.center.x, bounds.bottom - boxH * 0.16f)
    val startDeg = 224f
    val endDeg = 316f
    val sweepDeg = endDeg - startDeg
    val zeroFraction = 0.67f
    val zeroDeg = startDeg + sweepDeg * zeroFraction

    val cyanColor = Color(0xFF47D8EC)
    val redZoneColor = Color(0xFFE53816)

    // Left double white arc (-20 to 0 dB)
    val whiteBandOuterR = arcR * 1.015f
    val whiteBandInnerR = arcR * 0.965f
    val whiteStroke = (arcR * 0.015f).coerceIn(1.5f, 3.2f)
    drawArc(
        color = Color(0xFFEAF2F4),
        startAngle = startDeg,
        sweepAngle = zeroDeg - startDeg,
        useCenter = false,
        topLeft = Offset(pivot.x - whiteBandOuterR, pivot.y - whiteBandOuterR),
        size = Size(whiteBandOuterR * 2f, whiteBandOuterR * 2f),
        style = Stroke(width = whiteStroke)
    )
    drawArc(
        color = Color(0xFFEAF2F4),
        startAngle = startDeg,
        sweepAngle = zeroDeg - startDeg,
        useCenter = false,
        topLeft = Offset(pivot.x - whiteBandInnerR, pivot.y - whiteBandInnerR),
        size = Size(whiteBandInnerR * 2f, whiteBandInnerR * 2f),
        style = Stroke(width = whiteStroke)
    )

    // Red-orange solid band (0 to +3 dB)
    val redStroke = (arcR * 0.056f).coerceIn(5f, 12f)
    drawArc(
        color = redZoneColor,
        startAngle = zeroDeg,
        sweepAngle = endDeg - zeroDeg,
        useCenter = false,
        topLeft = Offset(pivot.x - arcR * 0.99f, pivot.y - arcR * 0.99f),
        size = Size(arcR * 1.98f, arcR * 1.98f),
        style = Stroke(width = redStroke)
    )

    val topTicks = listOf(
        0.00f to "20", 0.11f to "10", 0.22f to "7", 0.31f to "5",
        0.43f to "3", 0.51f to "2", 0.59f to "1", 0.67f to "0",
        0.78f to "1", 0.89f to "2", 1.00f to "3"
    )
    val topLabelPaint = AnalogMeterPaints.vfdTopLabel
    topLabelPaint.textSize = (arcR * 0.115f).coerceIn(13f, 26f)
    val innerLabelPaint = AnalogMeterPaints.vfdInnerLabel
    innerLabelPaint.textSize = (arcR * 0.078f).coerceIn(10f, 18f)
    topTicks.forEach { (frac, label) ->
        val deg = startDeg + frac * sweepDeg
        val rad = Math.toRadians(deg.toDouble()).toFloat()
        drawLine(
            color = if (frac > zeroFraction) Color(0xFF420D05) else Color.White.copy(alpha = 0.85f),
            start = Offset(pivot.x + cos(rad) * (arcR * 0.955f), pivot.y + sin(rad) * (arcR * 0.955f)),
            end = Offset(pivot.x + cos(rad) * (arcR * 1.03f), pivot.y + sin(rad) * (arcR * 1.03f)),
            strokeWidth = (arcR * 0.012f).coerceIn(1.2f, 2.6f)
        )
        val txtR = arcR * 1.15f
        drawContext.canvas.nativeCanvas.drawText(
            label,
            pivot.x + cos(rad) * txtR,
            pivot.y + sin(rad) * txtR + topLabelPaint.textSize * 0.34f,
            topLabelPaint
        )
    }

    val minusRad = Math.toRadians((startDeg - 4f).toDouble()).toFloat()
    val plusRad = Math.toRadians((endDeg + 4f).toDouble()).toFloat()
    val signPaintCyan = AnalogMeterPaints.vfdSignCyan
    signPaintCyan.textSize = (arcR * 0.14f).coerceIn(15f, 30f)
    val signPaintRed = AnalogMeterPaints.vfdSignRed
    signPaintRed.textSize = signPaintCyan.textSize
    drawContext.canvas.nativeCanvas.drawText(
        "-",
        pivot.x + cos(minusRad) * (arcR * 1.08f),
        pivot.y + sin(minusRad) * (arcR * 1.08f) + signPaintCyan.textSize * 0.35f,
        signPaintCyan
    )
    drawContext.canvas.nativeCanvas.drawText(
        "+",
        pivot.x + cos(plusRad) * (arcR * 1.10f),
        pivot.y + sin(plusRad) * (arcR * 1.10f) + signPaintRed.textSize * 0.35f,
        signPaintRed
    )

    val pctTicks = listOf(0.13f to "20", 0.27f to "40", 0.41f to "60", 0.54f to "80", 0.67f to "100")
    pctTicks.forEach { (frac, label) ->
        val deg = startDeg + frac * sweepDeg
        val rad = Math.toRadians(deg.toDouble()).toFloat()
        drawLine(
            color = cyanColor.copy(alpha = 0.75f),
            start = Offset(pivot.x + cos(rad) * (arcR * 0.90f), pivot.y + sin(rad) * (arcR * 0.90f)),
            end = Offset(pivot.x + cos(rad) * (arcR * 0.96f), pivot.y + sin(rad) * (arcR * 0.96f)),
            strokeWidth = 1.6f
        )
        drawContext.canvas.nativeCanvas.drawText(
            label,
            pivot.x + cos(rad) * (arcR * 0.81f),
            pivot.y + sin(rad) * (arcR * 0.81f) + innerLabelPaint.textSize * 0.32f,
            innerLabelPaint
        )
    }

    val vuPaint = AnalogMeterPaints.vfdVu
    vuPaint.textSize = (arcR * 0.24f).coerceIn(22f, 52f)
    drawContext.canvas.nativeCanvas.drawText("VU", pivot.x, pivot.y - arcR * 0.44f, vuPaint)

    // Unlit physical Max-VU red LED bezel on upper-right side (near +3 dB max zone)
    drawMaxVuLedHousing(bounds = bounds, isGold = false)
}

private fun DrawScope.drawMaxVuLedHousing(bounds: Rect, isGold: Boolean) {
    val minDim = min(bounds.width, bounds.height)
    val center = Offset(bounds.left + bounds.width * 0.895f, bounds.top + bounds.height * 0.165f)
    val radius = (minDim * 0.034f).coerceIn(5f, 14f)

    // Metallic bezel ring
    drawCircle(
        color = if (isGold) Color(0xFF472900) else Color(0xFF284148),
        radius = radius * 1.24f,
        center = center
    )
    // Recessed dark ruby unlit jewel lens
    drawCircle(
        color = if (isGold) Color(0xFF4A1208) else Color(0xFF3A0A0D),
        radius = radius,
        center = center
    )
    val maxPaint = AnalogMeterPaints.maxLabel
    maxPaint.color = if (isGold) {
        android.graphics.Color.rgb(45, 25, 4)
    } else {
        android.graphics.Color.argb(210, 255, 115, 102)
    }
    maxPaint.textSize = (minDim * 0.052f).coerceIn(8f, 15f)
    drawContext.canvas.nativeCanvas.drawText(
        "MAX",
        center.x,
        center.y + radius * 1.55f + maxPaint.textSize * 0.75f,
        maxPaint
    )
}

private fun DrawScope.drawMaxVuLedLitOverlay(
    bounds: Rect,
    maxLed: Float,
    isGlowPass: Boolean,
    glow: Float
) {
    if (maxLed <= 0.04f) return
    val minDim = min(bounds.width, bounds.height)
    val center = Offset(bounds.left + bounds.width * 0.895f, bounds.top + bounds.height * 0.165f)
    val radius = (minDim * 0.034f).coerceIn(5f, 14f)
    val pulse = 0.38f + 0.62f * (0.5f + 0.5f * sin((System.nanoTime() / 1_000_000_000.0) * 12.5).toFloat())
    val intensity = (maxLed * pulse).coerceIn(0f, 1f)

    if (isGlowPass) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFF2424).copy(alpha = (0.85f * intensity).coerceIn(0f, 1f)),
                    Color(0xFFFF1A1A).copy(alpha = ((0.42f + glow * 0.35f) * intensity).coerceIn(0f, 0.9f)),
                    Color.Transparent
                ),
                center = center,
                radius = radius * 3.8f
            ),
            radius = radius * 3.8f,
            center = center
        )
        return
    }

    // Outer crimson bloom + glowing red jewel + hot white-pink core
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFFF2424).copy(alpha = 0.55f * intensity),
                Color.Transparent
            ),
            center = center,
            radius = radius * 2.8f
        ),
        radius = radius * 2.8f,
        center = center
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFFFE5E2),
                Color(0xFFFF2820),
                Color(0xFFAA0A0A)
            ),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
}

private fun DrawScope.drawSingleVfdVuMeter(
    bounds: Rect,
    channelTag: String,
    needleLevel: Float,
    trailNeedleLevel: Float,
    channelDb: Float,
    maxLed: Float,
    isGlowPass: Boolean,
    glow: Float,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    stereo3dEnabled: Boolean = true
) {
    val boxW = bounds.width
    val boxH = bounds.height

    val arcR = min(boxW * 0.44f, boxH * 0.72f).coerceAtLeast(36f)
    val pivot = Offset(bounds.center.x, bounds.bottom - boxH * 0.16f)
    val startDeg = 224f
    val endDeg = 316f
    val sweepDeg = endDeg - startDeg
    val zeroFraction = 0.67f
    val zeroDeg = startDeg + sweepDeg * zeroFraction

    val redZoneColor = Color(0xFFE53816)
    val needleCyan = Color(0xFF1FE4FF)

    if (isGlowPass) {
        // Glow along red overload band and glowing cyan needle
        drawArc(
            color = redZoneColor.copy(alpha = (0.45f + glow * 0.35f).coerceIn(0f, 0.85f)),
            startAngle = zeroDeg,
            sweepAngle = endDeg - zeroDeg,
            useCenter = false,
            topLeft = Offset(pivot.x - arcR, pivot.y - arcR),
            size = Size(arcR * 2f, arcR * 2f),
            style = Stroke(width = (arcR * 0.068f).coerceIn(5f, 14f))
        )
        val needleDeg = startDeg + needleLevel.coerceIn(0f, 1f) * sweepDeg
        val needleRad = Math.toRadians(needleDeg.toDouble()).toFloat()
        drawLine(
            color = needleCyan.copy(alpha = (0.6f + glow * 0.38f).coerceIn(0f, 1f)),
            start = Offset(pivot.x + cos(needleRad) * (arcR * 0.16f), pivot.y + sin(needleRad) * (arcR * 0.16f)),
            end = Offset(pivot.x + cos(needleRad) * (arcR * 1.07f), pivot.y + sin(needleRad) * (arcR * 1.07f)),
            strokeWidth = (arcR * 0.04f).coerceIn(4f, 10f),
            cap = StrokeCap.Round
        )
        drawMaxVuLedLitOverlay(bounds = bounds, maxLed = maxLed, isGlowPass = true, glow = glow)
        return
    }

    drawVfdDialFaceOnly(bounds)
    drawMaxVuLedLitOverlay(bounds = bounds, maxLed = maxLed, isGlowPass = false, glow = glow)

    // Bright glowing cyan needle with phone-tilt dynamic cast shadow beneath it
    val needleDeg = startDeg + needleLevel.coerceIn(0f, 1f) * sweepDeg
    val needleRad = Math.toRadians(needleDeg.toDouble()).toFloat()
    val nStart = Offset(
        pivot.x + cos(needleRad) * (arcR * 0.14f),
        pivot.y + sin(needleRad) * (arcR * 0.14f)
    )
    val nTip = Offset(
        pivot.x + cos(needleRad) * (arcR * 1.07f),
        pivot.y + sin(needleRad) * (arcR * 1.07f)
    )
    val shadowOffset = StereoTiltMath.computeNeedleShadowOffsetPx(
        gravityX = gravityX,
        gravityY = gravityY,
        arcRadiusPx = arcR,
        stereo3dEnabled = stereo3dEnabled
    )
    val trailDelta = kotlin.math.abs(needleLevel - trailNeedleLevel)
    if (trailDelta > 0.004f) {
        val steps = 3
        for (s in 1..steps) {
            val t = s / (steps + 1f)
            val ghostLvl = trailNeedleLevel + (needleLevel - trailNeedleLevel) * t
            val ghostDeg = startDeg + ghostLvl.coerceIn(0f, 1f) * sweepDeg
            val ghostRad = Math.toRadians(ghostDeg.toDouble()).toFloat()
            val ghostAlpha = (0.09f + t * 0.14f) * (trailDelta * 12f).coerceIn(0.25f, 1f)
            drawLine(
                color = needleCyan.copy(alpha = ghostAlpha),
                start = Offset(pivot.x + cos(ghostRad) * (arcR * 0.16f), pivot.y + sin(ghostRad) * (arcR * 0.16f)),
                end = Offset(pivot.x + cos(ghostRad) * (arcR * 1.05f), pivot.y + sin(ghostRad) * (arcR * 1.05f)),
                strokeWidth = (arcR * 0.030f).coerceIn(3f, 6.5f),
                cap = StrokeCap.Round
            )
        }
    }
    drawLine(
        color = Color.Black.copy(alpha = 0.46f),
        start = nStart + shadowOffset,
        end = nTip + shadowOffset,
        strokeWidth = (arcR * 0.034f).coerceIn(3.8f, 8.0f),
        cap = StrokeCap.Round
    )
    drawLine(
        color = needleCyan.copy(alpha = 0.38f),
        start = nStart,
        end = nTip,
        strokeWidth = (arcR * 0.038f).coerceIn(4.2f, 8.5f),
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color(0xFFA8F7FF),
        start = nStart,
        end = nTip,
        strokeWidth = (arcR * 0.022f).coerceIn(2.6f, 4.8f),
        cap = StrokeCap.Round
    )

    // Bottom stepped dark-teal bezel / pivot housing
    val baseW = arcR * 0.84f
    val baseH = arcR * 0.09f
    drawRoundRect(
        color = Color(0xFF0A4352),
        topLeft = Offset(pivot.x - baseW * 0.5f, pivot.y + arcR * 0.02f),
        size = Size(baseW, baseH),
        cornerRadius = CornerRadius(baseH * 0.5f)
    )
    drawRoundRect(
        color = Color(0xFF0E5C70),
        topLeft = Offset(pivot.x - baseW * 0.24f, pivot.y - baseH * 0.35f),
        size = Size(baseW * 0.48f, baseH * 0.9f),
        cornerRadius = CornerRadius(baseH * 0.45f)
    )

    // Channel + exact dB badge on bottom corners
    val chPaint = AnalogMeterPaints.vfdCh
    chPaint.textSize = (min(boxW, boxH) * 0.09f).coerceIn(13f, 22f)
    drawContext.canvas.nativeCanvas.drawText(
        "$channelTag  ${formatDbReadout(channelDb)}",
        bounds.left + boxW * 0.045f,
        bounds.bottom - boxH * 0.075f,
        chPaint
    )
}

/**
 * Style 28: Warm Golden-Amber WATTS/dB Analog Stereo Meter matching the classic golden meter reference.
 * Portrait: L on top, R on bottom. Landscape: L on left, R on right.
 */
internal fun DrawScope.drawGoldWattsStereoVu(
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
    val stereo = updateStereoRmsState(frame, peaks, intensity, isGlowPass, dtSec, ballistics)
    val slots = computeStereoMeterSlots(size.width, size.height, stereo)
    drawGoldWattsBackgroundAndHeader(stereo.isTrueStereo, isGlowPass, slots.firstOrNull()?.bounds, artVisibility)

    slots.forEach { slot ->
        drawSingleGoldWattsMeter(
            bounds = slot.bounds,
            channelTag = slot.channelTag,
            needleLevel = slot.needleLevel,
            trailNeedleLevel = slot.trailNeedleLevel,
            channelDb = slot.channelDb,
            maxLed = slot.maxLed,
            isGlowPass = isGlowPass,
            glow = glow,
            gravityX = gravityX,
            gravityY = gravityY,
            stereo3dEnabled = stereo3dEnabled
        )
    }
}

internal fun DrawScope.drawGoldWattsBackgroundAndHeader(
    isTrueStereo: Boolean,
    isGlowPass: Boolean,
    firstSlotBounds: Rect? = null,
    artVisibility: Float = 0.40f
) {
    if (isGlowPass) return
    val bgAlpha = if (artVisibility <= 0.005f) 1f else ((1f - artVisibility.coerceIn(0f, 1f)) * 0.28f)
    if (bgAlpha > 0.005f) {
        drawRect(color = Color(0xFF140D04).copy(alpha = bgAlpha))
    }
    val refH = firstSlotBounds?.height ?: (min(size.width, size.height) * 0.45f)
    val modePaint = AnalogMeterPaints.goldMode
    modePaint.color = if (isTrueStereo) {
        android.graphics.Color.argb(235, 255, 214, 92)
    } else {
        android.graphics.Color.argb(215, 240, 198, 120)
    }
    modePaint.textSize = (refH * 0.046f).coerceIn(13f, 22f)
    val headerY = firstSlotBounds?.let {
        (it.top - modePaint.textSize * 0.65f).coerceIn(modePaint.textSize + 2f, it.top - 4f)
    } ?: (size.height * 0.055f).coerceIn(20f, 34f)
    drawContext.canvas.nativeCanvas.drawText(
        if (isTrueStereo) "TRUE STEREO L/R • WATTS / dB (RMS)" else "Stereo • WATTS / dB (RMS)",
        size.width * 0.5f,
        headerY,
        modePaint
    )
}

internal fun DrawScope.drawGoldWattsDialFaceOnly(bounds: Rect) {
    val boxW = bounds.width
    val boxH = bounds.height
    val corner = CornerRadius(min(boxW, boxH) * 0.055f)

    // Warm golden backlight face gradient
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFFFE566), Color(0xFFF3BF24), Color(0xFFD6900A)),
            center = Offset(bounds.center.x, bounds.top + boxH * 0.36f),
            radius = min(boxW, boxH) * 0.92f
        ),
        topLeft = Offset(bounds.left, bounds.top),
        size = Size(boxW, boxH),
        cornerRadius = corner
    )

    // Subtle vintage diffuser dot pattern inside the golden panel (optimized step for 60fps Canvas)
    val dotStep = (min(boxW, boxH) / 14f).coerceIn(12f, 24f)
    val dotR = (dotStep * 0.09f).coerceIn(0.9f, 1.8f)
    var dy = bounds.top + dotStep * 0.6f
    while (dy < bounds.bottom - dotStep * 0.4f) {
        var dx = bounds.left + dotStep * 0.6f
        while (dx < bounds.right - dotStep * 0.4f) {
            drawCircle(
                color = Color(0xFF9A6000).copy(alpha = 0.14f),
                radius = dotR,
                center = Offset(dx, dy)
            )
            dx += dotStep
        }
        dy += dotStep
    }

    drawRoundRect(
        color = Color(0xFF472900),
        topLeft = Offset(bounds.left, bounds.top),
        size = Size(boxW, boxH),
        cornerRadius = corner,
        style = Stroke(width = 3f)
    )

    val arcR = min(boxW * 0.46f, boxH * 0.78f).coerceAtLeast(36f)
    val pivot = Offset(bounds.center.x, bounds.bottom - boxH * 0.04f)
    val startDeg = 223f
    val endDeg = 317f
    val sweepDeg = endDeg - startDeg
    val ink = Color(0xFF1A1104)
    val redAccent = Color(0xFFE63E0E)

    drawLine(
        color = Color(0xFFA87000).copy(alpha = 0.25f),
        start = Offset(pivot.x, bounds.top + boxH * 0.06f),
        end = Offset(pivot.x, pivot.y),
        strokeWidth = 2.5f
    )

    val redZoneStartFrac = 0.58f
    val redZoneEndFrac = 0.88f
    drawArc(
        color = ink,
        startAngle = startDeg,
        sweepAngle = sweepDeg,
        useCenter = false,
        topLeft = Offset(pivot.x - arcR, pivot.y - arcR),
        size = Size(arcR * 2f, arcR * 2f),
        style = Stroke(width = (arcR * 0.025f).coerceIn(2f, 5f))
    )
    drawArc(
        color = redAccent,
        startAngle = startDeg + sweepDeg * redZoneStartFrac,
        sweepAngle = sweepDeg * (redZoneEndFrac - redZoneStartFrac),
        useCenter = false,
        topLeft = Offset(pivot.x - arcR * 0.985f, pivot.y - arcR * 0.985f),
        size = Size(arcR * 1.97f, arcR * 1.97f),
        style = Stroke(width = (arcR * 0.032f).coerceIn(3f, 6f))
    )

    val innerR = arcR * 0.91f
    drawArc(
        color = ink,
        startAngle = startDeg + sweepDeg * 0.04f,
        sweepAngle = sweepDeg * 0.92f,
        useCenter = false,
        topLeft = Offset(pivot.x - innerR, pivot.y - innerR),
        size = Size(innerR * 2f, innerR * 2f),
        style = Stroke(width = (arcR * 0.011f).coerceIn(1.1f, 2.2f))
    )

    val wattTicks = listOf(
        0.02f to "0.01", 0.16f to "0.1", 0.29f to "0.5", 0.40f to "1",
        0.50f to "2", 0.66f to "5", 0.74f to "10", 0.90f to "50", 0.98f to "100"
    )
    val wattLabelPaint = AnalogMeterPaints.goldWattLabel
    wattLabelPaint.textSize = (arcR * 0.095f).coerceIn(11f, 22f)
    wattTicks.forEach { (frac, label) ->
        val deg = startDeg + frac * sweepDeg
        val rad = Math.toRadians(deg.toDouble()).toFloat()
        drawLine(
            color = ink,
            start = Offset(pivot.x + cos(rad) * arcR, pivot.y + sin(rad) * arcR),
            end = Offset(pivot.x + cos(rad) * (arcR * 1.06f), pivot.y + sin(rad) * (arcR * 1.06f)),
            strokeWidth = (arcR * 0.018f).coerceIn(1.6f, 3.2f)
        )
        drawContext.canvas.nativeCanvas.drawText(
            label,
            pivot.x + cos(rad) * (arcR * 1.15f),
            pivot.y + sin(rad) * (arcR * 1.15f) + wattLabelPaint.textSize * 0.34f,
            wattLabelPaint
        )
    }

    val minorFracs = listOf(0.09f, 0.13f, 0.22f, 0.34f, 0.58f, 0.70f, 0.78f, 0.81f, 0.84f, 0.94f)
    minorFracs.forEach { frac ->
        val rad = Math.toRadians((startDeg + frac * sweepDeg).toDouble()).toFloat()
        drawLine(
            color = ink,
            start = Offset(pivot.x + cos(rad) * arcR, pivot.y + sin(rad) * arcR),
            end = Offset(pivot.x + cos(rad) * (arcR * 1.035f), pivot.y + sin(rad) * (arcR * 1.035f)),
            strokeWidth = (arcR * 0.011f).coerceIn(1f, 2f)
        )
    }

    val dbTicks = listOf(
        0.09f to "-30", 0.24f to "-20", 0.38f to "-15", 0.50f to "-10",
        0.61f to "-5", 0.70f to "0", 0.83f to "+5", 0.93f to "+10dB"
    )
    val dbLabelPaint = AnalogMeterPaints.goldDbLabel
    dbLabelPaint.textSize = (arcR * 0.072f).coerceIn(9f, 16f)
    dbTicks.forEach { (frac, label) ->
        val rad = Math.toRadians((startDeg + frac * sweepDeg).toDouble()).toFloat()
        drawCircle(
            color = ink,
            radius = (arcR * 0.012f).coerceIn(1.5f, 3.2f),
            center = Offset(pivot.x + cos(rad) * innerR, pivot.y + sin(rad) * innerR)
        )
        drawContext.canvas.nativeCanvas.drawText(
            label,
            pivot.x + cos(rad) * (innerR * 0.905f),
            pivot.y + sin(rad) * (innerR * 0.905f) + dbLabelPaint.textSize * 0.34f,
            dbLabelPaint
        )
    }

    val wattsPaint = AnalogMeterPaints.goldWattsTitle
    wattsPaint.textSize = (arcR * 0.165f).coerceIn(17f, 36f)
    drawContext.canvas.nativeCanvas.drawText("WATTS", pivot.x, pivot.y - arcR * 0.48f, wattsPaint)

    val stampPaint = AnalogMeterPaints.goldStamp
    stampPaint.textSize = (min(boxW, boxH) * 0.072f).coerceIn(9f, 16f)
    drawContext.canvas.nativeCanvas.drawText(
        "Lm-0019 sa",
        bounds.right - boxW * 0.05f,
        bounds.bottom - boxH * 0.09f,
        stampPaint
    )

    // Unlit physical Max-VU red LED bezel on upper-right side (near 100W/+10dB max stop)
    drawMaxVuLedHousing(bounds = bounds, isGold = true)
}

private fun DrawScope.drawSingleGoldWattsMeter(
    bounds: Rect,
    channelTag: String,
    needleLevel: Float,
    trailNeedleLevel: Float,
    channelDb: Float,
    maxLed: Float,
    isGlowPass: Boolean,
    glow: Float,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    stereo3dEnabled: Boolean = true
) {
    val boxW = bounds.width
    val boxH = bounds.height
    val corner = CornerRadius(min(boxW, boxH) * 0.055f)

    if (isGlowPass) {
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFD84D).copy(alpha = (0.34f + glow * 0.25f).coerceIn(0f, 0.7f)),
                    Color(0xFFD48806).copy(alpha = (0.16f + glow * 0.14f).coerceIn(0f, 0.45f)),
                    Color.Transparent
                ),
                center = bounds.center,
                radius = min(boxW, boxH) * 0.72f
            ),
            topLeft = Offset(bounds.left, bounds.top),
            size = Size(boxW, boxH),
            cornerRadius = corner
        )
        drawMaxVuLedLitOverlay(bounds = bounds, maxLed = maxLed, isGlowPass = true, glow = glow)
        return
    }

    drawGoldWattsDialFaceOnly(bounds)
    drawMaxVuLedLitOverlay(bounds = bounds, maxLed = maxLed, isGlowPass = false, glow = glow)
    val arcR = min(boxW * 0.46f, boxH * 0.78f).coerceAtLeast(36f)
    val pivot = Offset(bounds.center.x, bounds.bottom - boxH * 0.04f)
    val startDeg = 223f
    val endDeg = 317f
    val sweepDeg = endDeg - startDeg

    // Channel + dB readout on bottom-left
    val chPaint = AnalogMeterPaints.goldCh
    chPaint.textSize = (min(boxW, boxH) * 0.085f).coerceIn(11f, 20f)
    drawContext.canvas.nativeCanvas.drawText(
        "$channelTag ${formatDbReadout(channelDb)}",
        bounds.left + boxW * 0.045f,
        bounds.bottom - boxH * 0.085f,
        chPaint
    )

    // Crisp orange-red needle with subtle shadow and smooth motion trail clipped to panel bounds
    val needleDeg = startDeg + needleLevel.coerceIn(0f, 1f) * sweepDeg
    val needleRad = Math.toRadians(needleDeg.toDouble()).toFloat()
    val clipRect = Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(bounds, corner))
    }
    val nStart = Offset(
        pivot.x + cos(needleRad) * (arcR * 0.14f),
        pivot.y + sin(needleRad) * (arcR * 0.14f)
    )
    val nTip = Offset(
        pivot.x + cos(needleRad) * (arcR * 1.07f),
        pivot.y + sin(needleRad) * (arcR * 1.07f)
    )
    val shadowOffset = StereoTiltMath.computeNeedleShadowOffsetPx(
        gravityX = gravityX,
        gravityY = gravityY,
        arcRadiusPx = arcR,
        stereo3dEnabled = stereo3dEnabled
    )
    drawContext.canvas.save()
    drawContext.canvas.clipPath(clipRect)
    val trailDelta = kotlin.math.abs(needleLevel - trailNeedleLevel)
    if (trailDelta > 0.004f) {
        val steps = 3
        for (s in 1..steps) {
            val t = s / (steps + 1f)
            val ghostLvl = trailNeedleLevel + (needleLevel - trailNeedleLevel) * t
            val ghostDeg = startDeg + ghostLvl.coerceIn(0f, 1f) * sweepDeg
            val ghostRad = Math.toRadians(ghostDeg.toDouble()).toFloat()
            val ghostAlpha = (0.08f + t * 0.13f) * (trailDelta * 12f).coerceIn(0.25f, 1f)
            drawLine(
                color = Color(0xFFFF3D00).copy(alpha = ghostAlpha),
                start = Offset(pivot.x + cos(ghostRad) * (arcR * 0.14f), pivot.y + sin(ghostRad) * (arcR * 0.14f)),
                end = Offset(pivot.x + cos(ghostRad) * (arcR * 1.06f), pivot.y + sin(ghostRad) * (arcR * 1.06f)),
                strokeWidth = (arcR * 0.022f).coerceIn(2.2f, 4.4f),
                cap = StrokeCap.Round
            )
        }
    }
    drawLine(
        color = Color.Black.copy(alpha = 0.28f),
        start = nStart + shadowOffset,
        end = nTip + shadowOffset,
        strokeWidth = (arcR * 0.026f).coerceIn(2.6f, 5.4f),
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color(0xFFFF3D00),
        start = nStart,
        end = nTip,
        strokeWidth = (arcR * 0.024f).coerceIn(2.4f, 4.8f),
        cap = StrokeCap.Round
    )

    // Bottom textured brown/amber semi-circle pivot cap
    val capR = (arcR * 0.21f).coerceIn(14f, 34f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFC58218), Color(0xFF7B4A08), Color(0xFF422200)),
            center = Offset(pivot.x, pivot.y - capR * 0.2f),
            radius = capR
        ),
        radius = capR,
        center = pivot
    )
    drawContext.canvas.restore()
}
