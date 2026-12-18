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
import com.example.model.ReactiveVisualizerColorMode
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
    gravityX: Float = 0f,
    gravityY: Float = 0f,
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
        gravityX = gravityX,
        gravityY = gravityY,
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
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    modifier: Modifier = Modifier
) {
    if (config.activeStyle.isVideoBackground || config.activeStyle.isDepthFamily) {
        Box(modifier = modifier)
        return
    }
    val glow = config.glowBlur.coerceIn(0f, 1f)
    val albumImageBitmap = remember(albumBitmap) { albumBitmap?.asImageBitmap() }
    val stereoBallistics = remember { StereoMeterBallistics() }
    val frameDtHolder = remember { FloatArray(1) { 1f / 60f } }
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
                    isGlowPass = true,
                    gravityX = gravityX,
                    gravityY = gravityY,
                    dtSec = frameDtHolder[0],
                    stereoBallistics = stereoBallistics
                )
            }
        }
        val useCrispForeground = config.activeStyle.isStereoMeter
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
            val dt = stereoBallistics.resolveCanvasDtSec(System.nanoTime())
            if (dt != null) {
                frameDtHolder[0] = dt
            }
            renderVisualizerFrame(
                frame = frameProvider(),
                config = config,
                phase = phaseProvider(),
                peaks = peaks,
                albumPrimary = albumPrimary,
                albumSecondary = albumSecondary,
                albumImageBitmap = albumImageBitmap,
                isGlowPass = false,
                gravityX = gravityX,
                gravityY = gravityY,
                dtSec = frameDtHolder[0],
                stereoBallistics = stereoBallistics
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
        beatIntensity = smoothScalar(current.beatIntensity, target.beatIntensity, metricAttack, 1f - exp(-9f * dt)).coerceIn(0f, 1f),
        kick = target.kick,
        snare = target.snare,
        hat = target.hat,
        kickCount = target.kickCount,
        snareCount = target.snareCount,
        hatCount = target.hatCount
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

data class ReactiveStemLevels(
    val bass: Float,
    val snare: Float,
    val hiHat: Float,
    val vocal: Float
)

fun computeReactiveStemLevels(
    frame: AudioAnalysisFrame,
    config: VisualizerConfig
): ReactiveStemLevels {
    val sensBoost = (0.65f + config.sensitivity * 0.45f).coerceIn(0.4f, 1.9f)
    val bass = if (config.reactiveBassEnabled) {
        (maxOf(frame.kick, frame.bass * 0.95f) * sensBoost).coerceIn(0f, 1f)
    } else 0f
    val snare = if (config.reactiveSnareEnabled) {
        (maxOf(frame.snare, frame.beatIntensity * 0.55f) * sensBoost).coerceIn(0f, 1f)
    } else 0f
    val hiHat = if (config.reactiveHiHatEnabled) {
        (maxOf(frame.hat, frame.treble * 0.78f) * sensBoost).coerceIn(0f, 1f)
    } else 0f
    val vocal = if (config.reactiveVocalsEnabled) {
        (maxOf(frame.vocal, frame.mid * 0.85f) * sensBoost).coerceIn(0f, 1f)
    } else 0f
    return ReactiveStemLevels(bass = bass, snare = snare, hiHat = hiHat, vocal = vocal)
}

fun resolveEffectiveVisualizerPalette(
    config: VisualizerConfig,
    albumPrimary: Color? = null,
    albumSecondary: Color? = null
): VisualizerPalette {
    if (!config.activeStyle.isReactiveStemStyle) {
        return resolveVisualizerPalette(config, albumPrimary, albumSecondary)
    }
    val base = when (config.reactiveColorMode) {
        ReactiveVisualizerColorMode.VIDEO_ORIGINAL -> {
            if (config.activeStyle == VisualizerStyle.RADIAL_FUME) {
                VisualizerPalette(
                    primary = Color(0xFF5D99AA),
                    secondary = Color(0xFF2B5463),
                    tertiary = Color(0xFF8EC8D6),
                    highlight = Color(0xFFE0F6FA)
                )
            } else {
                VisualizerPalette(
                    primary = Color(0xFF1E88FF),
                    secondary = Color(0xFF0B3FA3),
                    tertiary = Color(0xFF66C8FF),
                    highlight = Color(0xFFDDF5FF)
                )
            }
        }
        ReactiveVisualizerColorMode.ALBUM_ART -> {
            val defaultPrimary = if (config.activeStyle == VisualizerStyle.RADIAL_FUME) {
                Color(0xFF5D99AA)
            } else {
                Color(0xFF1E88FF)
            }
            val defaultSecondary = if (config.activeStyle == VisualizerStyle.RADIAL_FUME) {
                Color(0xFF2B5463)
            } else {
                Color(0xFF0B3FA3)
            }
            val primary = albumPrimary ?: defaultPrimary
            val secondary = albumSecondary ?: lerp(primary, defaultSecondary, 0.55f)
            val tertiary = lerp(primary, secondary, 0.45f)
            val highlight = lerp(primary, Color.White, 0.72f)
            VisualizerPalette(primary, secondary, tertiary, highlight)
        }
        ReactiveVisualizerColorMode.MANUAL -> {
            val manual = Color(config.reactiveManualColorHex)
            val secondary = lerp(manual, Color(0xFF0B1424), 0.52f)
            val tertiary = lerp(manual, Color.White, 0.34f)
            val highlight = lerp(manual, Color.White, 0.76f)
            VisualizerPalette(manual, secondary, tertiary, highlight)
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

internal fun DrawScope.renderVisualizerFrame(
    frame: AudioAnalysisFrame,
    config: VisualizerConfig,
    phase: Float,
    peaks: FloatArray,
    albumPrimary: Color? = null,
    albumSecondary: Color? = null,
    albumImageBitmap: ImageBitmap? = null,
    isGlowPass: Boolean = false,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    dtSec: Float = 1f / 60f,
    stereoBallistics: StereoMeterBallistics? = null
) {
    val rawPalette = resolveEffectiveVisualizerPalette(config, albumPrimary, albumSecondary)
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
    val artVisibility = config.effectiveAlbumArtVisibility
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

    if (glow > 0.05f && isGlowPass && !config.activeStyle.isVideoBackground && !config.activeStyle.isDepthFamily) {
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
        VisualizerStyle.OSCILLOSCOPE -> drawOscilloscope(frame.waveform, palette, intensity, frame.beatIntensity)
        VisualizerStyle.RIBBON_FLOW -> drawRibbonFlow(spec, frame.waveform, palette, intensity, phase)
        VisualizerStyle.PARTICLE_CONSTELLATION -> drawParticleConstellation(spec, palette, intensity, phase, frame.beatIntensity)
        VisualizerStyle.PSYCHEDELIC_PLASMA -> drawPsychedelicPlasma(spec, palette, intensity, phase, frame.bass)
        VisualizerStyle.WINAMP_PEAK -> drawWinampPeak(spec, peaks, palette, intensity)
        VisualizerStyle.CRT_PHOSPHOR -> drawCrtPhosphor(frame.waveform, palette, intensity, phase)
        VisualizerStyle.PIXEL_MATRIX -> drawPixelMatrix(spec, palette, intensity)
        VisualizerStyle.AUTO_MINIMAL -> drawAutoMinimal(frame, palette, intensity, phase)
        VisualizerStyle.STEREO_LED_VERTICAL -> drawStereoLedVertical(
            frame = frame,
            peaks = peaks,
            intensity = intensity,
            isGlowPass = isGlowPass,
            glow = glow,
            gravityX = gravityX,
            gravityY = gravityY,
            stereo3dEnabled = config.stereo3dDepthEnabled,
            dtSec = dtSec,
            ballistics = stereoBallistics
        )
        VisualizerStyle.STEREO_LED_HORIZONTAL -> drawStereoLedHorizontal(
            frame = frame,
            peaks = peaks,
            intensity = intensity,
            isGlowPass = isGlowPass,
            glow = glow,
            gravityX = gravityX,
            gravityY = gravityY,
            stereo3dEnabled = config.stereo3dDepthEnabled,
            dtSec = dtSec,
            ballistics = stereoBallistics
        )
        VisualizerStyle.VFD_STEREO_VU -> drawVfdStereoVu(
            frame = frame,
            peaks = peaks,
            intensity = intensity,
            isGlowPass = isGlowPass,
            glow = glow,
            gravityX = gravityX,
            gravityY = gravityY,
            stereo3dEnabled = config.stereo3dDepthEnabled,
            dtSec = dtSec,
            ballistics = stereoBallistics,
            artVisibility = artVisibility
        )
        VisualizerStyle.GOLD_WATTS_VU -> drawGoldWattsStereoVu(
            frame = frame,
            peaks = peaks,
            intensity = intensity,
            isGlowPass = isGlowPass,
            glow = glow,
            gravityX = gravityX,
            gravityY = gravityY,
            stereo3dEnabled = config.stereo3dDepthEnabled,
            dtSec = dtSec,
            ballistics = stereoBallistics,
            artVisibility = artVisibility
        )
        VisualizerStyle.STEREO_NEON_DOTS -> drawStereoNeonDots(
            frame = frame,
            peaks = peaks,
            intensity = intensity,
            isGlowPass = isGlowPass,
            glow = glow,
            gravityX = gravityX,
            gravityY = gravityY,
            stereo3dEnabled = config.stereo3dDepthEnabled,
            dtSec = dtSec,
            ballistics = stereoBallistics,
            artVisibility = artVisibility
        )
        VisualizerStyle.STEREO_VFD_TAPE -> drawStereoVfdTapeDeck(
            frame = frame,
            peaks = peaks,
            intensity = intensity,
            isGlowPass = isGlowPass,
            glow = glow,
            gravityX = gravityX,
            gravityY = gravityY,
            stereo3dEnabled = config.stereo3dDepthEnabled,
            dtSec = dtSec,
            ballistics = stereoBallistics,
            artVisibility = artVisibility
        )
        VisualizerStyle.STEREO_CONSOLE_GREEN -> drawStereoConsoleGreen(
            frame = frame,
            peaks = peaks,
            intensity = intensity,
            isGlowPass = isGlowPass,
            glow = glow,
            gravityX = gravityX,
            gravityY = gravityY,
            stereo3dEnabled = config.stereo3dDepthEnabled,
            dtSec = dtSec,
            ballistics = stereoBallistics,
            artVisibility = artVisibility
        )
        VisualizerStyle.RADIAL_FUME -> drawRadialFume(
            stems = computeReactiveStemLevels(frame, config),
            palette = palette,
            intensity = intensity,
            phase = phase
        )
        VisualizerStyle.SAPPHIRE_WISP -> drawSapphireWisp(
            stems = computeReactiveStemLevels(frame, config),
            palette = palette,
            intensity = intensity,
            phase = phase
        )
        VisualizerStyle.VIDEO_BACKGROUND -> Unit
        VisualizerStyle.DEPTH_STAGE -> Unit
        VisualizerStyle.GAUSSIAN_3D_SPLAT -> Unit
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

private fun DrawScope.drawRadialFume(
    stems: ReactiveStemLevels,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float
) {
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    val maxR = min(size.width, size.height) * 0.44f
    val center = Offset(cx, cy)

    // Layered concentric turbulent cymatic fume rings
    val ringCount = 5
    for (ring in 0 until ringCount) {
        val norm = ring / (ringCount - 1f)
        val bassExpand = 1f + stems.bass * (0.14f + norm * 0.22f) * intensity
        val baseR = maxR * (0.20f + norm * 0.72f) * bassExpand
        val path = Path()
        val steps = 72
        for (i in 0..steps) {
            val a = (i.toFloat() / steps) * 2f * PI.toFloat()
            val ridge = sin(a * (9f + ring * 2f) + phase * (0.9f + ring * 0.2f)) * (0.07f + stems.snare * 0.08f) +
                cos(a * 5f - phase * 0.6f) * (0.05f + stems.bass * 0.06f)
            val r = baseR * (1f + ridge)
            val px = cx + cos(a) * r
            val py = cy + sin(a) * r * 0.88f
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        val ringColor = when (ring) {
            0 -> lerp(palette.tertiary, palette.highlight, (0.25f + stems.vocal * 0.55f).coerceIn(0f, 1f))
            1, 2 -> palette.primary
            else -> palette.secondary
        }
        val strokeW = (maxR * (0.11f - norm * 0.03f)).coerceAtLeast(3f)
        drawPath(
            path = path,
            color = ringColor.copy(alpha = (0.78f - norm * 0.28f + stems.snare * 0.16f).coerceIn(0.18f, 0.95f)),
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    // Radiating cymatic spoke ribs
    val spokes = 22
    for (s in 0 until spokes) {
        val ang = (s.toFloat() / spokes) * 2f * PI.toFloat() + sin(phase * 0.4f + s) * 0.05f
        val r0 = maxR * 0.12f
        val r1 = maxR * (0.48f + 0.18f * stems.bass + 0.14f * stems.snare)
        val p0 = Offset(cx + cos(ang) * r0, cy + sin(ang) * r0 * 0.88f)
        val p1 = Offset(cx + cos(ang) * r1, cy + sin(ang) * r1 * 0.88f)
        drawLine(
            color = palette.tertiary.copy(alpha = (0.35f + stems.vocal * 0.35f).coerceIn(0.15f, 0.85f)),
            start = p0,
            end = p1,
            strokeWidth = (maxR * 0.025f).coerceAtLeast(2f),
            cap = StrokeCap.Round
        )
    }

    // Hi-hat edge mist speckles
    val sparkAlpha = (0.25f + stems.hiHat * 0.70f).coerceIn(0.1f, 0.95f)
    for (i in 0 until 24) {
        val a = (i / 24f) * 2f * PI.toFloat() + phase * 0.35f
        val rr = maxR * (0.82f + 0.14f * sin(i * 3.1f + phase) + stems.bass * 0.12f)
        drawCircle(
            color = palette.highlight.copy(alpha = sparkAlpha * 0.65f),
            radius = (2.5f + stems.hiHat * 4.5f).coerceAtLeast(2f),
            center = Offset(cx + cos(a) * rr, cy + sin(a) * rr * 0.88f)
        )
    }

    // Central cymatic eye
    drawCircle(
        brush = Brush.radialGradient(
            listOf(
                palette.highlight.copy(alpha = (0.45f + stems.vocal * 0.48f).coerceIn(0.2f, 0.95f)),
                palette.primary.copy(alpha = 0.28f),
                Color.Transparent
            ),
            center = center,
            radius = (maxR * (0.22f + stems.vocal * 0.10f)).coerceAtLeast(8f)
        ),
        radius = (maxR * (0.22f + stems.vocal * 0.10f)).coerceAtLeast(8f),
        center = center
    )
}

private fun DrawScope.drawSapphireWisp(
    stems: ReactiveStemLevels,
    palette: VisualizerPalette,
    intensity: Float,
    phase: Float
) {
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    val center = Offset(cx, cy)
    val scale = min(size.width, size.height) * 0.45f

    // 4-quadrant symmetric glowing wisp tendrils
    val outerGlowR = (scale * (0.85f + stems.bass * 0.25f)).coerceAtLeast(16f)
    drawCircle(
        brush = Brush.radialGradient(
            listOf(
                palette.primary.copy(alpha = (0.38f + stems.bass * 0.44f).coerceIn(0.15f, 0.9f)),
                palette.secondary.copy(alpha = 0.22f),
                Color.Transparent
            ),
            center = center,
            radius = outerGlowR
        ),
        radius = outerGlowR,
        center = center
    )

    // Symmetric horizontal crescent energy arcs driven by Snare + Vocals
    val arcSpread = scale * (0.34f + stems.snare * 0.18f * intensity)
    val arcHeight = scale * (0.38f + stems.vocal * 0.16f)
    for (side in listOf(-1f, 1f)) {
        val path = Path().apply {
            moveTo(cx + side * arcSpread * 0.42f, cy - arcHeight)
            quadraticTo(
                cx + side * (arcSpread * (1.18f + stems.snare * 0.24f)),
                cy,
                cx + side * arcSpread * 0.42f,
                cy + arcHeight
            )
        }
        drawPath(
            path = path,
            color = palette.primary.copy(alpha = (0.50f + stems.snare * 0.45f).coerceIn(0.25f, 1f)),
            style = Stroke(width = (scale * (0.06f + stems.snare * 0.04f)).coerceAtLeast(3f), cap = StrokeCap.Round)
        )
        drawPath(
            path = path,
            color = palette.highlight.copy(alpha = (0.45f + stems.snare * 0.50f).coerceIn(0.2f, 1f)),
            style = Stroke(width = (scale * 0.022f).coerceAtLeast(1.5f), cap = StrokeCap.Round)
        )
    }

    // Winged corner wisp filaments driven by Hi-Hat + phase
    for (qY in listOf(-1f, 1f)) {
        for (qX in listOf(-1f, 1f)) {
            for (layer in 0 until 3) {
                val frac = (layer + 1) / 3f
                val wispPath = Path().apply {
                    moveTo(cx + qX * scale * 0.15f, cy + qY * scale * (0.28f + frac * 0.16f))
                    quadraticTo(
                        cx + qX * scale * (0.55f + frac * 0.22f),
                        cy + qY * scale * (0.42f + 0.08f * sin(phase + layer)),
                        cx + qX * scale * (0.85f + stems.hiHat * 0.14f),
                        cy + qY * scale * (0.64f + frac * 0.18f)
                    )
                }
                drawPath(
                    path = wispPath,
                    color = palette.tertiary.copy(alpha = (0.24f + stems.hiHat * 0.48f).coerceIn(0.12f, 0.85f)),
                    style = Stroke(width = (scale * 0.018f).coerceAtLeast(1.5f), cap = StrokeCap.Round)
                )
            }
        }
    }

    // Central luminous diamond/lens core bursting on Bass & Vocals
    val coreRadius = (scale * (0.20f + stems.bass * 0.24f * intensity + stems.vocal * 0.08f)).coerceAtLeast(10f)
    drawCircle(
        brush = Brush.radialGradient(
            listOf(
                palette.highlight.copy(alpha = (0.70f + stems.bass * 0.30f).coerceIn(0.4f, 1f)),
                palette.tertiary.copy(alpha = (0.55f + stems.vocal * 0.35f).coerceIn(0.25f, 0.92f)),
                palette.primary.copy(alpha = 0.20f),
                Color.Transparent
            ),
            center = center,
            radius = coreRadius
        ),
        radius = coreRadius,
        center = center
    )
}
