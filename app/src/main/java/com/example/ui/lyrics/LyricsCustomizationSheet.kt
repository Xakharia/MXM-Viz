package com.example.ui.lyrics

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AudioAnalysisFrame
import com.example.model.BigLyricAnimation
import com.example.model.BigLyricColorOption
import com.example.model.KineticLyricColorMode
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontFamily
import com.example.model.LyricFontSize
import com.example.model.LyricVisualEffect
import com.example.model.LyricsUiState
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerConfig
import com.example.model.WordZoomLevel
import com.example.ui.theme.toComposeFontFamily
import com.example.ui.visualizer.StageLivePreviewBox
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricsCustomizationSheet(
    lyricFontSize: LyricFontSize,
    lyricFontFamily: LyricFontFamily,
    bigLyricAnimation: BigLyricAnimation,
    bigLyricColor: BigLyricColorOption,
    bigLyricTransparencyPercent: Int,
    onSelectFontSize: (LyricFontSize) -> Unit,
    onSelectFontFamily: (LyricFontFamily) -> Unit,
    onSelectBigLyricAnimation: (BigLyricAnimation) -> Unit,
    onSelectBigLyricColor: (BigLyricColorOption) -> Unit,
    onSetBigLyricTransparencyPercent: (Int) -> Unit,
    lyricVisualEffect: LyricVisualEffect = LyricVisualEffect.NONE,
    onSelectVisualEffect: (LyricVisualEffect) -> Unit = {},
    classicWordMode: ModernLyricWordMode = ModernLyricWordMode.LINE_BY_LINE,
    onSelectClassicWordMode: (ModernLyricWordMode) -> Unit = {},
    hasCustomBigLyricPosition: Boolean = false,
    onResetBigLyricPosition: () -> Unit = {},
    lyricEngineStyle: LyricEngineStyle = LyricEngineStyle.MODERN,
    modernAnimationStyle: ModernLyricAnimationStyle = ModernLyricAnimationStyle.CINEMATIC,
    modernWordMode: ModernLyricWordMode = ModernLyricWordMode.WORD_BY_WORD,
    modernWordZoomEnabled: Boolean = true,
    modernNeonStyle: ModernLyricNeonStyle = ModernLyricNeonStyle.SMOOTH,
    modernIntensity: Float = 1.0f,
    modernSpeed: Float = 1.0f,
    modernAnimationsEnabled: Boolean = true,
    onSelectEngineStyle: (LyricEngineStyle) -> Unit = {},
    onSelectModernAnimationStyle: (ModernLyricAnimationStyle) -> Unit = {},
    onSelectModernWordMode: (ModernLyricWordMode) -> Unit = {},
    onSetModernWordZoomEnabled: (Boolean) -> Unit = {},
    onSelectModernNeonStyle: (ModernLyricNeonStyle) -> Unit = {},
    onSetModernIntensity: (Float) -> Unit = {},
    onSetModernSpeed: (Float) -> Unit = {},
    onSetModernAnimationsEnabled: (Boolean) -> Unit = {},
    hasCustomModernLyricPosition: Boolean = false,
    onResetModernLyricPosition: () -> Unit = {},
    modernDragEnabled: Boolean = true,
    onSetModernDragEnabled: (Boolean) -> Unit = {},
    modernDoubleTapStyleEnabled: Boolean = true,
    onSetModernDoubleTapStyleEnabled: (Boolean) -> Unit = {},
    cinemaIntensity: Float = 1.0f,
    cinemaSpeed: Float = 1.0f,
    cinemaScale: Float = 1.0f,
    cinemaSpacing: Float = 1.0f,
    cinemaOpacity: Float = 0.95f,
    cinemaMatchVideoMotion: Boolean = true,
    cinemaColorMode: KineticLyricColorMode = KineticLyricColorMode.ARTWORK_NEON,
    onSetCinemaIntensity: (Float) -> Unit = {},
    onSetCinemaSpeed: (Float) -> Unit = {},
    onSetCinemaScale: (Float) -> Unit = {},
    onSetCinemaSpacing: (Float) -> Unit = {},
    onSetCinemaOpacity: (Float) -> Unit = {},
    onSetCinemaMatchVideoMotion: (Boolean) -> Unit = {},
    onSetCinemaColorMode: (KineticLyricColorMode) -> Unit = {},
    wordZoomLevel: WordZoomLevel = WordZoomLevel.ZOOM_2X,
    wordGapScale: Float = 1.0f,
    onSelectWordZoomLevel: (WordZoomLevel) -> Unit = {},
    onSetWordGapScale: (Float) -> Unit = {},
    charPreZoomEnabled: Boolean = true,
    onSetCharPreZoomEnabled: (Boolean) -> Unit = {},
    onEnterFullscreen: (() -> Unit)? = null,
    visualizerConfig: VisualizerConfig? = null,
    frame: AudioAnalysisFrame = AudioAnalysisFrame(),
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    albumBitmap: Bitmap? = null,
    albumColors: Pair<Color?, Color?> = null to null
) {
    val livePreviewConfig = (visualizerConfig ?: VisualizerConfig()).copy(
        showLyricsOverlay = true,
        lyricEngineStyle = lyricEngineStyle,
        modernLyricAnimationStyle = modernAnimationStyle,
        modernLyricWordMode = modernWordMode,
        modernLyricWordZoomEnabled = modernWordZoomEnabled,
        wordZoomLevel = wordZoomLevel,
        wordGapScale = wordGapScale,
        lyricCharPreZoomEnabled = charPreZoomEnabled,
        modernLyricNeonStyle = modernNeonStyle,
        modernLyricIntensity = modernIntensity,
        modernLyricSpeed = modernSpeed,
        modernLyricAnimationsEnabled = modernAnimationsEnabled,
        cinemaIntensity = cinemaIntensity,
        cinemaSpeed = cinemaSpeed,
        cinemaScale = cinemaScale,
        cinemaSpacing = cinemaSpacing,
        cinemaOpacity = cinemaOpacity,
        cinemaMatchVideoMotion = cinemaMatchVideoMotion,
        cinemaColorMode = cinemaColorMode,
        classicWordMode = classicWordMode,
        lyricFontSize = lyricFontSize,
        lyricFontFamily = lyricFontFamily,
        bigLyricAnimation = bigLyricAnimation,
        bigLyricColor = bigLyricColor,
        bigLyricTransparencyPercent = bigLyricTransparencyPercent,
        lyricVisualEffect = lyricVisualEffect
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("lyrics_customization_sheet"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Lyrics Engine & Visuals",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        StageLivePreviewBox(
            previewKey = "lyrics_sheet",
            frameProvider = { frame },
            config = livePreviewConfig,
            playback = playback,
            lyricsState = lyricsState,
            albumBitmap = albumBitmap,
            albumColors = albumColors,
            height = 170.dp,
            showLyricsPreview = true,
            testTag = "lyrics_sheet_live_preview"
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Lyric Engine Style",
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LyricEngineStyle.entries.forEach { engine ->
                    FilterChip(
                        selected = lyricEngineStyle == engine,
                        onClick = { onSelectEngineStyle(engine) },
                        label = {
                            Text(
                                when (engine) {
                                    LyricEngineStyle.MODERN -> "Modern Kinetic"
                                    LyricEngineStyle.CLASSIC -> "Classic"
                                    LyricEngineStyle.KINETIC -> "Kinetic"
                                }
                            )
                        },
                        modifier = Modifier.testTag("engine_style_chip_${engine.name}")
                    )
                }
            }
            Text(
                text = when (lyricEngineStyle) {
                    LyricEngineStyle.MODERN -> "Cinematic 3D depth, word-by-word neon focus, and audio-reactive typography."
                    LyricEngineStyle.CLASSIC -> "Legacy scrolling & big overlay lyric presets."
                    LyricEngineStyle.KINETIC -> "MXM Cinema: condensed uppercase typography, layered depth, and optional video motion lock."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (lyricEngineStyle == LyricEngineStyle.KINETIC) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Kinetic Color Effect",
                    style = MaterialTheme.typography.labelLarge
                )
                val (previewNeonPrimary, previewNeonSecondary) = resolveKineticArtworkNeonColors(
                    albumPrimary = albumColors.first,
                    albumSecondary = albumColors.second,
                    albumBitmap = albumBitmap
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KineticLyricColorMode.entries.forEach { mode ->
                        FilterChip(
                            selected = cinemaColorMode == mode,
                            onClick = { onSetCinemaColorMode(mode) },
                            leadingIcon = {
                                val swatchBrush = when (mode) {
                                    KineticLyricColorMode.ARTWORK_NEON -> Brush.linearGradient(
                                        listOf(previewNeonPrimary, previewNeonSecondary)
                                    )
                                    KineticLyricColorMode.WHITE -> Brush.linearGradient(
                                        listOf(Color.White, Color(0xFFE0E6F0))
                                    )
                                    KineticLyricColorMode.SLOW_RGB -> Brush.linearGradient(
                                        listOf(Color(0xFFFF3D77), Color(0xFF39FFB4), Color(0xFF4D88FF))
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(swatchBrush)
                                        .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                                )
                            },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("cinema_color_chip_${mode.name}")
                        )
                    }
                }
                Text(
                    text = when (cinemaColorMode) {
                        KineticLyricColorMode.ARTWORK_NEON -> "Glows in vivid neon colors extracted from the current track artwork."
                        KineticLyricColorMode.WHITE -> "Crisp classic high-contrast editorial white typography."
                        KineticLyricColorMode.SLOW_RGB -> "Cycles smoothly and slowly through random vivid RGB hues."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                val clamped = cinemaIntensity.coerceIn(0.2f, 1.5f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Motion Intensity",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "${(clamped * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("cinema_intensity_value")
                    )
                }
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Slider(
                        value = clamped,
                        onValueChange = { onSetCinemaIntensity(it.coerceIn(0.2f, 1.5f)) },
                        valueRange = 0.2f..1.5f,
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .testTag("cinema_intensity_slider")
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                val clamped = cinemaSpeed.coerceIn(0.5f, 1.8f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Animation Speed",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "${"%.1f".format(Locale.US, clamped)}x",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("cinema_speed_value")
                    )
                }
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Slider(
                        value = clamped,
                        onValueChange = { onSetCinemaSpeed(it.coerceIn(0.5f, 1.8f)) },
                        valueRange = 0.5f..1.8f,
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .testTag("cinema_speed_slider")
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                val clamped = cinemaScale.coerceIn(0.6f, 1.6f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Typography Scale",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "${(clamped * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("cinema_scale_value")
                    )
                }
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Slider(
                        value = clamped,
                        onValueChange = { onSetCinemaScale(it.coerceIn(0.6f, 1.6f)) },
                        valueRange = 0.6f..1.6f,
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .testTag("cinema_scale_slider")
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                val clamped = cinemaSpacing.coerceIn(0.6f, 1.6f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Layer Spacing",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "${(clamped * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("cinema_spacing_value")
                    )
                }
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Slider(
                        value = clamped,
                        onValueChange = { onSetCinemaSpacing(it.coerceIn(0.6f, 1.6f)) },
                        valueRange = 0.6f..1.6f,
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .testTag("cinema_spacing_slider")
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                val clamped = cinemaOpacity.coerceIn(0.3f, 1.0f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Text Opacity",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "${(clamped * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("cinema_opacity_value")
                    )
                }
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Slider(
                        value = clamped,
                        onValueChange = { onSetCinemaOpacity(it.coerceIn(0.3f, 1.0f)) },
                        valueRange = 0.3f..1.0f,
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .testTag("cinema_opacity_slider")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Match Video Motion",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Track movement in looped video backgrounds and match kinetic drift",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = cinemaMatchVideoMotion,
                    onCheckedChange = onSetCinemaMatchVideoMotion,
                    modifier = Modifier.testTag("cinema_match_video_switch")
                )
            }

            if (onEnterFullscreen != null) {
                OutlinedButton(
                    onClick = onEnterFullscreen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cinema_fullscreen_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Fullscreen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(" Fullscreen Kinetic Mode", maxLines = 1)
                }
            }

            Spacer(Modifier.height(16.dp))
            return@Column
        }

        if (lyricEngineStyle == LyricEngineStyle.MODERN) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Kinetic Animation Style",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ModernLyricAnimationStyle.entries.forEach { style ->
                        FilterChip(
                            selected = modernAnimationStyle == style,
                            onClick = { onSelectModernAnimationStyle(style) },
                            label = { Text(style.label) },
                            modifier = Modifier.testTag("modern_style_chip_${style.name}")
                        )
                    }
                }
                Text(
                    text = modernAnimationStyle.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Synchronization Reveal",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ModernLyricWordMode.entries.forEach { mode ->
                        FilterChip(
                            selected = modernWordMode == mode,
                            onClick = { onSelectModernWordMode(mode) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("modern_word_mode_chip_${mode.name}")
                        )
                    }
                }
                Text(
                    text = "Synced timestamps drive progressive highlight; plain lyrics use line-level transitions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (modernWordMode == ModernLyricWordMode.WORD_BY_WORD) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Word Zoom In / Out",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Wraps the full sentence cleanly; smoothly zooms in active & sung words with ease-in-out and scrolls long lines smoothly",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = modernWordZoomEnabled,
                        onCheckedChange = onSetModernWordZoomEnabled,
                        enabled = modernAnimationsEnabled,
                        modifier = Modifier.testTag("modern_word_zoom_switch")
                    )
                }

                if (modernWordZoomEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Word Zoom Strength",
                            style = MaterialTheme.typography.labelLarge
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            WordZoomLevel.entries.forEach { level ->
                                FilterChip(
                                    selected = wordZoomLevel == level,
                                    onClick = { onSelectWordZoomLevel(level) },
                                    enabled = modernAnimationsEnabled,
                                    label = { Text(level.label) },
                                    modifier = Modifier.testTag("modern_zoom_level_chip_${level.name}")
                                )
                            }
                        }
                        Text(
                            text = "2x default; scales active word smoothly and zooms out other words if needed to fit the line.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    val clampedGap = wordGapScale.coerceIn(0.5f, 2.5f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Words Gap",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = "${(clampedGap * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("modern_word_gap_value")
                        )
                    }
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Slider(
                            value = clampedGap,
                            onValueChange = { onSetWordGapScale(it.coerceIn(0.5f, 2.5f)) },
                            valueRange = 0.5f..2.5f,
                            modifier = Modifier
                                .fillMaxWidth(0.62f)
                                .testTag("modern_word_gap_slider")
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Active Word Neon Light Effect",
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ModernLyricNeonStyle.entries.forEach { style ->
                            FilterChip(
                                selected = modernNeonStyle == style,
                                onClick = { onSelectModernNeonStyle(style) },
                                enabled = modernAnimationsEnabled,
                                label = { Text(style.label) },
                                modifier = Modifier.testTag("modern_neon_style_chip_${style.name}")
                            )
                        }
                    }
                    Text(
                        text = if (modernNeonStyle == ModernLyricNeonStyle.FLICKER) {
                            "Flickering electric neon tube glow on active word while inactive words stay unlit."
                        } else {
                            "Smooth continuous neon illumination on active word while inactive words stay unlit."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Floating Letter-by-Letter Pre-Zoom",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Slowly floats and zooms upcoming letters one by one using average word timing",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = charPreZoomEnabled,
                    onCheckedChange = onSetCharPreZoomEnabled,
                    enabled = modernAnimationsEnabled,
                    modifier = Modifier.testTag("lyric_char_pre_zoom_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Kinetic Animations",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Disable for crisp static high-contrast lyrics",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = modernAnimationsEnabled,
                    onCheckedChange = onSetModernAnimationsEnabled,
                    modifier = Modifier.testTag("modern_anim_enabled_switch")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                val clampedIntensity = modernIntensity.coerceIn(0.2f, 1.5f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Motion & Glow Intensity",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "${(clampedIntensity * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("modern_intensity_value")
                    )
                }
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Slider(
                        value = clampedIntensity,
                        onValueChange = { onSetModernIntensity(it.coerceIn(0.2f, 1.5f)) },
                        valueRange = 0.2f..1.5f,
                        enabled = modernAnimationsEnabled,
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .testTag("modern_intensity_slider")
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                val clampedSpeed = modernSpeed.coerceIn(0.5f, 1.8f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Transition Speed",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "${"%.1f".format(Locale.US, clampedSpeed)}x",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("modern_speed_value")
                    )
                }
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Slider(
                        value = clampedSpeed,
                        onValueChange = { onSetModernSpeed(it.coerceIn(0.5f, 1.8f)) },
                        valueRange = 0.5f..1.8f,
                        enabled = modernAnimationsEnabled,
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .testTag("modern_speed_slider")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Drag & Drop Lyric Position",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Drag lyrics anywhere on the stage or lyrics screen to move them",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = modernDragEnabled,
                    onCheckedChange = onSetModernDragEnabled,
                    modifier = Modifier.testTag("modern_drag_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Lyric Position",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = if (hasCustomModernLyricPosition) {
                            "Custom dragged position active"
                        } else {
                            "Centered (0, 0)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = onResetModernLyricPosition,
                    modifier = Modifier.testTag("reset_modern_lyric_position_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.CenterFocusStrong,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(" Reset", maxLines = 1)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Double-Tap Lyric Changes Style",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Double-tap the lyric text to cycle styles & animations",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = modernDoubleTapStyleEnabled,
                    onCheckedChange = onSetModernDoubleTapStyleEnabled,
                    modifier = Modifier.testTag("modern_double_tap_style_switch")
                )
            }

            if (onEnterFullscreen != null) {
                OutlinedButton(
                    onClick = onEnterFullscreen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("modern_fullscreen_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Fullscreen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(" Fullscreen Lyrics Mode", maxLines = 1)
                }
            }

            Spacer(Modifier.height(16.dp))
            return@Column
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "Classic Stage Position",
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    text = if (hasCustomBigLyricPosition) {
                        "Custom dragged position saved • Drag text on stage to move"
                    } else {
                        "Centered • Drag lyric text on stage to reposition"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onResetBigLyricPosition,
                modifier = Modifier.testTag("reset_lyric_position_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CenterFocusStrong,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Text(" Reset", maxLines = 1)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Classic Reveal Mode (Word / Line)",
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ModernLyricWordMode.entries.forEach { mode ->
                    FilterChip(
                        selected = classicWordMode == mode,
                        onClick = { onSelectClassicWordMode(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("classic_word_mode_chip_${mode.name}")
                    )
                }
            }
            Text(
                text = "Choose wrapped Word-by-Word focus with smooth ease-in-out zoom & bold morph, or full line transitions across Classic styles.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "Floating Letter-by-Letter Pre-Zoom",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = "Slowly floats and zooms upcoming letters one by one in word & line modes",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = charPreZoomEnabled,
                onCheckedChange = onSetCharPreZoomEnabled,
                modifier = Modifier.testTag("lyric_char_pre_zoom_switch")
            )
        }

        if (classicWordMode == ModernLyricWordMode.WORD_BY_WORD) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Word Zoom Strength",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WordZoomLevel.entries.forEach { level ->
                        FilterChip(
                            selected = wordZoomLevel == level,
                            onClick = { onSelectWordZoomLevel(level) },
                            label = { Text(level.label) },
                            modifier = Modifier.testTag("classic_zoom_level_chip_${level.name}")
                        )
                    }
                }
                Text(
                    text = "2x default; zooms in active word smoothly and zooms out other words if needed to fit the line.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                val clampedGap = wordGapScale.coerceIn(0.5f, 2.5f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Words Gap",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "${(clampedGap * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("classic_word_gap_value")
                    )
                }
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Slider(
                        value = clampedGap,
                        onValueChange = { onSetWordGapScale(it.coerceIn(0.5f, 2.5f)) },
                        valueRange = 0.5f..2.5f,
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .testTag("classic_word_gap_slider")
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Classic Animation (Double-tap lyric text)",
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BigLyricAnimation.entries.forEach { anim ->
                    FilterChip(
                        selected = bigLyricAnimation == anim,
                        onClick = { onSelectBigLyricAnimation(anim) },
                        label = { Text(anim.label) },
                        modifier = Modifier.testTag("big_anim_chip_${anim.name}")
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Classic Lyric Color",
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BigLyricColorOption.entries.forEach { option ->
                    FilterChip(
                        selected = bigLyricColor == option,
                        onClick = { onSelectBigLyricColor(option) },
                        leadingIcon = {
                            if (option.argbHex != null) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(Color(option.argbHex))
                                        .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.linearGradient(
                                                listOf(Color.White, Color(0xFF00E5FF), Color(0xFF141824))
                                            )
                                        )
                                        .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                                )
                            }
                        },
                        label = {
                            Text(if (option == BigLyricColorOption.AUTO) "Auto (Contrast)" else option.label)
                        },
                        modifier = Modifier.testTag("big_color_chip_${option.name}")
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            val clamped = bigLyricTransparencyPercent.coerceIn(0, 85)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Classic Lyric Transparency",
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    text = "$clamped% (${100 - clamped}% visible)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("big_transparency_value")
                )
            }
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Slider(
                    value = clamped.toFloat(),
                    onValueChange = { onSetBigLyricTransparencyPercent(it.roundToInt().coerceIn(0, 85)) },
                    valueRange = 0f..85f,
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .testTag("big_transparency_slider")
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Lyric Font",
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LyricFontFamily.entries.forEach { family ->
                    FilterChip(
                        selected = lyricFontFamily == family,
                        onClick = { onSelectFontFamily(family) },
                        label = {
                            Text(
                                text = family.label,
                                fontFamily = family.toComposeFontFamily(),
                                fontWeight = FontWeight.Bold
                            )
                        },
                        modifier = Modifier.testTag("sheet_lyric_font_chip_${family.name}")
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Font Size",
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LyricFontSize.entries.forEach { size ->
                    FilterChip(
                        selected = lyricFontSize == size,
                        onClick = { onSelectFontSize(size) },
                        label = {
                            Text(
                                text = size.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier.testTag("sheet_font_chip_${size.name}")
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Atmospheric Lyric FX",
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(
                maxItemsInEachRow = 3,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LyricVisualEffect.entries.forEach { fx ->
                    FilterChip(
                        selected = lyricVisualEffect == fx,
                        onClick = { onSelectVisualEffect(fx) },
                        label = {
                            Text(
                                text = fx.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier.testTag("lyric_fx_chip_${fx.name}")
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}
