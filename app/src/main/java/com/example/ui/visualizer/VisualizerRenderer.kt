package com.example.ui.visualizer

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.example.model.AudioAnalysisFrame
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

data class VisualizerPalette(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val highlight: Color
)

@Composable
fun VisualizerCanvas(
    frame: AudioAnalysisFrame,
    config: VisualizerConfig,
    phase: Float,
    peaks: FloatArray,
    albumPrimary: Color? = null,
    albumSecondary: Color? = null,
    albumBitmap: Bitmap? = null,
    modifier: Modifier = Modifier
) {
    VisualizerCanvas(
        frameProvider = { frame },
        config = config,
        phaseProvider = { phase },
        peaks = peaks,
        albumPrimary = albumPrimary,
        albumSecondary = albumSecondary,
        albumBitmap = albumBitmap,
        modifier = modifier
    )
}

@Composable
fun VisualizerCanvas(
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    phaseProvider: () -> Float,
    peaks: FloatArray,
    albumPrimary: Color? = null,
    albumSecondary: Color? = null,
    albumBitmap: Bitmap? = null,
    modifier: Modifier = Modifier
) {
    val glow = config.glowBlur.coerceIn(0f, 1f)
    val albumImageBitmap = remember(albumBitmap) { albumBitmap?.asImageBitmap() }
    Box(modifier = modifier) {
        if (glow > 0.02f) {
            val blurRadius = (10f + glow * 22f).dp
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .blur(radius = blurRadius, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                    .alpha(0.62f + glow * 0.34f)
            ) {
                renderVisualizerFrame(
                    frame = frameProvider(),
                    config = config,
                    phase = phaseProvider(),
                    peaks = peaks,
                    albumPrimary = albumPrimary,
                    albumSecondary = albumSecondary,
                    albumImageBitmap = albumImageBitmap,
                    isGlowPass = true
                )
            }
        }
        val useCrispForeground = config.activeStyle.isStereoMeter || config.activeStyle.isAtmosphericShaderStyle
        val mainCanvasModifier = if (useCrispForeground) {
            Modifier.fillMaxSize()
        } else {
            val crispSoftBlur = (0.8f + glow * 1.1f).dp
            Modifier
                .fillMaxSize()
                .blur(radius = crispSoftBlur, edgeTreatment = BlurredEdgeTreatment.Unbounded)
        }
        Canvas(
            modifier = mainCanvasModifier
        ) {
            renderVisualizerFrame(
                frame = frameProvider(),
                config = config,
                phase = phaseProvider(),
                peaks = peaks,
                albumPrimary = albumPrimary,
                albumSecondary = albumSecondary,
                albumImageBitmap = albumImageBitmap,
                isGlowPass = false
            )
        }
    }
}

/**
 * Frame-rate-independent temporal & spatial smoother so bars, curves, and particles
 * glide fluidly across 30/60/90 FPS without stepping or harsh jitter.
 * Stereo channel metrics pass through unsmoothed for immediate peak/VU response.
 */
fun smoothAudioFrame(
    current: AudioAnalysisFrame,
    target: AudioAnalysisFrame,
    dtSec: Float
): AudioAnalysisFrame {
    val dt = dtSec.coerceIn(0.001f, 0.06f)
    val attackSpec = 1f - exp(-24f * dt)
    val releaseSpec = 1f - exp(-10.5f * dt)
    val waveRate = 1f - exp(-22f * dt)
    val metricAttack = 1f - exp(-26f * dt)
    val metricRelease = 1f - exp(-12f * dt)

    val specSize = min(current.spectrum.size, target.spectrum.size)
    val nextSpec = FloatArray(target.spectrum.size) { i ->
        val t = target.spectrum[i]
        if (i >= specSize) t else {
            val c = current.spectrum[i]
            val a = if (t >= c) attackSpec else releaseSpec
            (c + (t - c) * a).coerceIn(0f, 1f)
        }
    }

    val waveSize = min(current.waveform.size, target.waveform.size)
    val blendedWave = FloatArray(target.waveform.size) { i ->
        val t = target.waveform[i]
        if (i >= waveSize) t else {
            val c = current.waveform[i]
            c + (t - c) * waveRate
        }
    }
    // Gentle 3-tap spatial smoothing keeps waveforms silk-smooth without sharp sawtooth corners
    val nextWave = FloatArray(blendedWave.size) { i ->
        if (blendedWave.size < 3) blendedWave[i]
        else {
            val prev = blendedWave[(i - 1).coerceAtLeast(0)]
            val curr = blendedWave[i]
            val next = blendedWave[(i + 1).coerceAtMost(blendedWave.lastIndex)]
            (prev * 0.20f + curr * 0.60f + next * 0.20f).coerceIn(-1f, 1f)
        }
    }

    fun smoothScalar(c: Float, t: Float, atk: Float, rel: Float): Float {
        val a = if (t >= c) atk else rel
        return c + (t - c) * a
    }

    return target.copy(
        spectrum = nextSpec,
        waveform = nextWave,
        bass = smoothScalar(current.bass, target.bass, metricAttack, metricRelease).coerceIn(0f, 1f),
        mid = smoothScalar(current.mid, target.mid, metricAttack, metricRelease).coerceIn(0f, 1f),
        treble = smoothScalar(current.treble, target.treble, metricAttack, metricRelease).coerceIn(0f, 1f),
        rms = smoothScalar(current.rms, target.rms, metricAttack, metricRelease).coerceIn(0f, 1f),
        beatIntensity = smoothScalar(current.beatIntensity, target.beatIntensity, metricAttack, 1f - exp(-9f * dt)).coerceIn(0f, 1f)
    )
}

fun resolveVisualizerPalette(
    config: VisualizerConfig,
    albumPrimary: Color? = null,
    albumSecondary: Color? = null
): VisualizerPalette {
    val base = when (config.colorScheme) {
        VisualizerColorScheme.CYBER_CYAN -> VisualizerPalette(
            Color(0xFF00E5FF), Color(0xFF7C4DFF), Color(0xFF00E676), Color(0xFFFFFFFF)
        )
        VisualizerColorScheme.NEON_VIOLET -> VisualizerPalette(
            Color(0xFFB388FF), Color(0xFFFF4081), Color(0xFF00E5FF), Color(0xFFFFFFFF)
        )
        VisualizerColorScheme.SUNSET_EMBER -> VisualizerPalette(
            Color(0xFFFF6E40), Color(0xFFFFC400), Color(0xFFFF1744), Color(0xFFFFF8E1)
        )
        VisualizerColorScheme.EMERALD_MATRIX -> VisualizerPalette(
            Color(0xFF00E676), Color(0xFF1DE9B6), Color(0xFF76FF03), Color(0xFFE0FFF4)
        )
        VisualizerColorScheme.RAINBOW_PRISM -> VisualizerPalette(
            Color(0xFF00E5FF), Color(0xFFFF4081), Color(0xFFFFC400), Color(0xFFFFFFFF)
        )
        VisualizerColorScheme.MONOCHROME_ICE -> VisualizerPalette(
            Color(0xFFE3F2FD), Color(0xFF90CAF9), Color(0xFF42A5F5), Color(0xFFFFFFFF)
        )
        VisualizerColorScheme.ALBUM_ART -> {
            val primary = albumPrimary ?: Color(config.customAccentHex)
            val secondary = albumSecondary ?: Color(0xFF7C4DFF)
            val tertiary = if (albumPrimary != null && albumSecondary != null) {
                lerp(primary, secondary, 0.5f)
            } else {
                Color(0xFF00E5FF)
            }
            val highlight = if (albumPrimary != null) {
                lerp(primary, Color.White, 0.72f)
            } else {
                Color(0xFFFFFFFF)
            }
            VisualizerPalette(primary, secondary, tertiary, highlight)
        }
    }
    val b = config.brightness.coerceIn(0.2f, 1.0f)
    val a = config.transparency.coerceIn(0.2f, 1.0f)
    return VisualizerPalette(
        primary = base.primary.copy(alpha = a) * b,
        secondary = base.secondary.copy(alpha = a) * b,
        tertiary = base.tertiary.copy(alpha = a) * b,
        highlight = base.highlight.copy(alpha = a) * b
    )
}

fun extractAlbumArtPalette(bmp: Bitmap?): Pair<Color?, Color?> {
    if (bmp == null || bmp.width <= 0 || bmp.height <= 0) return null to null

    val w = bmp.width
    val h = bmp.height
    val grid = 14
    val bucketScore = FloatArray(12)
    val bucketR = FloatArray(12)
    val bucketG = FloatArray(12)
    val bucketB = FloatArray(12)
    val bucketWeight = FloatArray(12)

    var fallbackColor: Int? = null
    var fallbackLuma = -1f
    val hsv = FloatArray(3)

    for (gy in 0 until grid) {
        val y = ((gy + 0.5f) * h / grid).toInt().coerceIn(0, h - 1)
        for (gx in 0 until grid) {
            val x = ((gx + 0.5f) * w / grid).toInt().coerceIn(0, w - 1)
            val px = bmp.getPixel(x, y)
            val alpha = android.graphics.Color.alpha(px)
            if (alpha < 128) continue

            val r = android.graphics.Color.red(px)
            val g = android.graphics.Color.green(px)
            val b = android.graphics.Color.blue(px)
            android.graphics.Color.RGBToHSV(r, g, b, hsv)
            val hue = hsv[0]
            val sat = hsv[1]
            val valBright = hsv[2]

            if (valBright > fallbackLuma) {
                fallbackLuma = valBright
                fallbackColor = px
            }

            if (valBright < 0.14f) continue
            val bin = ((hue / 30f).toInt()).coerceIn(0, 11)
            val weight = (0.25f + sat * 0.75f) * (0.25f + valBright * 0.75f)
            bucketScore[bin] += weight
            bucketR[bin] += r * weight
            bucketG[bin] += g * weight
            bucketB[bin] += b * weight
            bucketWeight[bin] += weight
        }
    }

    var bestBin = -1
    var bestScore = 0f
    for (i in 0 until 12) {
        if (bucketScore[i] > bestScore) {
            bestScore = bucketScore[i]
            bestBin = i
        }
    }

    if (bestBin == -1 || bucketWeight[bestBin] <= 0f) {
        val fb = fallbackColor ?: return null to null
        val c1 = boostColorForVisualizer(Color(fb))
        val hsvShift = FloatArray(3)
        android.graphics.Color.colorToHSV(fb, hsvShift)
        hsvShift[0] = (hsvShift[0] + 45f) % 360f
        hsvShift[1] = hsvShift[1].coerceAtLeast(0.55f)
        hsvShift[2] = hsvShift[2].coerceAtLeast(0.75f)
        val c2 = Color(android.graphics.Color.HSVToColor(hsvShift))
        return c1 to c2
    }

    val pR = (bucketR[bestBin] / bucketWeight[bestBin]).toInt().coerceIn(0, 255)
    val pG = (bucketG[bestBin] / bucketWeight[bestBin]).toInt().coerceIn(0, 255)
    val pB = (bucketB[bestBin] / bucketWeight[bestBin]).toInt().coerceIn(0, 255)
    val primary = boostColorForVisualizer(Color(pR, pG, pB))

    var secondBin = -1
    var secondScore = 0f
    for (i in 0 until 12) {
        val dist = kotlin.math.min(kotlin.math.abs(i - bestBin), 12 - kotlin.math.abs(i - bestBin))
        if (dist >= 2 && bucketScore[i] > secondScore) {
            secondScore = bucketScore[i]
            secondBin = i
        }
    }

    val secondary = if (secondBin != -1 && bucketWeight[secondBin] > 0f && secondScore > bestScore * 0.15f) {
        val sR = (bucketR[secondBin] / bucketWeight[secondBin]).toInt().coerceIn(0, 255)
        val sG = (bucketG[secondBin] / bucketWeight[secondBin]).toInt().coerceIn(0, 255)
        val sB = (bucketB[secondBin] / bucketWeight[secondBin]).toInt().coerceIn(0, 255)
        boostColorForVisualizer(Color(sR, sG, sB))
    } else {
        val primaryArgb = android.graphics.Color.rgb(pR, pG, pB)
        android.graphics.Color.colorToHSV(primaryArgb, hsv)
        hsv[0] = (hsv[0] + 55f) % 360f
        hsv[1] = hsv[1].coerceIn(0.60f, 1f)
        hsv[2] = hsv[2].coerceIn(0.75f, 1f)
        Color(android.graphics.Color.HSVToColor(hsv))
    }

    return primary to secondary
}

private fun boostColorForVisualizer(color: Color): Color {
    val argb = android.graphics.Color.rgb(
        (color.red * 255f).toInt().coerceIn(0, 255),
        (color.green * 255f).toInt().coerceIn(0, 255),
        (color.blue * 255f).toInt().coerceIn(0, 255)
    )
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb, hsv)
    if (hsv[1] > 0.12f) {
        hsv[1] = hsv[1].coerceAtLeast(0.55f)
    }
    hsv[2] = hsv[2].coerceAtLeast(0.72f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

private operator fun Color.times(factor: Float): Color =
    Color(
        red = (red * factor).coerceIn(0f, 1f),
        green = (green * factor).coerceIn(0f, 1f),
        blue = (blue * factor).coerceIn(0f, 1f),
        alpha = alpha
    )

fun DrawScope.renderVisualizerFrame(
    frame: AudioAnalysisFrame,
    config: VisualizerConfig,
    phase: Float,
    peaks: FloatArray,
    albumPrimary: Color? = null,
    albumSecondary: Color? = null,
    albumImageBitmap: ImageBitmap? = null,
    isGlowPass: Boolean = false
) {
    val rawPalette = resolveVisualizerPalette(config, albumPrimary, albumSecondary)
    val glow = config.glowBlur.coerceIn(0f, 1f)
    val palette = if (isGlowPass) {
        val boost = (0.65f + glow * 0.35f).coerceIn(0f, 1f)
        VisualizerPalette(
            primary = rawPalette.primary.copy(alpha = (rawPalette.primary.alpha * boost).coerceIn(0f, 1f)),
            secondary = rawPalette.secondary.copy(alpha = (rawPalette.secondary.alpha * boost).coerceIn(0f, 1f)),
            tertiary = rawPalette.tertiary.copy(alpha = (rawPalette.tertiary.alpha * boost).coerceIn(0f, 1f)),
            highlight = rawPalette.highlight.copy(alpha = (rawPalette.highlight.alpha * 0.8f * boost).coerceIn(0f, 1f))
        )
    } else if (glow > 0.05f) {
        // Soften crisp edges slightly by blending alpha gently when softening is active
        val softAlpha = (1f - glow * 0.10f).coerceIn(0.82f, 1f)
        VisualizerPalette(
            primary = rawPalette.primary.copy(alpha = rawPalette.primary.alpha * softAlpha),
            secondary = rawPalette.secondary.copy(alpha = rawPalette.secondary.alpha * softAlpha),
            tertiary = rawPalette.tertiary.copy(alpha = rawPalette.tertiary.alpha * softAlpha),
            highlight = rawPalette.highlight.copy(alpha = rawPalette.highlight.alpha * softAlpha)
        )
    } else {
        rawPalette
    }

    val baseIntensity = config.intensity.coerceIn(0.3f, 2.0f)
    val intensity = if (isGlowPass) (baseIntensity * (1.03f + glow * 0.07f)).coerceIn(0.3f, 2.15f) else baseIntensity
    val spec = frame.spectrum

    if (!isGlowPass) {
        // Update peak-hold array once per frame
        for (i in 0 until min(spec.size, peaks.size)) {
            val v = (spec[i] * baseIntensity).coerceIn(0f, 1f)
            if (v >= peaks[i]) {
                peaks[i] = v
            } else {
                peaks[i] = (peaks[i] - 0.012f).coerceAtLeast(v)
            }
        }
    }

    if (glow > 0.05f && isGlowPass && !config.activeStyle.isAtmosphericShaderStyle) {
        // Soft ambient beat-reactive bloom halo behind the active visualizer
        val center = Offset(size.width * 0.5f, size.height * 0.52f)
        val bloomRadius = min(size.width, size.height) * (0.55f + frame.bass * 0.22f + frame.beatIntensity * 0.14f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    palette.primary.copy(alpha = (0.20f + frame.bass * 0.22f) * glow),
                    palette.secondary.copy(alpha = (0.10f + frame.beatIntensity * 0.14f) * glow),
                    Color.Transparent
                ),
                center = center,
                radius = bloomRadius.coerceAtLeast(16f)
            ),
            radius = bloomRadius.coerceAtLeast(16f),
            center = center
        )
    }

    when (config.activeStyle) {
        VisualizerStyle.CLASSIC_BARS -> drawClassicBars(spec, peaks, palette, intensity)
        VisualizerStyle.MIRROR_SPECTRUM -> drawMirrorSpectrum(spec, palette, intensity, frame.beatIntensity)
        VisualizerStyle.LIQUID_CONTOUR -> drawLiquidContour(spec, palette, intensity, phase)
        VisualizerStyle.CIRCULAR_SPECTRUM -> drawCircularSpectrum(spec, palette, intensity, phase, frame.beatIntensity)
        VisualizerStyle.DUAL_RING -> drawDualRing(spec, palette, intensity, phase, frame.bass, frame.treble)
        VisualizerStyle.RADIAL_SUNBURST -> drawRadialSunburst(spec, palette, intensity, phase, frame.beatIntensity)
        VisualizerStyle.OSCILLOSCOPE -> drawOscilloscope(frame.waveform, palette, intensity, frame.beatIntensity)
        VisualizerStyle.RIBBON_FLOW -> drawRibbonFlow(spec, frame.waveform, palette, intensity, phase)
        VisualizerStyle.TERRAIN_GRID -> drawTerrainGrid(spec, palette, intensity, phase, frame.beatIntensity)
        VisualizerStyle.PARTICLE_CONSTELLATION -> drawParticleConstellation(spec, palette, intensity, phase, frame.beatIntensity)
        VisualizerStyle.EMBER_VORTEX -> drawEmberVortex(spec, palette, intensity, phase, frame.mid)
        VisualizerStyle.KALEIDOSCOPE -> drawKaleidoscope(spec, palette, intensity, phase, frame.rms)
        VisualizerStyle.HEX_MATRIX -> drawHexMatrix(spec, palette, intensity, phase)
        VisualizerStyle.PSYCHEDELIC_PLASMA -> drawPsychedelicPlasma(spec, palette, intensity, phase, frame.bass)
        VisualizerStyle.LAVA_AURORA -> drawLavaAurora(spec, palette, intensity, phase, frame.rms)
        VisualizerStyle.WINAMP_PEAK -> drawWinampPeak(spec, peaks, palette, intensity)
        VisualizerStyle.CRT_PHOSPHOR -> drawCrtPhosphor(frame.waveform, palette, intensity, phase)
        VisualizerStyle.PIXEL_MATRIX -> drawPixelMatrix(spec, palette, intensity)
        VisualizerStyle.SOLAR_HALO -> drawSolarHalo(spec, palette, intensity, phase, frame.bass, frame.beatIntensity)
        VisualizerStyle.ORBITAL_GYRO -> drawOrbitalGyro(frame, palette, intensity, phase)
        VisualizerStyle.AUTO_MINIMAL -> drawAutoMinimal(frame, palette, intensity, phase)
        VisualizerStyle.STEREO_LED_VERTICAL -> drawStereoLedVertical(frame, peaks, intensity, isGlowPass, glow)
        VisualizerStyle.STEREO_LED_HORIZONTAL -> drawStereoLedHorizontal(frame, peaks, intensity, isGlowPass, glow)
        VisualizerStyle.ANALOG_STEREO_VU -> drawAnalogStereoVu(
            frame = frame,
            peaks = peaks,
            intensity = intensity,
            isGlowPass = isGlowPass,
            glow = glow,
            albumImageBitmap = if (config.showAlbumArtBg && !config.useOledBlackBg) albumImageBitmap else null
        )
        VisualizerStyle.VFD_STEREO_VU -> drawVfdStereoVu(
            frame = frame,
            peaks = peaks,
            intensity = intensity,
            isGlowPass = isGlowPass,
            glow = glow
        )
        VisualizerStyle.GOLD_WATTS_VU -> drawGoldWattsStereoVu(
            frame = frame,
            peaks = peaks,
            intensity = intensity,
            isGlowPass = isGlowPass,
            glow = glow
        )
        VisualizerStyle.STORM_VIOLET_ROSE,
        VisualizerStyle.STORM_CYBER_BLUE,
        VisualizerStyle.STORM_EMERALD_VOLT,
        VisualizerStyle.STORM_MAGMA_PLASMA -> drawLightningStormVisualizer(
            style = config.activeStyle,
            frame = frame,
            config = config,
            palette = palette,
            phase = phase,
            peaks = peaks,
            intensity = intensity,
            isGlowPass = isGlowPass
        )
        VisualizerStyle.NEBULA_SMOKE -> drawNebulaSmokeVisualizer(
            frame = frame,
            config = config,
            palette = palette,
            phase = phase,
            intensity = intensity,
            isGlowPass = isGlowPass
        )
    }
}

internal fun bandColor(index: Int, total: Int, palette: VisualizerPalette, scheme: VisualizerColorScheme): Color {
    val t = (index.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)
    return if (scheme == VisualizerColorScheme.RAINBOW_PRISM) {
        Color.hsv((t * 320f) % 360f, 0.88f, 1f).copy(alpha = palette.primary.alpha)
    } else {
        if (t < 0.5f) lerp(palette.primary, palette.secondary, t * 2f)
        else lerp(palette.secondary, palette.tertiary, (t - 0.5f) * 2f)
    }
}

private fun DrawScope.drawClassicBars(
    spec: FloatArray,
    peaks: FloatArray,
    palette: VisualizerPalette,
    intensity: Float
) {
    val bars = 40
    val gap = size.width * 0.008f
    val barW = (size.width - gap * (bars + 1)) / bars
    val maxH = size.height * 0.86f
    val bottomY = size.height * 0.93f

    for (i in 0 until bars) {
        val bin = (i * spec.size) / bars
        val mag = (spec[bin] * intensity).coerceIn(0.02f, 1f)
        val barH = mag * maxH
        val x = gap + i * (barW + gap)
        val topY = bottomY - barH

        drawRoundRect(
            brush = Brush.verticalGradient(
                listOf(
                    palette.highlight.copy(alpha = 0.92f),
                    palette.primary,
                    palette.secondary.copy(alpha = 0.72f)
                ),
                startY = topY,
                endY = bottomY
            ),
            topLeft = Offset(x, topY),
            size = Size(barW, barH),
            cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
        )

        val peakY = bottomY - (peaks[bin].coerceIn(0.02f, 1f) * maxH)
        drawRoundRect(
            color = palette.highlight.copy(alpha = 0.88f),
            topLeft = Offset(x, peakY - 3.5f),
            size = Size(barW, 3.5f),
            cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
        )
    }
}

private fun DrawScope.drawMirrorSpectrum(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    beat: Float
) {
    val bars = 44
    val midY = size.height / 2f
    val barW = size.width / (bars * 1.4f)
    val step = size.width / bars
    for (i in 0 until bars) {
        val idx = (i * spec.size) / bars
        val mag = (spec[idx] * intensity).coerceIn(0.03f, 1f)
        val halfH = mag * (size.height * 0.42f)
        val x = i * step + (step - barW) * 0.5f
        val c = lerp(palette.primary, palette.secondary, i.toFloat() / bars)
        drawRoundRect(
            brush = Brush.verticalGradient(
                listOf(c.copy(alpha = 0.72f), c, c.copy(alpha = 0.72f)),
                startY = midY - halfH,
                endY = midY + halfH
            ),
            topLeft = Offset(x, midY - halfH),
            size = Size(barW, halfH * 2f),
            cornerRadius = CornerRadius(barW * 0.5f)
        )
    }
    drawLine(
        color = palette.highlight.copy(alpha = 0.30f + beat * 0.42f),
        start = Offset(0f, midY),
        end = Offset(size.width, midY),
        strokeWidth = 2.5f + beat * 3f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawLiquidContour(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float
) {
    val path = Path()
    val fillPath = Path()
    val count = 48
    val baseY = size.height * 0.85f
    path.moveTo(0f, baseY)
    fillPath.moveTo(0f, size.height)
    fillPath.lineTo(0f, baseY)

    var prevX = 0f
    var prevY = baseY
    for (i in 0 until count) {
        val x = (i.toFloat() / (count - 1)) * size.width
        val mag = (spec[(i * spec.size) / count] * intensity).coerceIn(0f, 1f)
        val wave = sin(phase * 2.5f + i * 0.25f) * 8f
        val y = (baseY - mag * size.height * 0.65f + wave).coerceIn(size.height * 0.08f, baseY)
        val cx = (prevX + x) * 0.5f
        path.cubicTo(cx, prevY, cx, y, x, y)
        fillPath.cubicTo(cx, prevY, cx, y, x, y)
        prevX = x
        prevY = y
    }
    fillPath.lineTo(size.width, size.height)
    fillPath.close()

    drawPath(
        path = fillPath,
        brush = Brush.verticalGradient(
            listOf(palette.primary.copy(alpha = 0.46f), palette.secondary.copy(alpha = 0.04f))
        )
    )
    drawPath(
        path = path,
        brush = Brush.horizontalGradient(listOf(palette.primary, palette.secondary, palette.tertiary)),
        style = Stroke(width = 5.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawCircularSpectrum(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float,
    beat: Float
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val baseR = min(size.width, size.height) * (0.22f + beat * 0.03f)
    val maxBar = min(size.width, size.height) * 0.24f
    val count = 64
    for (i in 0 until count) {
        val angle = (i.toFloat() / count) * 2f * PI.toFloat() + phase * 0.35f
        val mag = (spec[i % spec.size] * intensity).coerceIn(0.05f, 1f)
        val rOut = baseR + mag * maxBar
        val p1 = Offset(center.x + cos(angle) * baseR, center.y + sin(angle) * baseR)
        val p2 = Offset(center.x + cos(angle) * rOut, center.y + sin(angle) * rOut)
        val c = lerp(palette.primary, palette.secondary, i.toFloat() / count)
        drawLine(c, p1, p2, strokeWidth = 5.5f, cap = StrokeCap.Round)
    }
    drawCircle(
        brush = Brush.radialGradient(
            listOf(palette.primary.copy(alpha = 0.16f + beat * 0.18f), Color.Transparent),
            center = center,
            radius = baseR * 1.15f
        ),
        radius = baseR * 1.15f,
        center = center
    )
    drawCircle(
        color = palette.highlight.copy(alpha = 0.28f + beat * 0.35f),
        radius = baseR * 0.85f,
        center = center,
        style = Stroke(width = 3.5f, cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawDualRing(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float,
    bass: Float,
    treble: Float
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val dim = min(size.width, size.height)
    val innerR = dim * (0.15f + bass * 0.05f)
    val outerR = dim * (0.31f + treble * 0.04f)
    val count = 48
    for (i in 0 until count) {
        val a1 = (i.toFloat() / count) * 2f * PI.toFloat() + phase * 0.6f
        val a2 = (i.toFloat() / count) * 2f * PI.toFloat() - phase * 0.45f
        val bassMag = (spec[i % 16] * intensity).coerceIn(0.04f, 1f) * dim * 0.11f
        val trebMag = (spec[32 + (i % 32)] * intensity).coerceIn(0.04f, 1f) * dim * 0.14f

        drawLine(
            color = palette.primary.copy(alpha = 0.90f),
            start = Offset(center.x + cos(a1) * innerR, center.y + sin(a1) * innerR),
            end = Offset(center.x + cos(a1) * (innerR + bassMag), center.y + sin(a1) * (innerR + bassMag)),
            strokeWidth = 5f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = palette.secondary.copy(alpha = 0.90f),
            start = Offset(center.x + cos(a2) * outerR, center.y + sin(a2) * outerR),
            end = Offset(center.x + cos(a2) * (outerR + trebMag), center.y + sin(a2) * (outerR + trebMag)),
            strokeWidth = 4f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawRadialSunburst(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float,
    beat: Float
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.47f
    val rays = 36
    drawCircle(
        brush = Brush.radialGradient(
            listOf(palette.primary.copy(alpha = 0.45f + beat * 0.4f), Color.Transparent),
            center = center,
            radius = maxR * 0.78f
        ),
        radius = maxR * 0.78f,
        center = center
    )
    for (i in 0 until rays) {
        val ang = (i.toFloat() / rays) * 2f * PI.toFloat() + phase * 0.25f
        val mag = (spec[(i * 2) % spec.size] * intensity).coerceIn(0.08f, 1f)
        val r = maxR * (0.25f + mag * 0.75f)
        drawLine(
            brush = Brush.linearGradient(
                listOf(palette.highlight, lerp(palette.primary, palette.tertiary, i.toFloat() / rays)),
                start = center,
                end = Offset(center.x + cos(ang) * r, center.y + sin(ang) * r)
            ),
            start = center,
            end = Offset(center.x + cos(ang) * r, center.y + sin(ang) * r),
            strokeWidth = 3.5f + mag * 5f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawOscilloscope(
    waveform: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    beat: Float
) {
    if (waveform.isEmpty()) return
    val midY = size.height / 2f
    val amp = size.height * 0.36f * intensity
    val pathMain = Path()
    val pathEcho = Path()
    var prevX = 0f
    var prevY = midY + waveform[0] * amp
    var prevYEcho = midY + waveform[0] * amp * 0.55f
    pathMain.moveTo(prevX, prevY)
    pathEcho.moveTo(prevX, prevYEcho)

    for (i in 1 until waveform.size) {
        val x = (i.toFloat() / (waveform.size - 1).coerceAtLeast(1)) * size.width
        val y = midY + waveform[i] * amp
        val yEcho = midY + waveform[i] * amp * 0.55f
        val midX = (prevX + x) * 0.5f
        pathMain.quadraticTo(prevX, prevY, midX, (prevY + y) * 0.5f)
        pathEcho.quadraticTo(prevX, prevYEcho, midX, (prevYEcho + yEcho) * 0.5f)
        prevX = x
        prevY = y
        prevYEcho = yEcho
    }
    pathMain.lineTo(prevX, prevY)
    pathEcho.lineTo(prevX, prevYEcho)

    drawPath(
        pathEcho,
        color = palette.secondary.copy(alpha = 0.42f),
        style = Stroke(width = 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        pathMain,
        brush = Brush.horizontalGradient(listOf(palette.primary, palette.highlight, palette.tertiary)),
        style = Stroke(width = 5f + beat * 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawRibbonFlow(
    spec: FloatArray,
    waveform: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float
) {
    val layers = 4
    val midY = size.height / 2f
    for (l in 0 until layers) {
        val path = Path()
        val bandEnergy = spec[(l * 14).coerceIn(0, spec.lastIndex)] * intensity
        val color = when (l) {
            0 -> palette.primary
            1 -> palette.secondary
            2 -> palette.tertiary
            else -> palette.highlight
        }.copy(alpha = 0.72f - l * 0.12f)

        var prevX = 0f
        var prevY = midY
        for (i in 0..64) {
            val t = i / 64f
            val x = t * size.width
            val wf = waveform.getOrElse((t * (waveform.size - 1)).toInt()) { 0f }
            val env = sin(t * PI.toFloat())
            val y = midY + sin(t * 7f + phase * (1.5f + l * 0.4f) + l) * (size.height * 0.18f * (0.4f + bandEnergy)) * env +
                wf * size.height * 0.14f * intensity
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
            color = color,
            style = Stroke(width = 4.5f - l * 0.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

private fun DrawScope.drawTerrainGrid(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float,
    beat: Float
) {
    val horizonY = size.height * 0.36f
    val rows = 10
    val cols = 16
    for (r in 0 until rows) {
        val depth = (r.toFloat() / rows)
        val yBase = horizonY + depth * depth * (size.height - horizonY)
        val path = Path()
        var prevX = 0f
        var prevY = yBase
        for (c in 0..cols) {
            val nx = c.toFloat() / cols
            val perspectiveX = size.width * 0.5f + (nx - 0.5f) * size.width * (0.35f + depth * 0.9f)
            val mag = spec[((c + r * 3) % spec.size)] * intensity
            val elevation = mag * (45f * depth + 10f) * (1f + beat * 0.3f)
            val y = yBase - elevation
            if (c == 0) {
                path.moveTo(perspectiveX, y)
            } else {
                path.quadraticTo(prevX, prevY, (prevX + perspectiveX) * 0.5f, (prevY + y) * 0.5f)
            }
            prevX = perspectiveX
            prevY = y
        }
        path.lineTo(prevX, prevY)
        drawPath(
            path,
            color = lerp(palette.secondary, palette.primary, depth).copy(alpha = 0.42f + depth * 0.52f),
            style = Stroke(width = 2.2f + depth * 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
    // Soft sun disc with outer bloom
    val sunR = min(size.width, size.height) * (0.13f + beat * 0.02f)
    val sunCenter = Offset(size.width * 0.5f, horizonY - sunR * 0.35f + sin(phase) * 3f)
    drawCircle(
        brush = Brush.radialGradient(
            listOf(palette.tertiary.copy(alpha = 0.85f), palette.secondary.copy(alpha = 0.38f), Color.Transparent),
            center = sunCenter,
            radius = sunR * 1.45f
        ),
        radius = sunR * 1.45f,
        center = sunCenter
    )
}

private fun DrawScope.drawParticleConstellation(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float,
    beat: Float
) {
    val count = 28
    val pts = Array(count) { i ->
        val mag = spec[(i * 2) % spec.size] * intensity
        val rx = 0.5f + 0.42f * cos(phase * 0.4f + i * 1.37f)
        val ry = 0.5f + 0.42f * sin(phase * 0.52f + i * 2.11f - mag * 0.6f)
        Offset(rx * size.width, ry * size.height)
    }
    val maxDist = min(size.width, size.height) * (0.28f + beat * 0.08f)
    for (i in 0 until count) {
        for (j in i + 1 until count) {
            val dx = pts[i].x - pts[j].x
            val dy = pts[i].y - pts[j].y
            val dist = kotlin.math.sqrt(dx * dx + dy * dy)
            if (dist < maxDist) {
                val alpha = (1f - dist / maxDist) * 0.58f
                drawLine(palette.primary.copy(alpha = alpha), pts[i], pts[j], strokeWidth = 2f, cap = StrokeCap.Round)
            }
        }
        val r = (5f + spec[(i * 2) % spec.size] * 12f * intensity).coerceAtLeast(3f)
        val nodeColor = lerp(palette.primary, palette.secondary, i.toFloat() / count)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(palette.highlight.copy(alpha = 0.92f), nodeColor.copy(alpha = 0.55f), Color.Transparent),
                center = pts[i],
                radius = r * 1.45f
            ),
            radius = r * 1.45f,
            center = pts[i]
        )
    }
}

private fun DrawScope.drawEmberVortex(
    spec: FloatArray,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float,
    mid: Float
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.45f
    val particles = 56
    for (i in 0 until particles) {
        val t = i.toFloat() / particles
        val angle = t * 14f + phase * (1.2f + mid * 1.4f)
        val mag = spec[i % spec.size] * intensity
        val r = maxR * (0.1f + t * 0.85f) + mag * 18f
        val pos = Offset(center.x + cos(angle) * r, center.y + sin(angle) * r)
        val orbR = (4.5f + mag * 11f).coerceAtLeast(3f)
        val c = lerp(palette.tertiary, palette.primary, t)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(c.copy(alpha = 0.95f), c.copy(alpha = 0.40f), Color.Transparent),
                center = pos,
                radius = orbR * 1.45f
            ),
            radius = orbR * 1.45f,
            center = pos
        )
    }
}
