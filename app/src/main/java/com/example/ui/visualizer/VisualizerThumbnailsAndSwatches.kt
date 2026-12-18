package com.example.ui.visualizer

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.AudioAnalysisFrame
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun VisualizerColorPaletteSelector(
    selectedScheme: VisualizerColorScheme,
    customAccentHex: Long,
    albumColors: Pair<Color?, Color?> = null to null,
    onSelectScheme: (VisualizerColorScheme) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "color_scheme_"
) {
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp)
    ) {
        items(VisualizerColorScheme.entries, key = { it.name }) { scheme ->
            VisualizerColorSwatchIcon(
                scheme = scheme,
                isSelected = selectedScheme == scheme,
                customAccentHex = customAccentHex,
                albumColors = albumColors,
                onClick = { onSelectScheme(scheme) },
                modifier = Modifier.testTag("$testTagPrefix${scheme.name}")
            )
        }
    }
}

@Composable
fun VisualizerColorSwatchIcon(
    scheme: VisualizerColorScheme,
    isSelected: Boolean,
    customAccentHex: Long,
    albumColors: Pair<Color?, Color?>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val swatchColors = remember(scheme, customAccentHex, albumColors.first, albumColors.second) {
        schemeSwatchColors(scheme, customAccentHex, albumColors.first, albumColors.second)
    }
    val ringColor = if (isSelected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = "${scheme.label} color palette"
                selected = isSelected
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(if (isSelected) 42.dp else 36.dp)
                .clip(CircleShape)
                .border(
                    width = if (isSelected) 2.5.dp else 1.2.dp,
                    color = ringColor,
                    shape = CircleShape
                )
                .padding(3.dp)
                .clip(CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (scheme == VisualizerColorScheme.RAINBOW_PRISM) {
                    drawCircle(
                        brush = Brush.sweepGradient(swatchColors)
                    )
                } else {
                    val count = swatchColors.size.coerceAtLeast(1)
                    val sweep = 360f / count
                    for (i in 0 until count) {
                        drawArc(
                            color = swatchColors[i],
                            startAngle = -90f + i * sweep,
                            sweepAngle = sweep + 1f,
                            useCenter = true,
                            topLeft = Offset.Zero,
                            size = Size(size.width, size.height)
                        )
                    }
                }
            }

            if (scheme == VisualizerColorScheme.ALBUM_ART) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isSelected) Icons.Default.Check else Icons.Default.Palette,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            } else if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

private fun schemeSwatchColors(
    scheme: VisualizerColorScheme,
    customAccentHex: Long,
    albumPrimary: Color?,
    albumSecondary: Color?
): List<Color> = when (scheme) {
    VisualizerColorScheme.ALBUM_ART -> listOf(
        albumPrimary ?: Color(customAccentHex),
        albumSecondary ?: Color(0xFF7C4DFF),
        Color(0xFF00E5FF)
    )
    VisualizerColorScheme.CYBER_CYAN -> listOf(
        Color(0xFF00E5FF),
        Color(0xFF7C4DFF),
        Color(0xFF00E676)
    )
    VisualizerColorScheme.NEON_VIOLET -> listOf(
        Color(0xFFB388FF),
        Color(0xFFFF4081),
        Color(0xFF00E5FF)
    )
    VisualizerColorScheme.SUNSET_EMBER -> listOf(
        Color(0xFFFF6E40),
        Color(0xFFFFC400),
        Color(0xFFFF1744)
    )
    VisualizerColorScheme.EMERALD_MATRIX -> listOf(
        Color(0xFF00E676),
        Color(0xFF1DE9B6),
        Color(0xFF76FF03)
    )
    VisualizerColorScheme.RAINBOW_PRISM -> listOf(
        Color(0xFFFF1744),
        Color(0xFFFFC400),
        Color(0xFF00E676),
        Color(0xFF00E5FF),
        Color(0xFF7C4DFF),
        Color(0xFFFF4081),
        Color(0xFFFF1744)
    )
    VisualizerColorScheme.MONOCHROME_ICE -> listOf(
        Color(0xFFE3F2FD),
        Color(0xFF90CAF9),
        Color(0xFF42A5F5)
    )
}

@Composable
fun VisualizerStyleThumbnail(
    style: VisualizerStyle,
    config: VisualizerConfig,
    albumColors: Pair<Color?, Color?>,
    modifier: Modifier = Modifier
) {
    if (style == VisualizerStyle.VIDEO_BACKGROUND) {
        val context = LocalContext.current
        val activeVideo = remember(config.selectedVideoId, config.userVideos) { config.activeVideo() }
        val videoFrame by produceState<Bitmap?>(initialValue = null, activeVideo.id, activeVideo.filePath) {
            value = withContext(Dispatchers.IO) {
                VideoLibraryManager.loadVideoThumbnail(context, activeVideo)
            }
        }
        Box(
            modifier = modifier.background(
                Brush.linearGradient(
                    listOf(Color(0xFF0A1424), Color(0xFF150E24))
                )
            ),
            contentAlignment = Alignment.Center
        ) {
            val bmp = videoFrame
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = style.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (bmp != null) Icons.Default.PlayCircleOutline else Icons.Default.Videocam,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        return
    }

    val density = LocalDensity.current
    val thumbnail = remember(
        style.index,
        config.colorScheme,
        config.customAccentHex,
        config.reactiveColorMode,
        config.reactiveManualColorHex,
        config.useOledBlackBg,
        config.backgroundHex,
        albumColors.first,
        albumColors.second
    ) {
        renderStaticStyleThumbnail(
            style = style,
            config = config,
            albumPrimary = albumColors.first,
            albumSecondary = albumColors.second,
            density = density
        )
    }

    Image(
        bitmap = thumbnail,
        contentDescription = style.title,
        contentScale = ContentScale.Crop,
        modifier = modifier
    )
}

private fun renderStaticStyleThumbnail(
    style: VisualizerStyle,
    config: VisualizerConfig,
    albumPrimary: Color?,
    albumSecondary: Color?,
    density: androidx.compose.ui.unit.Density
): ImageBitmap {
    val widthPx = 280
    val heightPx = 200
    val androidBitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val bitmap = androidBitmap.asImageBitmap()
    val composeCanvas = ComposeCanvas(bitmap)
    val drawScope = CanvasDrawScope()

    val previewConfig = config.copy(
        styleIndex = style.index,
        glowBlur = 0.25f,
        intensity = 1.15f,
        brightness = 1.0f,
        transparency = 1.0f
    )
    val bgColor = if (previewConfig.useOledBlackBg) Color.Black else Color(previewConfig.backgroundHex)
    val sampleFrame = buildThumbnailSampleFrame()
    val peaks = FloatArray(68) { idx ->
        if (idx < 64) (sampleFrame.spectrum[idx] * 1.12f).coerceIn(0.18f, 0.96f)
        else 0.72f
    }

    drawScope.draw(
        density = density,
        layoutDirection = LayoutDirection.Ltr,
        canvas = composeCanvas,
        size = Size(widthPx.toFloat(), heightPx.toFloat())
    ) {
        drawRect(color = bgColor, size = size)
        if (style == VisualizerStyle.GAUSSIAN_3D_SPLAT) {
            drawGaussianSplatThumbnail(
                primary = albumPrimary ?: Color(previewConfig.customAccentHex),
                secondary = albumSecondary ?: Color(0xFF7C4DFF)
            )
        } else if (style.isDepthFamily) {
            drawDepthStageThumbnail(
                primary = albumPrimary ?: Color(previewConfig.customAccentHex),
                secondary = albumSecondary ?: Color(0xFF7C4DFF)
            )
        } else {
            renderVisualizerFrame(
                frame = sampleFrame,
                config = previewConfig,
                phase = 1.35f,
                peaks = peaks,
                albumPrimary = albumPrimary,
                albumSecondary = albumSecondary,
                albumImageBitmap = null,
                isGlowPass = false
            )
        }
    }
    return bitmap
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGaussianSplatThumbnail(
    primary: Color,
    secondary: Color
) {
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(secondary.copy(alpha = 0.24f), primary.copy(alpha = 0.12f), Color.Transparent),
            center = Offset(cx, cy),
            radius = size.width * 0.62f
        )
    )
    // Tilted uncropped card silhouette reconstructed out of glowing volumetric Gaussian ellipsoids
    val splats = 160
    for (i in 0 until splats) {
        val u = ((0.5 + i * 0.7548776) % 1.0).toFloat() * 2f - 1f
        val v = ((0.5 + i * 0.5698403) % 1.0).toFloat() * 2f - 1f
        val depth = kotlin.math.exp((-(u * u + v * v) * 1.15f).toDouble()).toFloat()
        val px = cx + u * size.width * 0.34f + depth * 6f
        val py = cy + v * size.height * 0.36f - depth * 8f
        val radius = (7f + depth * 11f)
        val col = androidx.compose.ui.graphics.lerp(secondary, primary, (u * 0.5f + 0.5f) * 0.65f + depth * 0.35f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(col.copy(alpha = 0.62f + depth * 0.30f), Color.Transparent),
                center = Offset(px, py),
                radius = radius
            ),
            radius = radius,
            center = Offset(px, py)
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDepthStageThumbnail(
    primary: Color,
    secondary: Color
) {
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(primary.copy(alpha = 0.28f), secondary.copy(alpha = 0.14f), Color.Transparent),
            center = Offset(size.width * 0.5f, size.height * 0.45f),
            radius = size.width * 0.65f
        )
    )
    val cols = 26
    val rows = 18
    val cx = size.width * 0.5f
    val cy = size.height * 0.52f
    for (r in 0 until rows) {
        val ny = (r / (rows - 1f)) * 2f - 1f
        for (c in 0 until cols) {
            val nx = (c / (cols - 1f)) * 2f - 1f
            val dist = kotlin.math.sqrt(nx * nx + ny * ny)
            val elevation = kotlin.math.exp((-dist * dist * 1.45f).toDouble()).toFloat()
            val persp = 1f / (1f - elevation * 0.24f)
            val px = cx + nx * size.width * 0.36f * persp
            val py = cy + ny * size.height * 0.34f * persp - elevation * size.height * 0.10f
            val t = ((nx + 1f) * 0.5f * 0.7f + (1f - dist).coerceIn(0f, 1f) * 0.3f).coerceIn(0f, 1f)
            val dotColor = androidx.compose.ui.graphics.lerp(secondary, primary, t)
                .copy(alpha = (0.35f + elevation * 0.65f).coerceIn(0f, 1f))
            drawCircle(
                color = dotColor,
                radius = 1.8f + elevation * 2.4f,
                center = Offset(px, py)
            )
        }
    }
}

private fun buildThumbnailSampleFrame(): AudioAnalysisFrame {
    val spectrum = FloatArray(64) { i ->
        val t = i / 63f
        val bassBump = 0.78f * kotlin.math.exp((-t * 4.2f).toDouble()).toFloat()
        val midWave = 0.42f * (0.5f + 0.5f * sin(t * 11f + 0.4f))
        val trebleLift = 0.24f * cos(t * 7f)
        (bassBump + midWave + trebleLift).coerceIn(0.14f, 0.95f)
    }
    val waveform = FloatArray(128) { i ->
        val t = i / 127f
        (0.58f * sin(t * 4f * PI.toFloat()) + 0.26f * cos(t * 11f * PI.toFloat())).coerceIn(-0.95f, 0.95f)
    }
    return AudioAnalysisFrame(
        spectrum = spectrum,
        waveform = waveform,
        bass = 0.78f,
        mid = 0.64f,
        treble = 0.52f,
        rms = 0.66f,
        peakDb = -6f,
        beatIntensity = 0.72f,
        leftLevel = 0.80f,
        rightLevel = 0.66f,
        leftRmsLevel = 0.70f,
        rightRmsLevel = 0.56f,
        leftDb = -5.5f,
        rightDb = -8.2f,
        leftRmsDb = -7.5f,
        rightRmsDb = -10.5f,
        isTrueStereo = true,
        timestampMs = 1_000L
    )
}
