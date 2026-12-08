package com.example.ui.lyrics

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.example.model.LyricVisualEffect
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

data class LyricEffectAppearance(
    val textColor: Color,
    val shadowColor: Color,
    val shadowBlur: Float,
    val castTint: Color,
    val castSecondaryTint: Color
)

fun resolveLyricEffectAppearance(
    effect: LyricVisualEffect,
    baseTextColor: Color,
    baseShadowColor: Color,
    isAutoColor: Boolean
): LyricEffectAppearance {
    return when (effect) {
        LyricVisualEffect.NONE -> LyricEffectAppearance(
            textColor = baseTextColor,
            shadowColor = baseShadowColor,
            shadowBlur = 14f,
            castTint = baseShadowColor,
            castSecondaryTint = baseShadowColor
        )
        LyricVisualEffect.FIRE -> LyricEffectAppearance(
            textColor = if (isAutoColor) lerp(baseTextColor, Color(0xFFFFEE93), 0.48f) else baseTextColor,
            shadowColor = Color(0xFFFF5722),
            shadowBlur = 28f,
            castTint = Color(0xFFFF6D00),
            castSecondaryTint = Color(0xFFFFD54F)
        )
        LyricVisualEffect.WATER_DROP -> LyricEffectAppearance(
            textColor = if (isAutoColor) lerp(baseTextColor, Color(0xFFB3E5FC), 0.42f) else baseTextColor,
            shadowColor = Color(0xFF00B0FF),
            shadowBlur = 24f,
            castTint = Color(0xFF00B0FF),
            castSecondaryTint = Color(0xFF80D8FF)
        )
        LyricVisualEffect.FROZEN -> LyricEffectAppearance(
            textColor = if (isAutoColor) lerp(baseTextColor, Color(0xFFE0F7FA), 0.58f) else baseTextColor,
            shadowColor = Color(0xFF26C6DA),
            shadowBlur = 26f,
            castTint = Color(0xFF4DD0E1),
            castSecondaryTint = Color(0xFFFFFFFF)
        )
        LyricVisualEffect.SMOKE -> LyricEffectAppearance(
            textColor = if (isAutoColor) lerp(baseTextColor, Color(0xFFF5F7F8), 0.40f) else baseTextColor,
            shadowColor = Color(0xFF90A4AE),
            shadowBlur = 30f,
            castTint = Color(0xFF78909C),
            castSecondaryTint = Color(0xFFCFD8DC)
        )
        LyricVisualEffect.MIST -> LyricEffectAppearance(
            textColor = if (isAutoColor) lerp(baseTextColor, Color(0xFFFFFFFF), 0.52f) else baseTextColor,
            shadowColor = Color(0xFFE1F5FE),
            shadowBlur = 32f,
            castTint = Color(0xFFB0BEC5),
            castSecondaryTint = Color(0xFFFFFFFF)
        )
    }
}

/**
 * Casts an atmospheric silhouette shadow shaped identically to the lyric letters directly behind
 * the foreground text so each effect radiates visually as a shadow of the typography itself.
 */
@Composable
fun LyricCastShadowText(
    text: String,
    style: TextStyle,
    effect: LyricVisualEffect,
    appearance: LyricEffectAppearance,
    maxLines: Int,
    modifier: Modifier = Modifier,
    alphaMultiplier: Float = 1f
) {
    if (effect == LyricVisualEffect.NONE || alphaMultiplier <= 0.01f) return

    val infinite = rememberInfiniteTransition(label = "lyricCastShadow")
    val phaseState = infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "castPhase"
    )

    val (baseDx1, baseDy1, a1, blur1) = when (effect) {
        LyricVisualEffect.FIRE -> Quad(2.5f, 7f, 0.82f, 26f)
        LyricVisualEffect.WATER_DROP -> Quad(1.8f, 9f, 0.72f, 22f)
        LyricVisualEffect.FROZEN -> Quad(0f, 6f, 0.80f, 24f)
        LyricVisualEffect.SMOKE -> Quad(4.5f, -7f, 0.72f, 30f)
        LyricVisualEffect.MIST -> Quad(5.0f, -4f, 0.68f, 34f)
        LyricVisualEffect.NONE -> Quad(0f, 0f, 0f, 0f)
    }

    val (baseDx2, baseDy2, a2, blur2) = when (effect) {
        LyricVisualEffect.FIRE -> Quad(-2.0f, -6f, 0.56f, 34f)
        LyricVisualEffect.WATER_DROP -> Quad(-1.5f, 13f, 0.42f, 28f)
        LyricVisualEffect.FROZEN -> Quad(0f, -3f, 0.50f, 20f)
        LyricVisualEffect.SMOKE -> Quad(-5.5f, -13f, 0.46f, 38f)
        LyricVisualEffect.MIST -> Quad(-6.0f, 5f, 0.44f, 40f)
        LyricVisualEffect.NONE -> Quad(0f, 0f, 0f, 0f)
    }

    // Secondary outer cast silhouette
    Text(
        text = text,
        style = style.copy(
            shadow = Shadow(
                color = appearance.castSecondaryTint.copy(alpha = (a2 * alphaMultiplier).coerceIn(0f, 1f)),
                offset = Offset(baseDx2 * 0.4f, baseDy2 * 0.4f),
                blurRadius = blur2
            )
        ),
        textAlign = TextAlign.Center,
        color = appearance.castSecondaryTint.copy(alpha = (a2 * 0.72f * alphaMultiplier).coerceIn(0f, 1f)),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.graphicsLayer {
            val p = phaseState.value
            val wave = sin(p * 2.0 * PI).toFloat()
            val cosWave = cos(p * 2.0 * PI).toFloat()
            translationX = when (effect) {
                LyricVisualEffect.FROZEN -> 0f
                else -> baseDx2 * wave
            }
            translationY = when (effect) {
                LyricVisualEffect.FIRE -> baseDy2 - cosWave * 2f
                else -> baseDy2
            }
            if (effect == LyricVisualEffect.SMOKE || effect == LyricVisualEffect.MIST) {
                scaleX = 1.03f
                scaleY = 1.04f
            }
        }
    )

    // Primary crisp cast silhouette right behind the text
    Text(
        text = text,
        style = style.copy(
            shadow = Shadow(
                color = appearance.castTint.copy(alpha = (a1 * alphaMultiplier).coerceIn(0f, 1f)),
                offset = Offset(baseDx1 * 0.4f, baseDy1 * 0.4f),
                blurRadius = blur1
            )
        ),
        textAlign = TextAlign.Center,
        color = appearance.castTint.copy(alpha = (a1 * 0.85f * alphaMultiplier).coerceIn(0f, 1f)),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.graphicsLayer {
            val p = phaseState.value
            val wave = sin(p * 2.0 * PI).toFloat()
            val cosWave = cos(p * 2.0 * PI).toFloat()
            translationX = when (effect) {
                LyricVisualEffect.FROZEN -> 0f
                else -> baseDx1 * wave
            }
            translationY = when (effect) {
                LyricVisualEffect.FIRE -> baseDy1 - wave * 2.5f
                LyricVisualEffect.WATER_DROP -> baseDy1 + cosWave * 1.5f
                LyricVisualEffect.SMOKE -> baseDy1 - cosWave * 2.5f
                LyricVisualEffect.MIST -> baseDy1 + cosWave * 2f
                else -> baseDy1
            }
        }
    )
}

private data class Quad(val dx: Float, val dy: Float, val alpha: Float, val blur: Float)

/**
 * Renders a high-contrast atmospheric effect tightly localized around the active lyric text box:
 * - Fire burns/scorches right under the letters while visible flames/sparks lick off the text.
 * - Frozen crystallizes/freezes the surface directly beneath the letters for a short burst.
 * - Water Drop sits the text over water, sending crisp elliptical ripples outward beneath the letters.
 * - Smoke & Mist curl closely off the active text AND show the previous lyric's smoke/mist rising upward and fading out.
 */
@Composable
fun LyricTextEffectAura(
    effect: LyricVisualEffect,
    lineKey: String,
    modifier: Modifier = Modifier,
    textBaselineFractionY: Float = 0.62f,
    compact: Boolean = false
) {
    if (effect == LyricVisualEffect.NONE) return

    val infinite = rememberInfiniteTransition(label = "lyricTextAuraLoop")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (compact) 2800 else 3400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "lyricTextAuraPhase"
    )

    val linePulse = remember { Animatable(0f) }
    val prevTrail = remember { Animatable(1f) }
    var lastLineKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(lineKey, effect) {
        val changed = lastLineKey != null && lastLineKey != lineKey
        lastLineKey = lineKey

        launch {
            linePulse.snapTo(0f)
            linePulse.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 2200, easing = FastOutSlowInEasing)
            )
        }

        if (changed) {
            launch {
                prevTrail.snapTo(0f)
                prevTrail.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 2400, easing = LinearOutSlowInEasing)
                )
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val pulse = linePulse.value.coerceIn(0f, 1f)
        val trail = prevTrail.value.coerceIn(0f, 1f)
        when (effect) {
            LyricVisualEffect.NONE -> Unit
            LyricVisualEffect.FIRE -> drawLocalizedFire(phase, pulse, trail, textBaselineFractionY, compact)
            LyricVisualEffect.WATER_DROP -> drawLocalizedWaterRipples(phase, pulse, textBaselineFractionY, compact)
            LyricVisualEffect.FROZEN -> drawLocalizedFrozen(phase, pulse, textBaselineFractionY, compact)
            LyricVisualEffect.SMOKE -> drawLocalizedSmoke(phase, pulse, trail, textBaselineFractionY, compact)
            LyricVisualEffect.MIST -> drawLocalizedMist(phase, pulse, trail, textBaselineFractionY, compact)
        }
    }
}

/**
 * Renders a clearly visible rising/fading trail for a departing previous lyric row in the synchronized list.
 */
@Composable
fun LyricDepartingTrailAura(
    effect: LyricVisualEffect,
    triggerKey: String,
    modifier: Modifier = Modifier
) {
    if (effect != LyricVisualEffect.SMOKE && effect != LyricVisualEffect.MIST) return
    val trail = remember(triggerKey) { Animatable(0f) }
    LaunchedEffect(triggerKey, effect) {
        trail.snapTo(0f)
        trail.animateTo(1f, tween(durationMillis = 2400, easing = LinearOutSlowInEasing))
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val p = trail.value.coerceIn(0f, 1f)
        if (p >= 0.99f) return@Canvas
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@Canvas
        val fade = (1f - p).pow(1.2f).coerceIn(0f, 1f)
        val count = 7
        for (i in 0 until count) {
            val t = (i + 0.5f) / count
            val bell = sin(t * PI).toFloat().coerceIn(0f, 1f)
            val cx = w * (0.18f + t * 0.64f) + sin(p * 4.5 + i * 1.4).toFloat() * (w * 0.03f)
            val cy = h * (0.62f - p * 0.54f)
            val r = (min(w, h) * 0.38f * (0.8f + p * 0.6f)).coerceAtLeast(8f)
            val c = if (effect == LyricVisualEffect.SMOKE) Color(0xFFB0BEC5) else Color(0xFFE1F5FE)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c.copy(alpha = 0.54f * fade * bell), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = r
                ),
                radius = r,
                center = Offset(cx, cy)
            )
        }
    }
}

private fun DrawScope.drawLocalizedFire(
    phase: Float,
    pulse: Float,
    trail: Float,
    baselineFracY: Float,
    compact: Boolean
) {
    val w = size.width
    val h = size.height
    if (w <= 2f || h <= 2f) return

    val cx = w * 0.5f
    val baseY = h * baselineFracY
    val burnEnvelope = (1f - pulse * 0.42f).coerceIn(0.55f, 1f)
    val flickerPulse = 0.90f + 0.10f * sin(phase * 2.0 * PI).toFloat()

    // Vivid elliptical burning scorch bed directly beneath the letters
    val scorchW = (w * 0.76f).coerceAtLeast(24f)
    val scorchH = (h * (if (compact) 0.38f else 0.30f)).coerceAtLeast(10f)
    scale(scaleX = 1f, scaleY = scorchH / scorchW, pivot = Offset(cx, baseY + h * 0.08f)) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFF176).copy(alpha = 0.62f * burnEnvelope * flickerPulse),
                    Color(0xFFFF6D00).copy(alpha = 0.68f * burnEnvelope),
                    Color(0xFFDD2C00).copy(alpha = 0.38f * burnEnvelope),
                    Color.Transparent
                ),
                center = Offset(cx, baseY + h * 0.08f),
                radius = (scorchW * 0.52f).coerceAtLeast(10f)
            ),
            radius = (scorchW * 0.52f).coerceAtLeast(10f),
            center = Offset(cx, baseY + h * 0.08f)
        )
    }

    // Bright flame tongues rising straight off the lyric text width
    val flames = if (compact) 9 else 12
    for (i in 0 until flames) {
        val t = (i + 0.5f) / flames
        val bell = sin(t * PI).toFloat().coerceIn(0f, 1f)
        val localPhase = (phase * 1.4f + t * 0.85f) % 1f
        val sway = sin(phase * 2.0 * PI + i * 1.9).toFloat() * (w * 0.015f)
        val fx = w * (0.15f + t * 0.70f) + sway
        val fy = baseY - h * (0.04f + localPhase * (if (compact) 0.34f else 0.40f))
        val radius = (min(w, h) * (if (compact) 0.16f else 0.13f) * (0.65f + 0.45f * bell) * (1f - localPhase * 0.50f))
            .coerceAtLeast(5f)
        val alpha = (1f - localPhase).pow(1.15f) * 0.76f * bell * burnEnvelope

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFF59D).copy(alpha = alpha),
                    Color(0xFFFF6D00).copy(alpha = alpha * 0.78f),
                    Color.Transparent
                ),
                center = Offset(fx, fy),
                radius = radius
            ),
            radius = radius,
            center = Offset(fx, fy)
        )
    }

    // Crisp sparks lifting briefly off the letters
    val sparks = if (compact) 10 else 16
    for (i in 0 until sparks) {
        val seed = (i * 0.618034f) % 1f
        val bell = sin((0.12f + seed * 0.76f) * PI).toFloat().coerceIn(0f, 1f)
        val rise = (phase * 1.3f + seed) % 1f
        val sx = w * (0.16f + seed * 0.68f) + sin(rise * 5.2 + i).toFloat() * (w * 0.018f)
        val sy = baseY - h * (0.02f + rise * (if (compact) 0.42f else 0.48f))
        val a = (1f - rise).pow(1.4f) * 0.95f * bell
        val r = (if (compact) 2.5f else 3.6f) * (1f - rise * 0.45f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFFFF176).copy(alpha = a), Color(0xFFFF3D00).copy(alpha = a * 0.5f), Color.Transparent),
                center = Offset(sx, sy),
                radius = (r * 2.4f).coerceAtLeast(3f)
            ),
            radius = (r * 2.4f).coerceAtLeast(3f),
            center = Offset(sx, sy)
        )
    }

    if (trail < 0.96f) {
        val trailFade = (1f - trail).pow(1.4f) * 0.65f
        for (i in 0 until 6) {
            val t = (i + 0.5f) / 6f
            val ex = w * (0.26f + t * 0.48f) + sin(trail * 4.0 + i).toFloat() * (w * 0.02f)
            val ey = baseY - h * (0.24f + trail * 0.30f)
            drawCircle(
                color = Color(0xFFFFAB91).copy(alpha = trailFade),
                radius = if (compact) 2.0f else 2.8f,
                center = Offset(ex, ey)
            )
        }
    }
}

private fun DrawScope.drawLocalizedFrozen(
    phase: Float,
    pulse: Float,
    baselineFracY: Float,
    compact: Boolean
) {
    val w = size.width
    val h = size.height
    if (w <= 2f || h <= 2f) return

    val cx = w * 0.5f
    val iceY = h * (baselineFracY + 0.08f).coerceAtMost(0.86f)
    val freezeStrength = (1f - ((pulse - 0.35f).coerceAtLeast(0f) * 0.55f)).coerceIn(0.62f, 1f)
    val iceSpread = (0.50f + (pulse * 2.4f).coerceAtMost(0.50f))

    // High-contrast frozen ice crust directly under the letters
    val frostW = (w * 0.74f * iceSpread).coerceAtLeast(24f)
    val frostH = (h * (if (compact) 0.34f else 0.28f)).coerceAtLeast(10f)
    scale(scaleX = 1f, scaleY = frostH / frostW, pivot = Offset(cx, iceY)) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFFFFF).copy(alpha = 0.58f * freezeStrength),
                    Color(0xFF80DEEA).copy(alpha = 0.50f * freezeStrength),
                    Color(0xFF00ACC1).copy(alpha = 0.26f * freezeStrength),
                    Color.Transparent
                ),
                center = Offset(cx, iceY),
                radius = (frostW * 0.52f).coerceAtLeast(10f)
            ),
            radius = (frostW * 0.52f).coerceAtLeast(10f),
            center = Offset(cx, iceY)
        )
    }

    // Bright branching frost fracture veins beneath the font
    val veins = if (compact) 10 else 14
    for (i in 0 until veins) {
        val t = (i + 0.5f) / veins
        val bell = sin(t * PI).toFloat().coerceIn(0f, 1f)
        val vx = w * (0.16f + t * 0.68f)
        val angle = (if (i % 2 == 0) 0.38f else -0.38f) + (t - 0.5f) * 0.9f
        val len = (w * 0.075f * bell * iceSpread).coerceAtLeast(5f)
        val dx = cos(angle) * len
        val dy = sin(angle) * len * 0.45f
        val alpha = 0.85f * bell * freezeStrength
        drawLine(
            color = Color(0xFFE0F7FA).copy(alpha = alpha),
            start = Offset(vx, iceY),
            end = Offset(vx + dx, iceY + dy),
            strokeWidth = if (compact) 1.4f else 2.0f,
            cap = StrokeCap.Round
        )
    }

    // Crisp snow crystals clinging tightly around the active letters
    val crystals = if (compact) 7 else 10
    for (i in 0 until crystals) {
        val t = (i + 0.5f) / crystals
        val bell = sin(t * PI).toFloat().coerceIn(0f, 1f)
        val shimmer = 0.62f + 0.38f * sin(phase * 2.0 * PI + i * 1.3).toFloat()
        val kx = w * (0.16f + t * 0.68f)
        val ky = h * (baselineFracY - 0.10f + (if (i % 2 == 0) -0.10f else 0.12f))
        val cr = (if (compact) 4.4f else 6.2f) * bell.coerceAtLeast(0.5f)
        val rot = phase * 0.8f * PI.toFloat() + i * 0.6f
        val ca = 0.92f * shimmer * freezeStrength * bell
        for (arm in 0 until 3) {
            val a = rot + arm * (PI.toFloat() / 3f)
            val dx = cos(a) * cr
            val dy = sin(a) * cr
            drawLine(
                color = Color.White.copy(alpha = ca),
                start = Offset(kx - dx, ky - dy),
                end = Offset(kx + dx, ky + dy),
                strokeWidth = if (compact) 1.3f else 1.7f,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawLocalizedWaterRipples(
    phase: Float,
    pulse: Float,
    baselineFracY: Float,
    compact: Boolean
) {
    val w = size.width
    val h = size.height
    if (w <= 2f || h <= 2f) return

    val cx = w * 0.5f
    val waterY = h * (baselineFracY + 0.11f).coerceAtMost(0.88f)
    val poolW = (w * 0.78f).coerceAtLeast(24f)
    val poolH = (h * (if (compact) 0.32f else 0.25f)).coerceAtLeast(10f)

    // Luminous water surface reflection directly beneath the lyric text
    scale(scaleX = 1f, scaleY = poolH / poolW, pivot = Offset(cx, waterY)) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF40C4FF).copy(alpha = 0.44f),
                    Color(0xFF0091EA).copy(alpha = 0.24f),
                    Color.Transparent
                ),
                center = Offset(cx, waterY),
                radius = (poolW * 0.50f).coerceAtLeast(10f)
            ),
            radius = (poolW * 0.50f).coerceAtLeast(10f),
            center = Offset(cx, waterY)
        )
    }

    // Crisp concentric elliptical ripples radiating beneath the letters
    val rippleOrigins = if (compact) listOf(0.50f, 0.34f, 0.66f) else listOf(0.50f, 0.30f, 0.70f, 0.42f)
    rippleOrigins.forEachIndexed { idx, xFrac ->
        val waveProgress = if (idx == 0) {
            (pulse * 1.35f) % 1f
        } else {
            (phase + idx * 0.27f) % 1f
        }
        val rx = (w * (0.04f + waveProgress * (if (idx == 0) 0.36f else 0.24f))).coerceAtLeast(6f)
        val ry = (rx * (if (compact) 0.22f else 0.18f)).coerceAtLeast(2.5f)
        val rxFade = (1f - waveProgress).pow(1.15f).coerceIn(0f, 1f)
        val ox = w * xFrac
        drawOval(
            color = Color(0xFFB3E5FC).copy(alpha = 0.88f * rxFade),
            topLeft = Offset(ox - rx, waterY - ry),
            size = Size(rx * 2f, ry * 2f),
            style = Stroke(width = ((if (compact) 2.2f else 3.0f) * (1f - waveProgress * 0.50f)).coerceAtLeast(0.9f))
        )
    }

    // Specular water droplets splashing around the text waterline
    val drops = if (compact) 6 else 9
    for (i in 0 until drops) {
        val t = (i + 0.5f) / drops
        val bell = sin(t * PI).toFloat().coerceIn(0f, 1f)
        val hop = (phase * 1.4f + t * 0.9f) % 1f
        val arcY = sin(hop * PI).toFloat() * (h * (if (compact) 0.16f else 0.18f))
        val dx = w * (0.18f + t * 0.64f)
        val dy = waterY - arcY - h * 0.04f
        val alpha = sin(hop * PI).toFloat() * 0.92f * bell
        drawCircle(
            color = Color(0xFFE1F5FE).copy(alpha = alpha),
            radius = (if (compact) 2.2f else 3.2f) * bell.coerceAtLeast(0.55f),
            center = Offset(dx, dy)
        )
    }
}

private fun DrawScope.drawLocalizedSmoke(
    phase: Float,
    pulse: Float,
    trail: Float,
    baselineFracY: Float,
    compact: Boolean
) {
    val w = size.width
    val h = size.height
    if (w <= 2f || h <= 2f) return

    val baseY = h * baselineFracY

    // Dense silver-slate smoke wisps curling closely off the letters
    val activeWisps = if (compact) 8 else 11
    for (i in 0 until activeWisps) {
        val t = (i + 0.5f) / activeWisps
        val bell = sin(t * PI).toFloat().coerceIn(0f, 1f)
        val rise = (phase * 0.95f + t * 0.77f) % 1f
        val sway = sin(rise * 4.5 + i * 1.3).toFloat() * (w * 0.025f)
        val sx = w * (0.16f + t * 0.68f) + sway
        val sy = baseY - h * (0.04f + rise * (if (compact) 0.36f else 0.40f))
        val r = (min(w, h) * (if (compact) 0.25f else 0.19f) * (0.65f + rise * 0.55f)).coerceAtLeast(7f)
        val envelope = sin(rise * PI).toFloat().coerceIn(0f, 1f) * bell
        val puffColor = if (i % 2 == 0) Color(0xFFCFD8DC) else Color(0xFF90A4AE)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    puffColor.copy(alpha = 0.54f * envelope),
                    Color(0xFF78909C).copy(alpha = 0.26f * envelope),
                    Color.Transparent
                ),
                center = Offset(sx, sy),
                radius = r
            ),
            radius = r,
            center = Offset(sx, sy)
        )
    }

    // Previous lyric smoke rising visibly above the current line and fading away
    val departingProgress = if (trail < 0.99f) trail else (pulse * 0.9f).coerceAtMost(0.95f)
    if (departingProgress < 0.98f) {
        val fade = (1f - departingProgress).pow(1.2f).coerceIn(0f, 1f)
        val prevPuffs = if (compact) 6 else 9
        for (i in 0 until prevPuffs) {
            val t = (i + 0.5f) / prevPuffs
            val bell = sin(t * PI).toFloat().coerceIn(0f, 1f)
            val px = w * (0.20f + t * 0.60f) + sin(departingProgress * 3.8 + i).toFloat() * (w * 0.03f)
            val py = baseY - h * (0.18f + departingProgress * (if (compact) 0.44f else 0.48f))
            val r = (min(w, h) * (if (compact) 0.28f else 0.23f) * (0.85f + departingProgress * 0.55f))
                .coerceAtLeast(9f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFECEFF1).copy(alpha = 0.56f * fade * bell),
                        Color(0xFFB0BEC5).copy(alpha = 0.26f * fade * bell),
                        Color.Transparent
                    ),
                    center = Offset(px, py),
                    radius = r
                ),
                radius = r,
                center = Offset(px, py)
            )
        }
    }
}

private fun DrawScope.drawLocalizedMist(
    phase: Float,
    pulse: Float,
    trail: Float,
    baselineFracY: Float,
    compact: Boolean
) {
    val w = size.width
    val h = size.height
    if (w <= 2f || h <= 2f) return

    val baseY = h * baselineFracY

    // Bright luminous mist curling horizontally around the active text
    val ribbons = if (compact) 7 else 10
    for (i in 0 until ribbons) {
        val t = (i + 0.5f) / ribbons
        val bell = sin(t * PI).toFloat().coerceIn(0f, 1f)
        val drift = sin(phase * 2.0 * PI + i * 1.1).toFloat() * (w * 0.035f)
        val mx = w * (0.15f + t * 0.70f) + drift
        val my = baseY + (if (i % 2 == 0) -1f else 1f) * h * 0.06f
        val r = (min(w, h) * (if (compact) 0.29f else 0.22f) * bell.coerceAtLeast(0.55f)).coerceAtLeast(8f)
        val alpha = 0.48f * bell

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFFFFF).copy(alpha = alpha),
                    Color(0xFFCFD8DC).copy(alpha = alpha * 0.55f),
                    Color.Transparent
                ),
                center = Offset(mx, my),
                radius = r
            ),
            radius = r,
            center = Offset(mx, my)
        )
    }

    // Previous lyric mist rising upward off the fonts and evaporating smoothly
    val departingProgress = if (trail < 0.99f) trail else (pulse * 0.85f).coerceAtMost(0.95f)
    if (departingProgress < 0.98f) {
        val fade = (1f - departingProgress).pow(1.2f).coerceIn(0f, 1f)
        val mistClouds = if (compact) 6 else 8
        for (i in 0 until mistClouds) {
            val t = (i + 0.5f) / mistClouds
            val bell = sin(t * PI).toFloat().coerceIn(0f, 1f)
            val cx = w * (0.18f + t * 0.64f) + cos(departingProgress * 3.0 + i).toFloat() * (w * 0.03f)
            val cy = baseY - h * (0.14f + departingProgress * (if (compact) 0.46f else 0.50f))
            val r = (min(w, h) * (if (compact) 0.32f else 0.25f) * (0.85f + departingProgress * 0.5f))
                .coerceAtLeast(9f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFE1F5FE).copy(alpha = 0.52f * fade * bell),
                        Color(0xFFECEFF1).copy(alpha = 0.24f * fade * bell),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = r
                ),
                radius = r,
                center = Offset(cx, cy)
            )
        }
    }
}
