package com.example.ui.visualizer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import com.example.model.AudioAnalysisFrame
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private data class StormThemeColors(
    val skyVoid: Color,
    val cloudDeep: Color,
    val cloudMid: Color,
    val cloudLit: Color,
    val pocketGlow: Color,
    val boltHalo: Color,
    val boltMid: Color,
    val boltCore: Color,
    val secondaryArc: Color
)

private fun resolveStormThemeColors(
    style: VisualizerStyle,
    config: VisualizerConfig,
    palette: VisualizerPalette
): StormThemeColors {
    val base = when (style) {
        VisualizerStyle.STORM_VIOLET_ROSE -> StormThemeColors(
            skyVoid = Color(0xFF060412),
            cloudDeep = Color(0xFF130E36),
            cloudMid = Color(0xFF282068),
            cloudLit = Color(0xFF635AA8),
            pocketGlow = Color(0xFFC258A4),
            boltHalo = Color(0xFFE6397A),
            boltMid = Color(0xFFFF7BA6),
            boltCore = Color(0xFFFFFFFF),
            secondaryArc = Color(0xFFFF6E9D)
        )
        VisualizerStyle.STORM_CYBER_BLUE -> StormThemeColors(
            skyVoid = Color(0xFF02060F),
            cloudDeep = Color(0xFF081427),
            cloudMid = Color(0xFF0E2B50),
            cloudLit = Color(0xFF1D629C),
            pocketGlow = Color(0xFF2DC8FF),
            boltHalo = Color(0xFF0099FF),
            boltMid = Color(0xFF5CE1FF),
            boltCore = Color(0xFFFFFFFF),
            secondaryArc = Color(0xFF7CEBFF)
        )
        VisualizerStyle.STORM_EMERALD_VOLT -> StormThemeColors(
            skyVoid = Color(0xFF020905),
            cloudDeep = Color(0xFF061B10),
            cloudMid = Color(0xFF0D3B21),
            cloudLit = Color(0xFF1E7540),
            pocketGlow = Color(0xFF2EFF8A),
            boltHalo = Color(0xFF00E664),
            boltMid = Color(0xFF7BFFAE),
            boltCore = Color(0xFFFFFFFF),
            secondaryArc = Color(0xFF42FF96)
        )
        VisualizerStyle.STORM_MAGMA_PLASMA -> StormThemeColors(
            skyVoid = Color(0xFF0B0414),
            cloudDeep = Color(0xFF240923),
            cloudMid = Color(0xFF5E1133),
            cloudLit = Color(0xFFB3385A),
            pocketGlow = Color(0xFFFF6D48),
            boltHalo = Color(0xFFFF3855),
            boltMid = Color(0xFFFFBF66),
            boltCore = Color(0xFFFFFAF0),
            secondaryArc = Color(0xFF8C7DFF)
        )
        else -> StormThemeColors(
            skyVoid = Color(0xFF04030B),
            cloudDeep = Color(0xFF16103C),
            cloudMid = Color(0xFF3E2672),
            cloudLit = Color(0xFF7B3B75),
            pocketGlow = Color(0xFFA766B8),
            boltHalo = Color(0xFFB388FF),
            boltMid = Color(0xFFFF80AB),
            boltCore = Color(0xFFFFFFFF),
            secondaryArc = Color(0xFF9C7CFF)
        )
    }

    if (config.colorScheme == VisualizerColorScheme.ALBUM_ART) return base

    // Blend user-chosen color palette smoothly when another scheme is explicitly selected
    val p1 = palette.primary.copy(alpha = 1f)
    val p2 = palette.secondary.copy(alpha = 1f)
    return base.copy(
        cloudMid = lerp(base.cloudMid, p1, 0.25f),
        cloudLit = lerp(base.cloudLit, p2, 0.35f),
        pocketGlow = lerp(base.pocketGlow, p1, 0.55f),
        boltHalo = lerp(base.boltHalo, p1, 0.60f),
        boltMid = lerp(base.boltMid, p2, 0.45f),
        secondaryArc = lerp(base.secondaryArc, p2, 0.55f)
    )
}

/**
 * Updates bass-max lightning strike envelope using unused stereo peak slots (peaks[64..66])
 * so every real bass peak spawns a sharp, flickering multi-branch bolt that decays naturally.
 */
private fun resolveBassMaxStrikeState(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    sensitivity: Float,
    isGlowPass: Boolean
): Triple<Float, Int, Float> {
    val sensScale = sensitivity.coerceIn(0.4f, 2.4f)
    val scaledBass = (frame.bass * sensScale * (0.72f + intensity * 0.28f)).coerceIn(0f, 1.4f)
    val scaledBeat = (frame.beatIntensity * (0.75f + intensity * 0.25f)).coerceIn(0f, 1.3f)

    if (peaks.size < 67) {
        val fallbackFlash = if (scaledBass >= 0.72f || scaledBeat >= 0.76f) 0.95f else 0f
        return Triple(fallbackFlash, 1, scaledBass.coerceIn(0f, 1f))
    }

    if (!isGlowPass) {
        val adaptiveCeiling = max(0.62f, peaks[64] * 0.994f)
        peaks[64] = max(adaptiveCeiling, scaledBass).coerceIn(0.62f, 1.25f)

        val hitMaxBass = scaledBass >= 0.72f ||
            (scaledBass >= 0.58f && scaledBass >= peaks[64] * 0.92f) ||
            scaledBeat >= 0.78f

        val prevFlash = peaks[65].coerceIn(0f, 1f)
        if (hitMaxBass) {
            if (prevFlash < 0.35f) {
                peaks[66] = (peaks[66] + 1f) % 10000f
            }
            peaks[65] = max(prevFlash, min(1f, max(scaledBass, scaledBeat)))
        } else {
            peaks[65] = (prevFlash - 0.075f).coerceAtLeast(0f)
        }
    }

    val flash = if (peaks[65] > 0.01f) {
        peaks[65].coerceIn(0f, 1f)
    } else if (scaledBass >= 0.72f || scaledBeat >= 0.76f) {
        max(scaledBass, scaledBeat).coerceIn(0f, 1f)
    } else {
        0f
    }
    val seed = peaks[66].toInt().coerceAtLeast(1)
    return Triple(flash, seed, scaledBass.coerceIn(0f, 1f))
}

internal fun DrawScope.drawLightningStormVisualizer(
    style: VisualizerStyle,
    frame: AudioAnalysisFrame,
    config: VisualizerConfig,
    palette: VisualizerPalette,
    phase: Float,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean
) {
    val w = size.width
    val h = size.height
    if (w <= 2f || h <= 2f) return

    val theme = resolveStormThemeColors(style, config, palette)
    val (strikeFlash, strikeSeed, bassEnergy) = resolveBassMaxStrikeState(
        frame = frame,
        peaks = peaks,
        intensity = intensity,
        sensitivity = config.sensitivity,
        isGlowPass = isGlowPass
    )

    val bAlpha = config.brightness.coerceIn(0.25f, 1f) * config.transparency.coerceIn(0.25f, 1f)
    val midEnergy = (frame.mid * intensity).coerceIn(0f, 1f)

    // 1. Storm night base + drifting cumulus cloud banks
    if (!isGlowPass) {
        drawRect(color = theme.skyVoid.copy(alpha = 0.88f * bAlpha))
    }

    val cloudDrift = phase * 0.18f
    val cloudCount = 18
    for (i in 0 until cloudCount) {
        val h1 = hashFloat(i * 17 + 3)
        val h2 = hashFloat(i * 31 + 11)
        val h3 = hashFloat(i * 47 + 23)
        val cx = w * ((h1 + 0.09f * sin(cloudDrift + i * 0.75f)).coerceIn(-0.15f, 1.15f))
        val cy = h * ((h2 + 0.06f * cos(cloudDrift * 0.8f + i * 1.1f)).coerceIn(-0.12f, 1.12f))
        val r = max(w, h) * (0.24f + h3 * 0.26f)

        val proximityGlow = when (style) {
            VisualizerStyle.STORM_VIOLET_ROSE -> if (h1 < 0.45f && h2 < 0.48f) 0.55f else 0.28f
            VisualizerStyle.STORM_CYBER_BLUE -> if (absDiff(h1 + h2, 1f) < 0.4f) 0.52f else 0.16f
            VisualizerStyle.STORM_EMERALD_VOLT -> if (h1 > 0.35f) 0.48f else 0.22f
            VisualizerStyle.STORM_MAGMA_PLASMA -> if (absDiff(h1, 1f - h2) < 0.38f) 0.62f else 0.20f
            else -> 0.3f
        }

        val cloudLightMix = (0.14f + midEnergy * 0.22f + strikeFlash * proximityGlow * 0.68f).coerceIn(0f, 0.95f)
        val cInner = lerp(theme.cloudMid, theme.cloudLit, cloudLightMix)
        val cOuter = lerp(theme.cloudDeep, theme.cloudMid, cloudLightMix * 0.45f)
        val cloudAlpha = ((if (isGlowPass) 0.32f else 0.46f) + strikeFlash * 0.22f) * bAlpha

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    cInner.copy(alpha = cloudAlpha.coerceIn(0f, 0.88f)),
                    cOuter.copy(alpha = (cloudAlpha * 0.58f).coerceIn(0f, 0.65f)),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = r
            ),
            radius = r,
            center = Offset(cx, cy)
        )
    }

    // Backlit storm pocket flash behind lightning origin when bass hits max (or low simmer on mid)
    val ambientPocketAlpha = (0.10f + midEnergy * 0.14f + bassEnergy * 0.14f + strikeFlash * 0.52f) * bAlpha
    if (ambientPocketAlpha > 0.02f) {
        val pocketCenters = when (style) {
            VisualizerStyle.STORM_VIOLET_ROSE -> listOf(
                Offset(w * 0.38f, h * 0.22f),
                Offset(w * 0.64f, h * 0.46f)
            )
            VisualizerStyle.STORM_CYBER_BLUE -> listOf(
                Offset(w * 0.82f, h * 0.18f),
                Offset(w * 0.55f, h * 0.52f),
                Offset(w * 0.32f, h * 0.78f)
            )
            VisualizerStyle.STORM_EMERALD_VOLT -> listOf(
                Offset(w * 0.62f, h * 0.28f),
                Offset(w * 0.35f, h * 0.72f)
            )
            else -> listOf(
                Offset(w * 0.78f, h * 0.22f),
                Offset(w * 0.46f, h * 0.55f),
                Offset(w * 0.24f, h * 0.80f)
            )
        }
        pocketCenters.forEachIndexed { idx, center ->
            val pRad = max(w, h) * (0.34f + idx * 0.05f + strikeFlash * 0.18f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        theme.pocketGlow.copy(alpha = (ambientPocketAlpha * (if (isGlowPass) 0.75f else 0.55f)).coerceIn(0f, 0.85f)),
                        theme.cloudLit.copy(alpha = (ambientPocketAlpha * 0.28f).coerceIn(0f, 0.45f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = pRad
                ),
                radius = pRad,
                center = center
            )
        }
    }

    // 2. Lightning Bolts when bass hits max (plus subtle intra-cloud static whisper between strikes)
    val shimmer = 0.78f + 0.22f * sin(phase * 34f)
    val boltAlpha = if (strikeFlash > 0.03f) {
        (strikeFlash * shimmer * bAlpha).coerceIn(0f, 1f)
    } else if (bassEnergy > 0.45f) {
        // Subtle distant intra-cloud charge arc building toward max bass
        ((bassEnergy - 0.45f) * 0.36f * bAlpha).coerceIn(0f, 0.16f)
    } else {
        0f
    }

    if (boltAlpha > 0.015f) {
        val activeSeed = if (strikeFlash > 0.03f) strikeSeed else (phase * 1.4f).toInt()
        when (style) {
            VisualizerStyle.STORM_VIOLET_ROSE -> drawVioletRoseStrikeBolts(
                w = w,
                h = h,
                seed = activeSeed,
                alpha = boltAlpha,
                theme = theme,
                isGlowPass = isGlowPass
            )
            VisualizerStyle.STORM_CYBER_BLUE -> drawCyberBlueCloudArcs(
                w = w,
                h = h,
                seed = activeSeed,
                alpha = boltAlpha,
                theme = theme,
                isGlowPass = isGlowPass
            )
            VisualizerStyle.STORM_EMERALD_VOLT -> drawEmeraldVoltCanopyBolts(
                w = w,
                h = h,
                seed = activeSeed,
                alpha = boltAlpha,
                theme = theme,
                isGlowPass = isGlowPass
            )
            VisualizerStyle.STORM_MAGMA_PLASMA -> drawMagmaPlasmaRiftBolts(
                w = w,
                h = h,
                seed = activeSeed,
                alpha = boltAlpha,
                theme = theme,
                isGlowPass = isGlowPass
            )
            else -> Unit
        }
    }
}

private fun DrawScope.drawVioletRoseStrikeBolts(
    w: Float,
    h: Float,
    seed: Int,
    alpha: Float,
    theme: StormThemeColors,
    isGlowPass: Boolean
) {
    val jitter = (hashFloat(seed * 73 + 5) - 0.5f) * 0.14f
    val mainStart = Offset(w * (0.94f - jitter * 0.5f), h * 0.02f)
    val mainEnd = Offset(w * (0.28f + jitter), h * 0.99f)
    val mainPts = buildJaggedBoltPoints(
        start = mainStart,
        end = mainEnd,
        steps = 22,
        displacementRatio = 0.13f,
        seed = seed * 19 + 1
    )
    strokeBoltChain(mainPts, primaryWidth = 4.6f, alpha = alpha, theme = theme, isGlowPass = isGlowPass)

    // Radiating secondary storm branches matching image 1
    val branchIndices = listOf(4, 7, 10, 14, 17)
    val branchTargets = listOf(
        Offset(w * 0.18f, h * 0.36f),
        Offset(w * 0.94f, h * 0.42f),
        Offset(w * 0.88f, h * 0.72f),
        Offset(w * 0.96f, h * 0.88f),
        Offset(w * 0.06f, h * 0.84f)
    )
    branchIndices.forEachIndexed { bIdx, ptIdx ->
        val origin = mainPts.getOrElse(ptIdx) { mainStart }
        val target = branchTargets[bIdx]
        val subPts = buildJaggedBoltPoints(
            start = origin,
            end = target,
            steps = 12,
            displacementRatio = 0.16f,
            seed = seed * 41 + bIdx * 13 + 7
        )
        strokeBoltChain(
            points = subPts,
            primaryWidth = 2.0f,
            alpha = alpha * 0.82f,
            theme = theme,
            isGlowPass = isGlowPass
        )
        // Fine sub-twigs
        val midOrigin = subPts.getOrNull(subPts.size / 2) ?: origin
        val twigEnd = Offset(
            (midOrigin.x + (hashFloat(seed + bIdx * 29) - 0.5f) * w * 0.24f).coerceIn(0f, w),
            (midOrigin.y + h * (0.08f + hashFloat(seed + bIdx * 37) * 0.14f)).coerceIn(0f, h)
        )
        val twigPts = buildJaggedBoltPoints(midOrigin, twigEnd, steps = 7, displacementRatio = 0.18f, seed = seed * 59 + bIdx)
        strokeBoltChain(twigPts, primaryWidth = 1.1f, alpha = alpha * 0.56f, theme = theme, isGlowPass = isGlowPass)
    }
}

private fun DrawScope.drawCyberBlueCloudArcs(
    w: Float,
    h: Float,
    seed: Int,
    alpha: Float,
    theme: StormThemeColors,
    isGlowPass: Boolean
) {
    // Interconnected spider-web arcs threading through dark clouds (matching image 2)
    val arcs = listOf(
        Offset(w * 0.22f, h * 0.14f) to Offset(w * 0.56f, h * 0.45f),
        Offset(w * 0.56f, h * 0.45f) to Offset(w * 0.76f, h * 0.64f),
        Offset(w * 0.10f, h * 0.68f) to Offset(w * 0.34f, h * 0.84f),
        Offset(w * 0.50f, h * 0.86f) to Offset(w * 0.66f, h * 0.99f)
    )
    arcs.forEachIndexed { idx, (start, end) ->
        val jx = (hashFloat(seed * 31 + idx) - 0.5f) * w * 0.08f
        val jy = (hashFloat(seed * 47 + idx) - 0.5f) * h * 0.06f
        val pts = buildJaggedBoltPoints(
            start = Offset((start.x + jx).coerceIn(0f, w), (start.y + jy).coerceIn(0f, h)),
            end = Offset((end.x + jx * 0.5f).coerceIn(0f, w), (end.y + jy * 0.5f).coerceIn(0f, h)),
            steps = 14,
            displacementRatio = 0.19f,
            seed = seed * 29 + idx * 17
        )
        strokeBoltChain(
            points = pts,
            primaryWidth = if (idx < 2) 3.0f else 2.2f,
            alpha = alpha * (if (idx < 2) 0.95f else 0.78f),
            theme = theme,
            isGlowPass = isGlowPass
        )
        // Spider twigs
        val pivot = pts[pts.size / 2]
        val twigEnd = Offset(
            (pivot.x + (hashFloat(seed * 67 + idx) - 0.5f) * w * 0.26f).coerceIn(0f, w),
            (pivot.y + (hashFloat(seed * 89 + idx) - 0.4f) * h * 0.20f).coerceIn(0f, h)
        )
        val twig = buildJaggedBoltPoints(pivot, twigEnd, steps = 8, displacementRatio = 0.20f, seed = seed * 97 + idx)
        strokeBoltChain(twig, primaryWidth = 1.3f, alpha = alpha * 0.64f, theme = theme, isGlowPass = isGlowPass)
    }
}

private fun DrawScope.drawEmeraldVoltCanopyBolts(
    w: Float,
    h: Float,
    seed: Int,
    alpha: Float,
    theme: StormThemeColors,
    isGlowPass: Boolean
) {
    // High-voltage green canopy & twin jagged trunks (matching image 3)
    val jitter = (hashFloat(seed * 53 + 9) - 0.5f) * 0.10f
    val main1 = buildJaggedBoltPoints(
        start = Offset(w * (0.82f + jitter), 0f),
        end = Offset(w * (0.44f - jitter), h * 0.52f),
        steps = 16,
        displacementRatio = 0.16f,
        seed = seed * 17 + 3
    )
    val main2 = buildJaggedBoltPoints(
        start = Offset(w * (0.46f + jitter), h * 0.75f),
        end = Offset(w * (0.14f - jitter), h),
        steps = 12,
        displacementRatio = 0.15f,
        seed = seed * 37 + 11
    )
    strokeBoltChain(main1, primaryWidth = 4.2f, alpha = alpha, theme = theme, isGlowPass = isGlowPass)
    strokeBoltChain(main2, primaryWidth = 3.8f, alpha = alpha * 0.94f, theme = theme, isGlowPass = isGlowPass)

    val forkTargets = listOf(
        main1[3] to Offset(w * 0.04f, h * 0.06f),
        main1[6] to Offset(w * 0.16f, h * 0.44f),
        main1[9] to Offset(w * 0.96f, h * 0.34f),
        main1[11] to Offset(w * 0.72f, h * 0.96f),
        main2[4] to Offset(w * 0.02f, h * 0.62f),
        main2[7] to Offset(w * 0.56f, h * 0.98f)
    )
    forkTargets.forEachIndexed { idx, (origin, end) ->
        val fPts = buildJaggedBoltPoints(origin, end, steps = 11, displacementRatio = 0.18f, seed = seed * 61 + idx * 19)
        strokeBoltChain(fPts, primaryWidth = 1.7f, alpha = alpha * 0.75f, theme = theme, isGlowPass = isGlowPass)
    }
}

private fun DrawScope.drawMagmaPlasmaRiftBolts(
    w: Float,
    h: Float,
    seed: Int,
    alpha: Float,
    theme: StormThemeColors,
    isGlowPass: Boolean
) {
    // Blazing crimson-gold plasma lightning splitting diagonal nebula rift (matching image 4)
    val j = (hashFloat(seed * 41 + 2) - 0.5f) * 0.10f
    val primaryPts = buildJaggedBoltPoints(
        start = Offset(w * (0.96f - j * 0.4f), h * 0.01f),
        end = Offset(w * (0.12f + j), h * 0.99f),
        steps = 24,
        displacementRatio = 0.13f,
        seed = seed * 23 + 5
    )
    strokeBoltChain(primaryPts, primaryWidth = 5.4f, alpha = alpha, theme = theme, isGlowPass = isGlowPass)

    val warmForks = listOf(
        primaryPts[6] to Offset(w * 0.10f, h * 0.18f),
        primaryPts[11] to Offset(w * 0.92f, h * 0.52f),
        primaryPts[16] to Offset(w * 0.04f, h * 0.72f)
    )
    warmForks.forEachIndexed { idx, (origin, end) ->
        val pts = buildJaggedBoltPoints(origin, end, steps = 10, displacementRatio = 0.16f, seed = seed * 71 + idx * 11)
        strokeBoltChain(pts, primaryWidth = 2.1f, alpha = alpha * 0.78f, theme = theme, isGlowPass = isGlowPass)
    }

    // Cool violet-blue counter arc in lower-right corner (as seen in image 4)
    val coolOrigin = primaryPts[14]
    val coolPts = buildJaggedBoltPoints(
        start = coolOrigin,
        end = Offset(w * 0.94f, h * 0.95f),
        steps = 12,
        displacementRatio = 0.15f,
        seed = seed * 83 + 19
    )
    val coolTheme = theme.copy(
        boltHalo = theme.secondaryArc,
        boltMid = lerp(theme.secondaryArc, Color.White, 0.48f),
        boltCore = Color(0xFFF0EEFF)
    )
    strokeBoltChain(coolPts, primaryWidth = 2.0f, alpha = alpha * 0.72f, theme = coolTheme, isGlowPass = isGlowPass)
}

private fun DrawScope.strokeBoltChain(
    points: List<Offset>,
    primaryWidth: Float,
    alpha: Float,
    theme: StormThemeColors,
    isGlowPass: Boolean
) {
    if (points.size < 2 || alpha <= 0.01f) return
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (i in 1 until points.size) {
            lineTo(points[i].x, points[i].y)
        }
    }
    if (isGlowPass) {
        drawPath(
            path = path,
            color = theme.boltHalo.copy(alpha = (alpha * 0.72f).coerceIn(0f, 1f)),
            style = Stroke(width = primaryWidth * 4.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = path,
            color = theme.boltMid.copy(alpha = (alpha * 0.55f).coerceIn(0f, 1f)),
            style = Stroke(width = primaryWidth * 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    } else {
        drawPath(
            path = path,
            color = theme.boltHalo.copy(alpha = (alpha * 0.45f).coerceIn(0f, 1f)),
            style = Stroke(width = primaryWidth * 2.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = path,
            color = theme.boltMid.copy(alpha = (alpha * 0.88f).coerceIn(0f, 1f)),
            style = Stroke(width = primaryWidth * 1.35f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = path,
            color = theme.boltCore.copy(alpha = alpha.coerceIn(0f, 1f)),
            style = Stroke(width = (primaryWidth * 0.56f).coerceAtLeast(1.1f), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

private fun buildJaggedBoltPoints(
    start: Offset,
    end: Offset,
    steps: Int,
    displacementRatio: Float,
    seed: Int
): List<Offset> {
    val count = steps.coerceAtLeast(4)
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
    val nx = -dy / len
    val ny = dx / len

    return List(count + 1) { idx ->
        val t = idx.toFloat() / count.toFloat()
        if (idx == 0) {
            start
        } else if (idx == count) {
            end
        } else {
            val env = sin(t * PI).toFloat()
            val n1 = hashFloat(seed * 131 + idx * 37) * 2f - 1f
            val n2 = (hashFloat(seed * 257 + idx * 71) * 2f - 1f) * 0.5f
            val offsetMag = (n1 * 0.75f + n2 * 0.45f) * len * displacementRatio * (0.45f + 0.55f * env)
            val alongJitter = (hashFloat(seed * 97 + idx * 19) - 0.5f) * (len / count) * 0.4f
            Offset(
                x = start.x + dx * t + nx * offsetMag + (dx / len) * alongJitter,
                y = start.y + dy * t + ny * offsetMag + (dy / len) * alongJitter
            )
        }
    }
}

/**
 * Volumetric swirling purple-magenta nebula smoke visualizer inspired by the attached smoke GIF.
 * Preserves deep obsidian negative space while layered translucent smoke plumes billow and glow to audio.
 */
internal fun DrawScope.drawNebulaSmokeVisualizer(
    frame: AudioAnalysisFrame,
    config: VisualizerConfig,
    palette: VisualizerPalette,
    phase: Float,
    intensity: Float,
    isGlowPass: Boolean
) {
    val w = size.width
    val h = size.height
    if (w <= 2f || h <= 2f) return

    val bAlpha = config.brightness.coerceIn(0.25f, 1f) * config.transparency.coerceIn(0.25f, 1f)
    val bassBoost = (frame.bass * intensity).coerceIn(0f, 1.4f)
    val midBoost = (frame.mid * intensity).coerceIn(0f, 1.4f)
    val rmsBoost = (frame.rms * intensity).coerceIn(0f, 1.4f)
    val beatBoost = (frame.beatIntensity * intensity).coerceIn(0f, 1.3f)

    // Signature GIF smoke colors: deep indigo-violet, royal plum, dusty rose-magenta, soft lavender wisp
    val baseIndigo = Color(0xFF17134A)
    val baseViolet = Color(0xFF422C82)
    val baseMagenta = Color(0xFF833A6D)
    val baseWisp = Color(0xFFA778B8)

    val usePaletteBlend = config.colorScheme != VisualizerColorScheme.ALBUM_ART
    val p1 = palette.primary.copy(alpha = 1f)
    val p2 = palette.secondary.copy(alpha = 1f)
    val cIndigo = if (usePaletteBlend) lerp(baseIndigo, p1, 0.35f) else baseIndigo
    val cViolet = if (usePaletteBlend) lerp(baseViolet, p1, 0.55f) else baseViolet
    val cMagenta = if (usePaletteBlend) lerp(baseMagenta, p2, 0.60f) else baseMagenta
    val cWisp = if (usePaletteBlend) lerp(baseWisp, palette.highlight.copy(alpha = 1f), 0.55f) else baseWisp

    if (!isGlowPass) {
        drawRect(color = Color(0xFF020105))
    }

    val motionTime = phase * (0.45f + rmsBoost * 0.25f)

    // 1. Broad drifting indigo/violet ambient smoke body concentrated right/bottom like the reference GIF
    val smokePuffs = 26
    for (i in 0 until smokePuffs) {
        val h1 = hashFloat(i * 19 + 7)
        val h2 = hashFloat(i * 37 + 13)
        val h3 = hashFloat(i * 59 + 29)
        val bandMag = frame.spectrum.getOrElse((i * 2) % frame.spectrum.size) { 0.35f } * intensity

        // Bias primary smoke body slightly toward center-right & lower half, leaving deep dark upper-left void
        val anchorX = 0.22f + h1 * 0.72f
        val anchorY = 0.24f + h2 * 0.66f
        val driftX = 0.08f * sin(motionTime * (0.55f + h3 * 0.45f) + i * 0.9f)
        val driftY = 0.07f * cos(motionTime * (0.48f + h1 * 0.40f) + i * 1.3f) - (bassBoost * 0.03f * h3)

        val cx = w * (anchorX + driftX)
        val cy = h * (anchorY + driftY)
        val radius = max(w, h) * (0.14f + h3 * 0.24f) * (0.94f + bandMag * 0.20f + beatBoost * 0.08f)

        val coreColor = when {
            i % 4 == 0 -> cMagenta
            i % 3 == 0 -> cWisp
            i % 2 == 0 -> cViolet
            else -> cIndigo
        }
        val baseLayerAlpha = when {
            i % 4 == 0 -> 0.17f + midBoost * 0.16f + beatBoost * 0.10f
            i % 3 == 0 -> 0.12f + rmsBoost * 0.15f + bassBoost * 0.12f
            else -> 0.18f + bassBoost * 0.14f
        } * (if (isGlowPass) 0.72f else 0.92f) * bAlpha

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    coreColor.copy(alpha = baseLayerAlpha.coerceIn(0.02f, 0.56f)),
                    lerp(coreColor, cIndigo, 0.55f).copy(alpha = (baseLayerAlpha * 0.46f).coerceIn(0.01f, 0.32f)),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = radius.coerceAtLeast(12f)
            ),
            radius = radius.coerceAtLeast(12f),
            center = Offset(cx, cy)
        )
    }

    // 2. Curling billowing smoke tendrils / wisps twisting gently to audio spectrum
    val tendrilCount = 7
    for (tIdx in 0 until tendrilCount) {
        val ratio = tIdx.toFloat() / tendrilCount
        val startX = w * (0.35f + ratio * 0.45f + 0.05f * sin(motionTime + tIdx))
        val startY = h * (0.88f - ratio * 0.18f)
        val endX = w * (0.58f + 0.24f * cos(motionTime * 0.65f + tIdx * 1.4f))
        val endY = h * (0.20f + ratio * 0.32f + 0.06f * sin(motionTime * 0.8f + tIdx))

        val path = Path().apply {
            moveTo(startX, startY)
            val ctrlX1 = lerpF(startX, endX, 0.35f) + w * 0.14f * sin(motionTime * 0.9f + tIdx * 1.7f)
            val ctrlY1 = lerpF(startY, endY, 0.35f) - h * 0.08f * cos(motionTime + tIdx)
            val ctrlX2 = lerpF(startX, endX, 0.72f) - w * 0.12f * cos(motionTime * 0.75f + tIdx * 2.1f)
            val ctrlY2 = lerpF(startY, endY, 0.72f) + h * 0.06f * sin(motionTime * 1.1f + tIdx)
            cubicTo(ctrlX1, ctrlY1, ctrlX2, ctrlY2, endX, endY)
        }

        val wispColor = if (tIdx % 2 == 0) cMagenta else cWisp
        val wispAlpha = ((0.065f + midBoost * 0.085f + beatBoost * 0.07f) * (if (isGlowPass) 1.15f else 0.78f) * bAlpha)
            .coerceIn(0.01f, 0.34f)
        val strokeW = max(w, h) * (0.045f + ratio * 0.04f) * (0.9f + bassBoost * 0.22f)

        drawPath(
            path = path,
            color = wispColor.copy(alpha = wispAlpha),
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

private fun hashFloat(n: Int): Float {
    var x = n * 374761393 + 668265263
    x = (x xor (x ushr 13)) * 1274126177
    val masked = (x xor (x ushr 16)) and 0x7FFFFFFF
    return (masked % 10000) / 10000f
}

private fun absDiff(a: Float, b: Float): Float = if (a > b) a - b else b - a

private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t
