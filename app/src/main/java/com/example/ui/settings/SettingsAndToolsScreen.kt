package com.example.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.ALLOWED_FPS_OPTIONS
import com.example.model.AppThemeStyle
import com.example.model.AudioAnalysisFrame
import com.example.model.AudioInputSource
import com.example.model.DepthMaterial
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.ui.theme.AccentPaletteOptions
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.visualizer.DepthStageSettingsSection
import com.example.ui.visualizer.DrumIndicatorStrip
import com.example.ui.visualizer.EngineInfoButton
import com.example.ui.visualizer.StageLivePreviewBox
import com.example.ui.visualizer.VisualizerColorPaletteSelector
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsAndToolsScreen(
    activeSource: AudioInputSource,
    engineStatus: String,
    config: VisualizerConfig,
    frame: AudioAnalysisFrame = AudioAnalysisFrame(),
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    albumBitmap: Bitmap? = null,
    albumColors: Pair<Color?, Color?> = null to null,
    onSelectInputSource: (AudioInputSource) -> Unit,
    onPickLocalFile: (Uri) -> Unit,
    onMediaProjectionResult: (Int, Intent) -> Unit,
    onSetTargetFps: (Int) -> Unit,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var infoDialogContent by remember { mutableStateOf<Pair<String, String>?>(null) }

    infoDialogContent?.let { (infoTitle, infoDescription) ->
        AlertDialog(
            onDismissRequest = { infoDialogContent = null },
            title = { Text(infoTitle) },
            text = { Text(infoDescription) },
            confirmButton = {
                TextButton(onClick = { infoDialogContent = null }) {
                    Text("OK")
                }
            },
            modifier = Modifier.testTag("settings_info_dialog")
        )
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                onMediaProjectionResult(result.resultCode, data)
            }
        }
    )

    val recordAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            if (granted) {
                if (activeSource == AudioInputSource.PLAYBACK_CAPTURE) {
                    val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    projectionLauncher.launch(mpm.createScreenCaptureIntent())
                } else {
                    onSelectInputSource(activeSource)
                }
            }
        }
    )

    val localAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> uri?.let(onPickLocalFile) }
    )

    val style = config.activeStyle
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StageLivePreviewBox(
            previewKey = "settings_screen",
            frameProvider = { frame },
            config = config,
            playback = playback,
            lyricsState = lyricsState,
            albumBitmap = albumBitmap,
            albumColors = albumColors,
            height = 176.dp,
            testTag = "settings_live_preview"
        )

        // Display Frame Rate
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text("Display Frame Rate", style = MaterialTheme.typography.titleMedium)
                        EngineInfoButton(
                            title = "Display Frame Rate",
                            description = "Lower frame rates reduce battery and GPU usage while higher rates provide smoother motion.",
                            testTag = "settings_info_fps"
                        ) { t, d -> infoDialogContent = t to d }
                    }
                    Text(
                        text = "${config.targetFps} FPS",
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ALLOWED_FPS_OPTIONS.forEach { fps ->
                        FilterChip(
                            selected = config.targetFps == fps,
                            onClick = { onSetTargetFps(fps) },
                            label = { Text("$fps FPS", maxLines = 1) },
                            modifier = Modifier.testTag("fps_option_$fps")
                        )
                    }
                }
            }
        }

        // Drum Onset Detection (hidden for video background and Depth/Gaussian non-Sand materials)
        if (!style.isVideoBackground &&
            (!style.isDepthFamily || config.depthMaterial == DepthMaterial.SAND)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier.testTag("drum_detection_settings_card")
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Drum Onset Detection", style = MaterialTheme.typography.titleMedium)
                            EngineInfoButton(
                                title = "Drum Onset Detection",
                                description = "Live spectral flux onset indicators for Kick (35–130 Hz), Snare (180–400 & 1200–4000 Hz), and Hi-Hat (8–15 kHz).",
                                testTag = "settings_info_drum_detection"
                            ) { t, d -> infoDialogContent = t to d }
                        }
                        DrumIndicatorStrip(frame = frame, compact = false)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Drum Sensitivity", style = MaterialTheme.typography.bodyMedium)
                            EngineInfoButton(
                                title = "Drum Sensitivity",
                                description = "Adjusts onset detection gain for kick, snare, and hi-hat triggers.",
                                testTag = "settings_info_drum_sensitivity"
                            ) { t, d -> infoDialogContent = t to d }
                        }
                        Text(
                            text = "%.2fx".format(Locale.US, config.drumSensitivity),
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Slider(
                            value = config.drumSensitivity,
                            onValueChange = { v ->
                                onUpdateConfig { it.copy(drumSensitivity = v.coerceIn(0.3f, 2.5f)) }
                            },
                            valueRange = 0.3f..2.5f,
                            modifier = Modifier
                                .fillMaxWidth(0.62f)
                                .testTag("settings_drum_sensitivity_slider")
                        )
                    }
                }
            }
        }

        // Stereo 3D Depth & Tilting Needle Shadows (only shown while a stereo meter is active)
        if (style.isStereoMeter) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier.testTag("stereo_settings_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "3D Depth & Tilting Needle Shadows",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        EngineInfoButton(
                            title = "3D Depth & Tilting Needle Shadows",
                            description = "Adds 3D housing bevel parallax and soft shadows beneath meter hands that shift with phone tilt.",
                            testTag = "settings_info_stereo_3d"
                        ) { t, d -> infoDialogContent = t to d }
                    }
                    Switch(
                        checked = config.stereo3dDepthEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateConfig { it.copy(stereo3dDepthEnabled = enabled) }
                        },
                        modifier = Modifier.testTag("settings_stereo_3d_depth_switch")
                    )
                }
            }
        }

        // Depth Stage / Gaussian 3D Splat Settings (hidden when unrelated visualizers are active)
        if (style.isDepthFamily) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier.testTag("depth_stage_settings_card")
            ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (style.isGaussianSplat) "Gaussian 3D Splat" else "Depth Stage",
                            style = MaterialTheme.typography.titleMedium
                        )
                        DepthStageSettingsSection(
                            config = config,
                            onUpdateConfig = onUpdateConfig,
                            sliderTagPrefix = "settings_",
                            materialTagPrefix = "settings_",
                            compactEngineStyle = true,
                            onShowInfo = { t, d -> infoDialogContent = t to d }
                        )
                    }
                }
            }

        // Personalization & Theme Styles
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Personalization & Visual Style", style = MaterialTheme.typography.titleMedium)

                val matchSongArt = config.colorScheme == VisualizerColorScheme.ALBUM_ART
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "Match Colors to Song Artwork",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        EngineInfoButton(
                            title = "Match Colors to Song Artwork",
                            description = "Automatically adapts visualizer palettes from the active external player cover image.",
                            testTag = "settings_info_match_artwork"
                        ) { t, d -> infoDialogContent = t to d }
                    }
                    Switch(
                        checked = matchSongArt,
                        onCheckedChange = { enabled ->
                            onUpdateConfig {
                                it.copy(
                                    colorScheme = if (enabled) VisualizerColorScheme.ALBUM_ART
                                    else VisualizerColorScheme.CYBER_CYAN
                                )
                            }
                        },
                        modifier = Modifier.testTag("match_artwork_palette_switch")
                    )
                }

                if (matchSongArt && (albumColors.first != null || albumColors.second != null)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Active Song Colors:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        albumColors.first?.let { c ->
                            Box(modifier = Modifier.size(18.dp).clip(CircleShape).background(c))
                        }
                        albumColors.second?.let { c ->
                            Box(modifier = Modifier.size(18.dp).clip(CircleShape).background(c))
                        }
                    }
                }

                Text("Visualizer Color Palette", style = MaterialTheme.typography.labelLarge)
                VisualizerColorPaletteSelector(
                    selectedScheme = config.colorScheme,
                    customAccentHex = config.customAccentHex,
                    albumColors = albumColors,
                    onSelectScheme = { scheme -> onUpdateConfig { it.copy(colorScheme = scheme) } }
                )

                val artVisibility = config.effectiveAlbumArtVisibility
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Artwork Visibility", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "${(artVisibility * 100f).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Slider(
                            value = artVisibility,
                            onValueChange = { v ->
                                onUpdateConfig {
                                    it.copy(
                                        albumArtVisibility = v.coerceIn(0f, 1f),
                                        showAlbumArtBg = v > 0.005f
                                    )
                                }
                            },
                            valueRange = 0f..1f,
                            modifier = Modifier
                                .fillMaxWidth(0.62f)
                                .testTag("settings_artwork_visibility_slider")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "Apple Glass Player Menu",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        EngineInfoButton(
                            title = "Apple Glass Player Menu",
                            description = "Translucent liquid-glass player controls that fade to 20% opacity after 5 seconds idle.",
                            testTag = "settings_info_player_glass"
                        ) { t, d -> infoDialogContent = t to d }
                    }
                    Switch(
                        checked = config.playerMenuGlassEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateConfig { it.copy(playerMenuGlassEnabled = enabled) }
                        },
                        modifier = Modifier.testTag("settings_player_glass_switch")
                    )
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AppThemeStyle.entries) { style ->
                        FilterChip(
                            selected = config.themeStyle == style,
                            onClick = { onUpdateConfig { it.copy(themeStyle = style) } },
                            label = { Text(style.label) }
                        )
                    }
                }
                Text("Custom Accent Color", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AccentPaletteOptions.forEach { (name, hex) ->
                        val selected = config.customAccentHex == hex
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { onUpdateConfig { it.copy(customAccentHex = hex) } }
                                .semantics { contentDescription = name },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (selected) 36.dp else 30.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex))
                            )
                        }
                    }
                }
            }
        }

        // Audio Input Source Selection (bottom of Engine page)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            modifier = Modifier.testTag("input_section_card")
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Input", style = MaterialTheme.typography.titleMedium)
                Text(
                    engineStatus,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                AudioInputSource.entries.forEach { src ->
                    val selected = src == activeSource
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                when (src) {
                                    AudioInputSource.LOCAL_FILE -> {
                                        onSelectInputSource(src)
                                        localAudioPicker.launch(arrayOf("audio/*"))
                                    }
                                    AudioInputSource.EXTERNAL_SESSION,
                                    AudioInputSource.MICROPHONE -> {
                                        onSelectInputSource(src)
                                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                    AudioInputSource.PLAYBACK_CAPTURE -> {
                                        onSelectInputSource(src)
                                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                            projectionLauncher.launch(mpm.createScreenCaptureIntent())
                                        } else {
                                            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                }
                            }
                            .testTag("input_source_${src.name}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = src.label,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            EngineInfoButton(
                                title = src.label,
                                description = src.description,
                                testTag = "settings_info_input_${src.name}"
                            ) { t, d -> infoDialogContent = t to d }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
