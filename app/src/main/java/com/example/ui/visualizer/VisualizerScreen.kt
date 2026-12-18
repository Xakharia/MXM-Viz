package com.example.ui.visualizer

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AudioAnalysisFrame
import com.example.model.AudioInputSource
import com.example.model.DepthMaterial
import com.example.model.LyricDoubleTapAdvance
import com.example.model.LyricEngineStyle
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.ReactiveVisualizerColorMode
import com.example.model.RenderEngineMode
import com.example.model.VisualizerCategory
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.model.VisualizerVideoItem
import com.example.ui.lyrics.BigVisualizerLyricsOverlay
import com.example.ui.lyrics.CinemaKineticLyricsOverlay
import com.example.ui.lyrics.ModernKineticLyricsOverlay
import com.example.ui.theme.AccentPaletteOptions
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisualizerScreen(
    frame: AudioAnalysisFrame,
    config: VisualizerConfig,
    playback: PlaybackMetadata,
    lyricsState: LyricsUiState,
    albumBitmap: Bitmap?,
    albumColors: Pair<Color?, Color?>,
    activeSource: AudioInputSource,
    engineStatus: String,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onEnterFullscreen: () -> Unit = onToggleFullscreen,
    onTogglePlayPause: () -> Unit,
    onMediaProjectionResult: (Int, Intent) -> Unit = { _, _ -> },
    onSelectStyle: (Int) -> Unit,
    onToggleFavorite: (Int) -> Unit,
    onSetFavoritesOnly: (Boolean) -> Unit,
    onCycleVisualizer: (Int) -> Unit,
    onCycleColorScheme: () -> VisualizerColorScheme,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit,
    onSetBigLyricPosition: (Float, Float) -> Unit = { x, y ->
        onUpdateConfig { it.copy(bigLyricOffsetX = x, bigLyricOffsetY = y) }
    },
    onSetModernLyricPosition: (Float, Float) -> Unit = { x, y ->
        onUpdateConfig { it.copy(modernLyricOffsetX = x, modernLyricOffsetY = y) }
    },
    onCycleLyricOnDoubleTap: () -> LyricDoubleTapAdvance = {
        val adv = config.advanceLyricModeOrStyleOnDoubleTap()
        onUpdateConfig { cfg ->
            val next = cfg.advanceLyricModeOrStyleOnDoubleTap()
            cfg.copy(
                lyricEngineStyle = next.engineStyle,
                bigLyricAnimation = next.bigLyricAnimation,
                modernLyricAnimationStyle = next.modernLyricAnimationStyle
            )
        }
        adv
    },
    onSelectVideo: (String) -> Unit = {},
    onImportVideo: (Uri) -> Unit = {},
    onDeleteVideo: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val phaseState = remember { mutableFloatStateOf(0f) }
    val renderedFrameState = remember { mutableStateOf(frame) }
    val latestFrame by rememberUpdatedState(frame)
    val peaks = remember { FloatArray(68) }
    var showCustomizeSheet by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf<VisualizerCategory?>(null) }
    var dismissedStereoCapturePrompt by remember { mutableStateOf(false) }

    val pickVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                onImportVideo(uri)
            }
        }
    )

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
                val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(mpm.createScreenCaptureIntent())
            }
        }
    )
    val launchInternalCapture = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projectionLauncher.launch(mpm.createScreenCaptureIntent())
        } else {
            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(config.animationSpeed, config.targetFps, config.styleIndex) {
        val fps = config.targetFps.coerceIn(30, 90)
        val intervalNs = (1_000_000_000L / fps).coerceAtLeast(10_000_000L)
        val minIntervalNs = (intervalNs - 2_500_000L).coerceAtLeast(8_000_000L)
        var lastTickNs = 0L
        while (isActive) {
            withFrameNanos { frameTimeNanos ->
                if (lastTickNs == 0L) {
                    lastTickNs = frameTimeNanos
                    renderedFrameState.value = latestFrame
                } else if (frameTimeNanos - lastTickNs >= minIntervalNs) {
                    val dtSec = ((frameTimeNanos - lastTickNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                    lastTickNs = frameTimeNanos
                    phaseState.floatValue += dtSec * config.animationSpeed
                    renderedFrameState.value = if (config.activeStyle.isStereoMeter) {
                        latestFrame
                    } else {
                        smoothAudioFrame(
                            current = renderedFrameState.value,
                            target = latestFrame,
                            dtSec = dtSec
                        )
                    }
                }
            }
        }
    }

    val stageFrameProvider: () -> AudioAnalysisFrame = {
        if (GlEngineRouting.resolveEffectiveEngine(config) == RenderEngineMode.OPENGL) {
            latestFrame
        } else {
            renderedFrameState.value
        }
    }

    val activeIdx = lyricsState.activeLineIndex
    val stageLyric = lyricsState.lyrics?.lines?.getOrNull(activeIdx)?.text

    if (isFullscreen) {
        BackHandler { onToggleFullscreen() }
        FullscreenVisualizerStage(
            frameProvider = stageFrameProvider,
            config = config,
            playback = playback,
            lyricsState = lyricsState,
            albumBitmap = albumBitmap,
            albumColors = albumColors,
            phaseProvider = { phaseState.floatValue },
            peaks = peaks,
            onExitFullscreen = onToggleFullscreen,
            onTogglePlayPause = onTogglePlayPause,
            onCycleVisualizer = onCycleVisualizer,
            onCycleColorScheme = onCycleColorScheme,
            onSetBigLyricPosition = onSetBigLyricPosition,
            onSetModernLyricPosition = onSetModernLyricPosition,
            onCycleLyricOnDoubleTap = onCycleLyricOnDoubleTap
        )
        return
    }

    val filteredStyles = remember(selectedCategory, config.favoritesOnlyMode, config.favoriteStyleIndices) {
        val base = if (config.favoritesOnlyMode && config.favoriteStyleIndices.isNotEmpty()) {
            VisualizerStyle.entries.filter { it.index in config.favoriteStyleIndices }
        } else {
            VisualizerStyle.entries
        }
        if (selectedCategory == null) base
        else base.filter { it.category == selectedCategory }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight && maxWidth >= 600.dp

        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                VisualizerStageCard(
                    frameProvider = stageFrameProvider,
                    peakDb = frame.peakDb,
                    bass = frame.bass,
                    mid = frame.mid,
                    treble = frame.treble,
                    config = config,
                    playback = playback,
                    lyricsState = lyricsState,
                    activeLyric = stageLyric,
                    albumBitmap = albumBitmap,
                    albumColors = albumColors,
                    phaseProvider = { phaseState.floatValue },
                    peaks = peaks,
                    engineStatus = engineStatus,
                    onToggleFullscreen = onToggleFullscreen,
                    onOpenCustomize = { showCustomizeSheet = true },
                    onCycleVisualizer = onCycleVisualizer,
                    onCycleColorScheme = onCycleColorScheme,
                    onSetBigLyricPosition = onSetBigLyricPosition,
                    onSetModernLyricPosition = onSetModernLyricPosition,
                    onCycleLyricOnDoubleTap = onCycleLyricOnDoubleTap,
                    modifier = Modifier
                        .weight(1.2f)
                        .fillMaxHeight()
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (selectedCategory == VisualizerCategory.VIDEO || config.activeStyle.isVideoBackground) {
                        VideoBackgroundLibraryCard(
                            videos = config.allAvailableVideos(),
                            selectedVideoId = config.selectedVideoId,
                            config = config,
                            onUpdateConfig = onUpdateConfig,
                            onSelectVideo = { id ->
                                onSelectStyle(VisualizerStyle.VIDEO_BACKGROUND.index)
                                onSelectVideo(id)
                                onEnterFullscreen()
                            },
                            onAddVideo = {
                                pickVideoLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            onDeleteVideo = onDeleteVideo
                        )
                    }
                    if (config.activeStyle.isReactiveStemStyle) {
                        ReactiveStemControlsCard(
                            config = config,
                            albumColors = albumColors,
                            onUpdateConfig = onUpdateConfig
                        )
                    }
                    StyleSelectorSection(
                        styles = filteredStyles,
                        config = config,
                        albumColors = albumColors,
                        selectedCategory = selectedCategory,
                        onSelectCategory = { selectedCategory = it },
                        onSelectStyle = onSelectStyle,
                        onToggleFavorite = onToggleFavorite,
                        onSetFavoritesOnly = onSetFavoritesOnly
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                VisualizerStageCard(
                    frameProvider = stageFrameProvider,
                    peakDb = frame.peakDb,
                    bass = frame.bass,
                    mid = frame.mid,
                    treble = frame.treble,
                    config = config,
                    playback = playback,
                    lyricsState = lyricsState,
                    activeLyric = stageLyric,
                    albumBitmap = albumBitmap,
                    albumColors = albumColors,
                    phaseProvider = { phaseState.floatValue },
                    peaks = peaks,
                    engineStatus = engineStatus,
                    onToggleFullscreen = onToggleFullscreen,
                    onOpenCustomize = { showCustomizeSheet = true },
                    onCycleVisualizer = onCycleVisualizer,
                    onCycleColorScheme = onCycleColorScheme,
                    onSetBigLyricPosition = onSetBigLyricPosition,
                    onSetModernLyricPosition = onSetModernLyricPosition,
                    onCycleLyricOnDoubleTap = onCycleLyricOnDoubleTap,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                )

                val isStereoStyle = config.activeStyle.isStereoMeter
                if (isStereoStyle &&
                    activeSource == AudioInputSource.EXTERNAL_SESSION &&
                    !dismissedStereoCapturePrompt &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "Switch to Internal Audio Capture for true separated L/R stereo dB",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalButton(onClick = launchInternalCapture) {
                                Text("Enable")
                            }
                            IconButton(
                                onClick = { dismissedStereoCapturePrompt = true },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss")
                            }
                        }
                    }
                }

                if (selectedCategory == VisualizerCategory.VIDEO || config.activeStyle.isVideoBackground) {
                    VideoBackgroundLibraryCard(
                        videos = config.allAvailableVideos(),
                        selectedVideoId = config.selectedVideoId,
                        config = config,
                        onUpdateConfig = onUpdateConfig,
                        onSelectVideo = { id ->
                            onSelectStyle(VisualizerStyle.VIDEO_BACKGROUND.index)
                            onSelectVideo(id)
                            onEnterFullscreen()
                        },
                        onAddVideo = {
                            pickVideoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        onDeleteVideo = onDeleteVideo
                    )
                }
                if (config.activeStyle.isReactiveStemStyle) {
                    ReactiveStemControlsCard(
                        config = config,
                        albumColors = albumColors,
                        onUpdateConfig = onUpdateConfig
                    )
                }

                StyleSelectorSection(
                    styles = filteredStyles,
                    config = config,
                    albumColors = albumColors,
                    selectedCategory = selectedCategory,
                    onSelectCategory = { selectedCategory = it },
                    onSelectStyle = onSelectStyle,
                    onToggleFavorite = onToggleFavorite,
                    onSetFavoritesOnly = onSetFavoritesOnly
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showCustomizeSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showCustomizeSheet = false },
            sheetState = sheetState
        ) {
            VisualizerCustomizationSheet(
                config = config,
                frame = renderedFrameState.value,
                playback = playback,
                lyricsState = lyricsState,
                albumBitmap = albumBitmap,
                albumColors = albumColors,
                onUpdateConfig = onUpdateConfig
            )
        }
    }
}

@Composable
private fun VisualizerStageCard(
    frameProvider: () -> AudioAnalysisFrame,
    peakDb: Float,
    bass: Float,
    mid: Float,
    treble: Float,
    config: VisualizerConfig,
    playback: PlaybackMetadata,
    lyricsState: LyricsUiState,
    activeLyric: String?,
    albumBitmap: Bitmap?,
    albumColors: Pair<Color?, Color?>,
    phaseProvider: () -> Float,
    peaks: FloatArray,
    engineStatus: String,
    onToggleFullscreen: () -> Unit,
    onOpenCustomize: () -> Unit,
    onCycleVisualizer: (Int) -> Unit,
    onCycleColorScheme: () -> VisualizerColorScheme,
    onSetBigLyricPosition: (Float, Float) -> Unit,
    onSetModernLyricPosition: (Float, Float) -> Unit,
    onCycleLyricOnDoubleTap: () -> LyricDoubleTapAdvance,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentCycleLyric by rememberUpdatedState(onCycleLyricOnDoubleTap)
    val bgColor = if (config.useOledBlackBg) Color.Black else Color(config.backgroundHex)
    var dragAccumulator by remember { mutableFloatStateOf(0f) }
    var bigLyricFeedback by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(bigLyricFeedback) {
        if (bigLyricFeedback != null) {
            delay(1600)
            bigLyricFeedback = null
        }
    }

    val activeVideo = config.activeVideo()
    val videoPreviewThumb by produceState<Bitmap?>(
        initialValue = null,
        activeVideo.id,
        activeVideo.filePath,
        config.activeStyle
    ) {
        value = if (config.activeStyle.isVideoBackground) {
            withContext(Dispatchers.IO) { VideoLibraryManager.loadVideoThumbnail(context, activeVideo) }
        } else null
    }

    val hasActivePreview by StagePreviewArbitrator.hasActivePreview.collectAsStateWithLifecycle()
    val allowTiltGesture = config.activeStyle.isDepthFamily ||
        (config.activeStyle.isStereoMeter && config.stereo3dDepthEnabled) ||
        (config.showLyricsOverlay && lyricsState.lyrics != null)

    Surface(
        modifier = modifier
            .depthTwoFingerTiltGesture(
                enabled = allowTiltGesture,
                enablePinchZoom = config.activeStyle.isDepthFamily
            )
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccumulator = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragAccumulator += dragAmount },
                    onDragEnd = {
                        val suppressTwoFingerRelease =
                            allowTiltGesture && DepthTiltController.isRecentMultiTouch()
                        if (!suppressTwoFingerRelease) {
                            if (dragAccumulator > 64f) onCycleVisualizer(-1)
                            else if (dragAccumulator < -64f) onCycleVisualizer(1)
                        }
                        dragAccumulator = 0f
                    }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { onCycleColorScheme() }
                )
            },
        shape = RoundedCornerShape(24.dp),
        color = bgColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            VisualizerStageHost(
                frameProvider = frameProvider,
                config = config,
                phaseProvider = phaseProvider,
                peaks = peaks,
                albumBitmap = albumBitmap,
                albumColors = albumColors,
                playback = playback,
                lyricsState = lyricsState,
                compactLyrics = true,
                trackVideoMotion = false,
                isFullscreenStage = false,
                paused = hasActivePreview,
                stageFallbackContent = {
                    if (videoPreviewThumb != null) {
                        Image(
                            bitmap = videoPreviewThumb!!.asImageBitmap(),
                            contentDescription = activeVideo.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().alpha(0.75f)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) {
                        val hideVideoFullscreenBtn = (config.lyricEngineStyle == LyricEngineStyle.MODERN ||
                            config.lyricEngineStyle == LyricEngineStyle.KINETIC) &&
                            config.showLyricsOverlay &&
                            lyricsState.lyrics != null
                        if (!hideVideoFullscreenBtn) {
                            FilledTonalButton(
                                onClick = onToggleFullscreen,
                                modifier = Modifier.testTag("play_fullscreen_video_button")
                            ) {
                                Icon(Icons.Default.Fullscreen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Play Fullscreen Video: ${activeVideo.title}")
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .depthLyricOverlayTilt(
                        enabled = true,
                        depthStrength = config.depthStrength
                    )
            ) {
                if (config.lyricEngineStyle == LyricEngineStyle.MODERN && config.showLyricsOverlay && lyricsState.lyrics != null) {
                    ModernKineticLyricsOverlay(
                        lyricsState = lyricsState,
                        playback = playback,
                        frame = frameProvider(),
                        animationStyle = config.modernLyricAnimationStyle,
                        wordMode = config.modernLyricWordMode,
                        wordZoomEnabled = config.modernLyricWordZoomEnabled,
                        wordZoomLevel = config.wordZoomLevel,
                        wordGapScale = config.wordGapScale,
                        neonStyle = config.modernLyricNeonStyle,
                        intensity = config.modernLyricIntensity,
                        speed = config.modernLyricSpeed,
                        animationsEnabled = config.modernLyricAnimationsEnabled,
                        albumPrimary = albumColors.first,
                        albumSecondary = albumColors.second,
                        compact = true,
                        offsetXFrac = config.modernLyricOffsetX,
                        offsetYFrac = config.modernLyricOffsetY,
                        dragEnabled = config.modernLyricDragEnabled,
                        onUpdatePosition = onSetModernLyricPosition,
                        doubleTapStyleEnabled = config.modernLyricDoubleTapStyleEnabled,
                        onDoubleTapLyric = {
                            val adv = currentCycleLyric()
                            bigLyricFeedback = adv.feedbackLabel
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (config.lyricEngineStyle == LyricEngineStyle.KINETIC && config.showLyricsOverlay && lyricsState.lyrics != null) {
                    CinemaKineticLyricsOverlay(
                        lyricsState = lyricsState,
                        playback = playback,
                        frame = frameProvider(),
                        intensity = config.cinemaIntensity,
                        speed = config.cinemaSpeed,
                        scale = config.cinemaScale,
                        spacing = config.cinemaSpacing,
                        opacity = config.cinemaOpacity,
                        colorMode = config.cinemaColorMode,
                        albumPrimary = albumColors.first,
                        albumSecondary = albumColors.second,
                        albumBitmap = albumBitmap,
                        matchVideoMotion = config.cinemaMatchVideoMotion,
                        isVideoBackground = config.activeStyle.isVideoBackground,
                        compact = true,
                        onDoubleTapLyric = {
                            val adv = currentCycleLyric()
                            bigLyricFeedback = adv.feedbackLabel
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (config.lyricEngineStyle == LyricEngineStyle.CLASSIC && config.showLyricsOverlay && lyricsState.lyrics != null) {
                    BigVisualizerLyricsOverlay(
                        lyricText = activeLyric.orEmpty(),
                        config = config,
                        albumBitmap = albumBitmap,
                        albumPrimary = albumColors.first,
                        albumSecondary = albumColors.second,
                        activeLine = lyricsState.lyrics.lines.getOrNull(lyricsState.activeLineIndex),
                        allLines = lyricsState.lyrics.lines,
                        playback = playback,
                        syncOffsetMs = lyricsState.syncOffsetMs,
                        isSyncedLyrics = lyricsState.lyrics.isSynced,
                        onUpdatePosition = onSetBigLyricPosition,
                        onDoubleTapLyric = {
                            val adv = currentCycleLyric()
                            bigLyricFeedback = adv.feedbackLabel
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            AnimatedVisibility(
                visible = bigLyricFeedback != null,
                modifier = Modifier.align(Alignment.Center)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.82f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Text(
                        text = bigLyricFeedback.orEmpty(),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }

            // Top telemetry + controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.55f)
                ) {
                    Text(
                        text = if (config.activeStyle.isVideoBackground) {
                            "Video • ${activeVideo.title}"
                        } else {
                            "${config.activeStyle.title} • ${peakDb.toInt()} dB"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (config.activeStyle.isDepthFamily) {
                        if (config.activeStyle.isDepthStage && config.depthMaterial == DepthMaterial.SAND) {
                            IconButton(
                                onClick = {
                                    DepthTiltController.requestResetSand()
                                    bigLyricFeedback = "Sand reset"
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                                    .testTag("stage_reset_sand_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Reset sand",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                DepthTiltController.requestRecalibrate()
                                bigLyricFeedback = "Level recalibrated"
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                                .testTag("stage_depth_recalibrate_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CenterFocusStrong,
                                contentDescription = "Recalibrate tilt level",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenCustomize,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                            .testTag("customize_visualizer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Customize visualizer",
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = onToggleFullscreen,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                            .testTag("fullscreen_visualizer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fullscreen,
                            contentDescription = "Enter fullscreen visualizer",
                            tint = Color.White
                        )
                    }
                }
            }

            // Bottom frequency energy strip
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                            )
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playback.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${playback.artist} • $engineStatus",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DrumIndicatorStrip(frame = frameProvider(), compact = true)
                        EnergyBadge("BASS", bass, MaterialTheme.colorScheme.primary)
                        EnergyBadge("MID", mid, MaterialTheme.colorScheme.secondary)
                        EnergyBadge("HIGH", treble, MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
        }
    }
}

@Composable
fun DrumIndicatorStrip(
    frame: AudioAnalysisFrame,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DrumIndicatorLed(
            label = if (compact) "K" else "KICK",
            intensity = frame.kick,
            activeColor = Color(0xFFFF3D57),
            compact = compact,
            modifier = Modifier.testTag("kick_indicator_light")
        )
        DrumIndicatorLed(
            label = if (compact) "S" else "SNARE",
            intensity = frame.snare,
            activeColor = Color(0xFF00E5FF),
            compact = compact,
            modifier = Modifier.testTag("snare_indicator_light")
        )
        DrumIndicatorLed(
            label = if (compact) "H" else "HAT",
            intensity = frame.hat,
            activeColor = Color(0xFFFFD54F),
            compact = compact,
            modifier = Modifier.testTag("hat_indicator_light")
        )
    }
}

@Composable
private fun DrumIndicatorLed(
    label: String,
    intensity: Float,
    activeColor: Color,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val level = intensity.coerceIn(0f, 1f)
    val litColor = if (level > 0.08f) {
        activeColor.copy(alpha = (0.35f + level * 0.65f).coerceIn(0f, 1f))
    } else {
        Color.White.copy(alpha = 0.14f)
    }
    Row(
        modifier = modifier
            .background(
                color = if (compact) Color.Black.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(50)
            )
            .border(
                width = 1.dp,
                color = if (level > 0.2f) activeColor.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.18f),
                shape = RoundedCornerShape(50)
            )
            .padding(horizontal = if (compact) 6.dp else 10.dp, vertical = if (compact) 3.dp else 5.dp)
            .semantics { contentDescription = "$label drum indicator" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 7.dp else 9.dp)
                .clip(CircleShape)
                .background(litColor)
        )
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = if (compact) 9.sp else 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (level > 0.2f) activeColor else Color.White.copy(alpha = 0.72f)
        )
    }
}

@Composable
private fun EnergyBadge(label: String, value: Float, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = Color.White.copy(alpha = 0.7f))
        Text(
            "${(value * 100).toInt()}%",
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

@Composable
private fun StyleSelectorSection(
    styles: List<VisualizerStyle>,
    config: VisualizerConfig,
    albumColors: Pair<Color?, Color?>,
    selectedCategory: VisualizerCategory?,
    onSelectCategory: (VisualizerCategory?) -> Unit,
    onSelectStyle: (Int) -> Unit,
    onToggleFavorite: (Int) -> Unit,
    onSetFavoritesOnly: (Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (config.favoritesOnlyMode) "Favorites (${styles.size})" else "Visualizer Styles (${styles.size})",
                style = MaterialTheme.typography.titleMedium
            )
            FilterChip(
                selected = config.favoritesOnlyMode,
                onClick = { onSetFavoritesOnly(!config.favoritesOnlyMode) },
                label = { Text("Favorites (${config.favoriteStyleIndices.size})") },
                leadingIcon = {
                    Icon(
                        if (config.favoritesOnlyMode) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier.testTag("favorites_only_chip")
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { onSelectCategory(null) },
                    label = { Text("All") }
                )
            }
            items(VisualizerCategory.entries) { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { onSelectCategory(cat) },
                    label = { Text(cat.label) }
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val rows = styles.chunked(3)
            rows.forEach { rowStyles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowStyles.forEach { style ->
                        val selected = style.index == config.styleIndex
                        val isFav = style.index in config.favoriteStyleIndices
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (config.useOledBlackBg) Color.Black else Color(config.backgroundHex),
                            border = BorderStroke(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1.35f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectStyle(style.index) }
                                .semantics { contentDescription = style.title }
                                .testTag("visualizer_style_${style.index}")
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                VisualizerStyleThumbnail(
                                    style = style,
                                    config = config,
                                    albumColors = albumColors,
                                    modifier = Modifier.fillMaxSize()
                                )

                                IconButton(
                                    onClick = { onToggleFavorite(style.index) },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .minimumInteractiveComponentSize()
                                        .testTag("favorite_star_${style.index}")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.62f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                                            contentDescription = if (isFav) {
                                                "Remove ${style.title} from favorites"
                                            } else {
                                                "Add ${style.title} to favorites"
                                            },
                                            tint = if (isFav) Color(0xFFFFD54F) else Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    repeat(3 - rowStyles.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun VisualizerCustomizationSheet(
    config: VisualizerConfig,
    frame: AudioAnalysisFrame,
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    albumBitmap: Bitmap? = null,
    albumColors: Pair<Color?, Color?>,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit
) {
    val style = config.activeStyle
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("Visualizer Customization", style = MaterialTheme.typography.titleLarge)

        StageLivePreviewBox(
            previewKey = "visualizer_sheet",
            frameProvider = { frame },
            config = config,
            playback = playback,
            lyricsState = lyricsState,
            albumBitmap = albumBitmap,
            albumColors = albumColors,
            height = 170.dp,
            testTag = "visualizer_sheet_live_preview"
        )

        if (style.isReactiveStemStyle) {
            ReactiveStemControlsSection(
                config = config,
                albumColors = albumColors,
                onUpdateConfig = onUpdateConfig,
                tagPrefix = "sheet_"
            )
        } else if (!style.isVideoBackground && !style.isGaussianSplat) {
            Text("Color Palette", style = MaterialTheme.typography.labelLarge)
            VisualizerColorPaletteSelector(
                selectedScheme = config.colorScheme,
                customAccentHex = config.customAccentHex,
                albumColors = albumColors,
                onSelectScheme = { scheme -> onUpdateConfig { it.copy(colorScheme = scheme) } },
                testTagPrefix = "sheet_color_scheme_"
            )
        }

        if (style.isVideoBackground) {
            VideoPlaybackEffectsSection(
                config = config,
                onUpdateConfig = onUpdateConfig,
                tagPrefix = "sheet_"
            )
        }

        if (!style.isVideoBackground) {
            ToggleRow("Pure Black OLED Background", config.useOledBlackBg) { checked ->
                onUpdateConfig { it.copy(useOledBlackBg = checked) }
            }
        }
        if (style.supportsAlbumArtBackdrop) {
            SliderParam(
                label = "Artwork Visibility",
                value = config.effectiveAlbumArtVisibility,
                range = 0f..1f,
                sliderModifier = Modifier.testTag("artwork_visibility_slider"),
                valueText = "${(config.effectiveAlbumArtVisibility * 100f).toInt()}%"
            ) { v ->
                onUpdateConfig {
                    it.copy(
                        albumArtVisibility = v.coerceIn(0f, 1f),
                        showAlbumArtBg = v > 0.005f
                    )
                }
            }
        }
        if (style.isStereoMeter) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("3D Depth & Tilting Needle Shadows", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Beveled 3D housing parallax and shadows beneath meter hands that shift with phone tilt",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.stereo3dDepthEnabled,
                    onCheckedChange = { checked -> onUpdateConfig { it.copy(stereo3dDepthEnabled = checked) } },
                    modifier = Modifier.testTag("stereo_3d_depth_switch")
                )
            }
        }

        ToggleRow("Fullscreen Track Info", config.showTrackOverlay) { checked ->
            onUpdateConfig { it.copy(showTrackOverlay = checked) }
        }
        ToggleRow("Fullscreen Synced Lyrics", config.showLyricsOverlay) { checked ->
            onUpdateConfig { it.copy(showLyricsOverlay = checked) }
        }
        ToggleRow("Fullscreen Digital Clock", config.showClockOverlay) { checked ->
            onUpdateConfig { it.copy(showClockOverlay = checked) }
        }

        if (!style.isVideoBackground) {
            SliderParam("Intensity", config.intensity, 0.3f..2.0f) { v ->
                onUpdateConfig { it.copy(intensity = v) }
            }
            if (style.supportsGlowBlur) {
                SliderParam("Glow & Blur Softness", config.glowBlur, 0.0f..1.0f) { v ->
                    onUpdateConfig { it.copy(glowBlur = v) }
                }
            }
            SliderParam("Sensitivity", config.sensitivity, 0.3f..2.5f) { v ->
                onUpdateConfig { it.copy(sensitivity = v) }
            }
            if (!style.isDepthFamily || config.depthMaterial == com.example.model.DepthMaterial.SAND) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sheet_drum_detection_card")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Drum Onset Detection", style = MaterialTheme.typography.labelLarge)
                            DrumIndicatorStrip(frame = frame, compact = false)
                        }
                        SliderParam(
                            label = "Drum Sensitivity",
                            value = config.drumSensitivity,
                            range = 0.3f..2.5f,
                            sliderModifier = Modifier.testTag("drum_sensitivity_slider")
                        ) { v ->
                            onUpdateConfig { it.copy(drumSensitivity = v) }
                        }
                    }
                }
            }
            if (style.supportsFrequencyTilt) {
                SliderParam("Frequency Response Tilt", config.frequencyTilt, -1.0f..1.0f) { v ->
                    onUpdateConfig { it.copy(frequencyTilt = v) }
                }
            }
            if (style.supportsAnimationSpeed) {
                SliderParam("Animation Speed", config.animationSpeed, 0.3f..2.0f) { v ->
                    onUpdateConfig { it.copy(animationSpeed = v) }
                }
            }
            SliderParam("Brightness", config.brightness, 0.2f..1.0f) { v ->
                onUpdateConfig { it.copy(brightness = v) }
            }
            SliderParam("Transparency", config.transparency, 0.2f..1.0f) { v ->
                onUpdateConfig { it.copy(transparency = v) }
            }
        }
        if (style.isDepthFamily) {
            DepthStageSettingsSection(
                config = config,
                onUpdateConfig = onUpdateConfig,
                sliderTagPrefix = "",
                materialTagPrefix = "sheet_"
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SliderParam(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    sliderModifier: Modifier = Modifier,
    valueText: String = "%.2f".format(Locale.US, value),
    onChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                valueText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Slider(
                value = value,
                onValueChange = onChange,
                valueRange = range,
                modifier = Modifier
                    .fillMaxWidth(0.62f)
                    .then(sliderModifier)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReactiveStemControlsCard(
    config: VisualizerConfig,
    albumColors: Pair<Color?, Color?>,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reactive_stem_controls_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${config.activeStyle.title} Controls",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            ReactiveStemControlsSection(
                config = config,
                albumColors = albumColors,
                onUpdateConfig = onUpdateConfig
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReactiveStemControlsSection(
    config: VisualizerConfig,
    albumColors: Pair<Color?, Color?>,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit,
    tagPrefix: String = ""
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Audio Reactions", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = config.reactiveBassEnabled,
                onClick = { onUpdateConfig { it.copy(reactiveBassEnabled = !it.reactiveBassEnabled) } },
                label = { Text("Bass") },
                modifier = Modifier.testTag("${tagPrefix}reactive_bass_chip")
            )
            FilterChip(
                selected = config.reactiveSnareEnabled,
                onClick = { onUpdateConfig { it.copy(reactiveSnareEnabled = !it.reactiveSnareEnabled) } },
                label = { Text("Snare") },
                modifier = Modifier.testTag("${tagPrefix}reactive_snare_chip")
            )
            FilterChip(
                selected = config.reactiveHiHatEnabled,
                onClick = { onUpdateConfig { it.copy(reactiveHiHatEnabled = !it.reactiveHiHatEnabled) } },
                label = { Text("Hi-Hat") },
                modifier = Modifier.testTag("${tagPrefix}reactive_hat_chip")
            )
            FilterChip(
                selected = config.reactiveVocalsEnabled,
                onClick = { onUpdateConfig { it.copy(reactiveVocalsEnabled = !it.reactiveVocalsEnabled) } },
                label = { Text("Vocals") },
                modifier = Modifier.testTag("${tagPrefix}reactive_vocals_chip")
            )
        }
        Text(
            text = "Mix any combination. Vocals track the vocal mid-frequency band (300 Hz–3 kHz).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text("Colors", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ReactiveVisualizerColorMode.entries.forEach { mode ->
                FilterChip(
                    selected = config.reactiveColorMode == mode,
                    onClick = { onUpdateConfig { it.copy(reactiveColorMode = mode) } },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("${tagPrefix}reactive_color_${mode.name.lowercase()}")
                )
            }
        }

        if (config.reactiveColorMode == ReactiveVisualizerColorMode.ALBUM_ART &&
            (albumColors.first != null || albumColors.second != null)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Album Art Palette:",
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

        if (config.reactiveColorMode == ReactiveVisualizerColorMode.MANUAL) {
            val manualOptions = remember {
                listOf(
                    "Sapphire Blue" to 0xFF1E88FF,
                    "Slate Teal" to 0xFF5D99AA
                ) + AccentPaletteOptions
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(manualOptions) { (name, hex) ->
                    val isSelected = config.reactiveManualColorHex == hex
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { onUpdateConfig { it.copy(reactiveManualColorHex = hex) } }
                            .semantics { contentDescription = "Manual color $name" }
                            .testTag("${tagPrefix}manual_color_${hex.toString(16)}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                                    shape = CircleShape
                                )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPlaybackEffectsSection(
    config: VisualizerConfig,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit,
    tagPrefix: String = ""
) {
    val baseBrightness = config.videoBrightness.coerceIn(0.20f, 1.00f)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SliderParam(
            label = "Video Brightness",
            value = baseBrightness,
            range = 0.20f..1.00f,
            sliderModifier = Modifier.testTag("${tagPrefix}video_brightness_slider"),
            valueText = "${(baseBrightness * 100f).toInt()}%"
        ) { v ->
            onUpdateConfig { it.copy(videoBrightness = v.coerceIn(0.20f, 1.00f)) }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text("Bass-Hit Brightness Boost", style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = "Pulses video brightness higher on bass & kick hits",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = config.videoBassBoostEnabled,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(videoBassBoostEnabled = checked) } },
                modifier = Modifier.testTag("${tagPrefix}video_bass_boost_switch")
            )
        }

        if (config.videoBassBoostEnabled) {
            val boostPct = (config.videoBassBoostIntensity.coerceIn(0f, 1f) * 100f).toInt()
            SliderParam(
                label = "Boost Intensity",
                value = config.videoBassBoostIntensity.coerceIn(0f, 1f),
                range = 0f..1f,
                sliderModifier = Modifier.testTag("${tagPrefix}video_bass_boost_slider"),
                valueText = "${boostPct}%"
            ) { v ->
                onUpdateConfig { it.copy(videoBassBoostIntensity = v.coerceIn(0f, 1f)) }
            }
        }
    }
}

@Composable
private fun VideoBackgroundLibraryCard(
    videos: List<VisualizerVideoItem>,
    selectedVideoId: String,
    config: VisualizerConfig = VisualizerConfig(),
    onUpdateConfig: (((VisualizerConfig) -> VisualizerConfig) -> Unit)? = null,
    onSelectVideo: (String) -> Unit,
    onAddVideo: () -> Unit,
    onDeleteVideo: (String) -> Unit
) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("video_background_library_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.VideoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Looped Video Backgrounds",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                FilledTonalButton(
                    onClick = onAddVideo,
                    modifier = Modifier.testTag("add_video_visualizer_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Video")
                }
            }
            Text(
                text = "Plays fullscreen & muted. Landscape (16:9) or portrait (9:16) videos auto-rotate 90° to fill your screen.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (onUpdateConfig != null) {
                VideoPlaybackEffectsSection(
                    config = config,
                    onUpdateConfig = onUpdateConfig
                )
            }

            videos.forEach { item ->
                val isSelected = item.id == selectedVideoId
                val thumbBitmap by produceState<Bitmap?>(
                    initialValue = null,
                    item.id,
                    item.filePath
                ) {
                    value = withContext(Dispatchers.IO) {
                        VideoLibraryManager.loadVideoThumbnail(context, item)
                    }
                }
                Surface(
                    onClick = { onSelectVideo(item.id) },
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    },
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_item_${item.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 64.dp, height = 44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            if (thumbBitmap != null) {
                                Image(
                                    bitmap = thumbBitmap!!.asImageBitmap(),
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Movie,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.7f)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val durSec = (item.durationMs / 1000L).coerceAtLeast(0L)
                            Text(
                                text = buildString {
                                    append(if (item.isBundled) "Built-in Loop" else "Custom Video")
                                    if (durSec > 0L) append(" • ${durSec}s")
                                    append(" • Tap for Fullscreen")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Active video",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (!item.isBundled) {
                            IconButton(
                                onClick = { onDeleteVideo(item.id) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("delete_video_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Delete ${item.title}",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FullscreenVisualizerStage(
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    playback: PlaybackMetadata,
    lyricsState: LyricsUiState,
    albumBitmap: Bitmap?,
    albumColors: Pair<Color?, Color?>,
    phaseProvider: () -> Float,
    peaks: FloatArray,
    onExitFullscreen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onCycleVisualizer: (Int) -> Unit,
    onCycleColorScheme: () -> VisualizerColorScheme,
    onSetBigLyricPosition: (Float, Float) -> Unit,
    onSetModernLyricPosition: (Float, Float) -> Unit,
    onCycleLyricOnDoubleTap: () -> LyricDoubleTapAdvance
) {
    val currentCycleLyric by rememberUpdatedState(onCycleLyricOnDoubleTap)
    var showHud by remember { mutableStateOf(true) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var dragAccum by remember { mutableFloatStateOf(0f) }
    var bigLyricFeedback by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }
    LaunchedEffect(bigLyricFeedback) {
        if (bigLyricFeedback != null) {
            delay(1600)
            bigLyricFeedback = null
        }
    }
    val clockStr = remember(nowMs) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMs)) }
    val activeIdx = lyricsState.activeLineIndex
    val activeLyric = lyricsState.lyrics?.lines?.getOrNull(activeIdx)?.text

    val hasActivePreview by StagePreviewArbitrator.hasActivePreview.collectAsStateWithLifecycle()
    val allowTiltGesture = config.activeStyle.isDepthFamily ||
        (config.activeStyle.isStereoMeter && config.stereo3dDepthEnabled) ||
        (config.showLyricsOverlay && lyricsState.lyrics != null)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (config.useOledBlackBg || config.activeStyle.isVideoBackground) Color.Black else Color(config.backgroundHex))
            .clipToBounds()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .depthTwoFingerTiltGesture(
                    enabled = allowTiltGesture,
                    enablePinchZoom = config.activeStyle.isDepthFamily
                )
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragAccum = 0f },
                        onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount },
                        onDragEnd = {
                            val suppressTwoFingerRelease =
                                allowTiltGesture && DepthTiltController.isRecentMultiTouch()
                            if (!suppressTwoFingerRelease) {
                                if (dragAccum > 64f) onCycleVisualizer(-1)
                                else if (dragAccum < -64f) onCycleVisualizer(1)
                            }
                            dragAccum = 0f
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { showHud = !showHud },
                        onDoubleTap = { onCycleColorScheme() }
                    )
                }
        ) {
            VisualizerStageHost(
                frameProvider = frameProvider,
                config = config,
                phaseProvider = phaseProvider,
                peaks = peaks,
                albumBitmap = albumBitmap,
                albumColors = albumColors,
                playback = playback,
                lyricsState = lyricsState,
                compactLyrics = false,
                trackVideoMotion = config.lyricEngineStyle == LyricEngineStyle.KINETIC && config.cinemaMatchVideoMotion,
                isFullscreenStage = true,
                paused = hasActivePreview,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (config.showLyricsOverlay && lyricsState.lyrics != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .depthLyricOverlayTilt(
                        enabled = true,
                        depthStrength = config.depthStrength
                    )
            ) {
                when {
                    config.lyricEngineStyle == LyricEngineStyle.MODERN -> {
                        ModernKineticLyricsOverlay(
                            lyricsState = lyricsState,
                            playback = playback,
                            frame = frameProvider(),
                            animationStyle = config.modernLyricAnimationStyle,
                            wordMode = config.modernLyricWordMode,
                            wordZoomEnabled = config.modernLyricWordZoomEnabled,
                            wordZoomLevel = config.wordZoomLevel,
                            wordGapScale = config.wordGapScale,
                            charPreZoomEnabled = config.lyricCharPreZoomEnabled,
                            neonStyle = config.modernLyricNeonStyle,
                            intensity = config.modernLyricIntensity,
                            speed = config.modernLyricSpeed,
                            animationsEnabled = config.modernLyricAnimationsEnabled,
                            albumPrimary = albumColors.first,
                            albumSecondary = albumColors.second,
                            compact = false,
                            offsetXFrac = config.modernLyricOffsetX,
                            offsetYFrac = config.modernLyricOffsetY,
                            dragEnabled = config.modernLyricDragEnabled,
                            onUpdatePosition = onSetModernLyricPosition,
                            doubleTapStyleEnabled = config.modernLyricDoubleTapStyleEnabled,
                            onDoubleTapLyric = {
                                val adv = currentCycleLyric()
                                bigLyricFeedback = adv.feedbackLabel
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(WindowInsets.safeDrawing)
                        )
                    }
                    config.lyricEngineStyle == LyricEngineStyle.KINETIC -> {
                        CinemaKineticLyricsOverlay(
                            lyricsState = lyricsState,
                            playback = playback,
                            frame = frameProvider(),
                            intensity = config.cinemaIntensity,
                            speed = config.cinemaSpeed,
                            scale = config.cinemaScale,
                            spacing = config.cinemaSpacing,
                            opacity = config.cinemaOpacity,
                            colorMode = config.cinemaColorMode,
                            albumPrimary = albumColors.first,
                            albumSecondary = albumColors.second,
                            albumBitmap = albumBitmap,
                            matchVideoMotion = config.cinemaMatchVideoMotion,
                            isVideoBackground = config.activeStyle.isVideoBackground,
                            compact = false,
                            onDoubleTapLyric = {
                                val adv = currentCycleLyric()
                                bigLyricFeedback = adv.feedbackLabel
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(WindowInsets.safeDrawing)
                        )
                    }
                    config.lyricEngineStyle == LyricEngineStyle.CLASSIC -> {
                        BigVisualizerLyricsOverlay(
                            lyricText = activeLyric.orEmpty(),
                            config = config,
                            albumBitmap = albumBitmap,
                            albumPrimary = albumColors.first,
                            albumSecondary = albumColors.second,
                            activeLine = lyricsState.lyrics.lines.getOrNull(lyricsState.activeLineIndex),
                            allLines = lyricsState.lyrics.lines,
                            playback = playback,
                            syncOffsetMs = lyricsState.syncOffsetMs,
                            isSyncedLyrics = lyricsState.lyrics.isSynced,
                            onUpdatePosition = onSetBigLyricPosition,
                            onDoubleTapLyric = {
                                val adv = currentCycleLyric()
                                bigLyricFeedback = adv.feedbackLabel
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(WindowInsets.safeDrawing)
                        )
                    }
                }
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = bigLyricFeedback != null,
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.82f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
            ) {
                Text(
                    text = bigLyricFeedback.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = showHud,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (config.activeStyle.isDepthFamily) {
                    if (config.activeStyle.isDepthStage && config.depthMaterial == DepthMaterial.SAND) {
                        IconButton(
                            onClick = {
                                DepthTiltController.requestResetSand()
                                bigLyricFeedback = "Sand reset"
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                                .testTag("fullscreen_reset_sand_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reset sand",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            DepthTiltController.requestRecalibrate()
                            bigLyricFeedback = "Level recalibrated"
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                            .testTag("fullscreen_depth_recalibrate_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CenterFocusStrong,
                            contentDescription = "Recalibrate tilt level",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .background(Color.Black, CircleShape)
                        .border(1.5.dp, Color(0xFF2196F3), CircleShape)
                ) {
                    Icon(
                        if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play or pause",
                        tint = Color.White
                    )
                }
                IconButton(
                    onClick = onExitFullscreen,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        .testTag("exit_fullscreen_button")
                ) {
                    Icon(Icons.Default.FullscreenExit, contentDescription = "Exit fullscreen", tint = Color.White)
                }
            }
        }

        AnimatedVisibility(
            visible = showHud,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (config.showClockOverlay) {
                    Text(clockStr, fontFamily = JetBrainsMonoFontFamily, fontSize = 24.sp, color = Color.White.copy(alpha = 0.9f))
                }
                if (config.showTrackOverlay) {
                    Text(playback.title, style = MaterialTheme.typography.headlineSmall, color = Color.White)
                    Text(playback.artist, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.78f))
                }
            }
        }
    }
}
