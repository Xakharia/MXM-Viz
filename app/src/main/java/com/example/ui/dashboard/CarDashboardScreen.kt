package com.example.ui.dashboard

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AudioAnalysisFrame
import com.example.model.AudioInputSource
import com.example.model.BigLyricAnimation
import com.example.model.LyricEngineStyle
import com.example.model.LyricsUiState
import com.example.model.ModernLyricAnimationStyle
import com.example.model.OutputDeviceType
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.ui.lyrics.BigVisualizerLyricsOverlay
import com.example.ui.lyrics.CinemaKineticLyricsOverlay
import com.example.ui.lyrics.ModernKineticLyricsOverlay
import com.example.ui.lyrics.TimedLyricBannerHost
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.visualizer.DepthTiltController
import com.example.ui.visualizer.StagePreviewArbitrator
import com.example.ui.visualizer.VisualizerStageHost
import com.example.ui.visualizer.depthLyricOverlayTilt
import com.example.ui.visualizer.depthTwoFingerTiltGesture
import com.example.ui.visualizer.smoothAudioFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.abs

@Composable
fun CarDashboardScreen(
    frame: AudioAnalysisFrame,
    config: VisualizerConfig,
    playback: PlaybackMetadata,
    currentDevice: OutputDeviceType,
    activeSource: AudioInputSource,
    mediaVolumePercent: Int,
    lyricsState: LyricsUiState,
    albumBitmap: Bitmap?,
    albumColors: Pair<Color?, Color?>,
    isFullscreen: Boolean,
    onSetFullscreen: (Boolean) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNextTrack: () -> Unit,
    onPrevTrack: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onCycleVisualizer: (Int) -> Unit,
    onCycleColorScheme: () -> VisualizerColorScheme,
    onToggleFavorite: (Int) -> Unit,
    onSetFavoritesOnly: (Boolean) -> Unit,
    onAdjustVolume: (Int) -> Int,
    onMediaProjectionResult: (Int, Intent) -> Unit = { _, _ -> },
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit,
    onNavigateVisualizerStyles: () -> Unit,
    onNavigateLyrics: () -> Unit,
    onNavigateSettings: () -> Unit,
    onCycleLyricFontSize: () -> Unit = {},
    onCycleLyricTransitionEffect: () -> Unit = {},
    onSetBigVisualizerLyrics: (Boolean) -> Unit = { enabled ->
        onUpdateConfig { it.copy(showBigVisualizerLyrics = enabled) }
    },
    onCycleBigLyricAnimation: () -> BigLyricAnimation = {
        val next = config.bigLyricAnimation.next()
        onUpdateConfig { it.copy(bigLyricAnimation = it.bigLyricAnimation.next()) }
        next
    },
    onSetBigLyricPosition: (Float, Float) -> Unit = { x, y ->
        onUpdateConfig { it.copy(bigLyricOffsetX = x, bigLyricOffsetY = y) }
    },
    onCycleModernAnimationStyle: () -> ModernLyricAnimationStyle = {
        val next = config.modernLyricAnimationStyle.next()
        onUpdateConfig { it.copy(modernLyricAnimationStyle = it.modernLyricAnimationStyle.next()) }
        next
    },
    onSetModernLyricPosition: (Float, Float) -> Unit = { x, y ->
        onUpdateConfig { it.copy(modernLyricOffsetX = x, modernLyricOffsetY = y) }
    },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val phaseState = remember { mutableFloatStateOf(0f) }
    val renderedFrameState = remember { mutableStateOf(frame) }
    val latestFrame by rememberUpdatedState(frame)
    val peaks = remember { FloatArray(68) }

    var showHud by remember { mutableStateOf(true) }
    var showTopBar by remember { mutableStateOf(true) }
    var topBarInteractionTick by remember { mutableIntStateOf(0) }
    var playerMenuInteractionTick by remember { mutableIntStateOf(0) }
    var isPlayerMenuIdle by remember { mutableStateOf(false) }
    var dismissedStereoCapturePrompt by remember { mutableStateOf(false) }
    val hasActivePreview by StagePreviewArbitrator.hasActivePreview.collectAsStateWithLifecycle()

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

    var volumeBannerPercent by remember { mutableStateOf<Int?>(null) }
    var styleBannerTitle by remember { mutableStateOf<String?>(null) }
    var paletteBannerLabel by remember { mutableStateOf<String?>(null) }
    var bigLyricBannerLabel by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(config.animationSpeed, config.targetFps, config.styleIndex) {
        val fps = config.targetFps.coerceIn(30, 90)
        val intervalNs = (1_000_000_000L / fps).coerceAtLeast(10_000_000L)
        var lastTickNs = 0L
        while (isActive) {
            withFrameNanos { frameTimeNanos ->
                if (lastTickNs == 0L) {
                    lastTickNs = frameTimeNanos
                    renderedFrameState.value = latestFrame
                } else if (frameTimeNanos - lastTickNs >= intervalNs) {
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

    LaunchedEffect(topBarInteractionTick, showHud) {
        if (showHud) {
            showTopBar = true
            delay(3000)
            showTopBar = false
        } else {
            showTopBar = false
        }
    }

    LaunchedEffect(playerMenuInteractionTick, showHud, isFullscreen) {
        isPlayerMenuIdle = false
        if (showHud) {
            delay(5_000L)
            isPlayerMenuIdle = true
        }
    }
    val playerMenuAlpha by animateFloatAsState(
        targetValue = if (isPlayerMenuIdle) 0.20f else 1.0f,
        animationSpec = tween(durationMillis = 550),
        label = "playerMenuIdleAlpha"
    )

    LaunchedEffect(volumeBannerPercent) {
        if (volumeBannerPercent != null) {
            delay(1600)
            volumeBannerPercent = null
        }
    }
    LaunchedEffect(styleBannerTitle) {
        if (styleBannerTitle != null) {
            delay(1500)
            styleBannerTitle = null
        }
    }
    LaunchedEffect(paletteBannerLabel) {
        if (paletteBannerLabel != null) {
            delay(1500)
            paletteBannerLabel = null
        }
    }
    LaunchedEffect(bigLyricBannerLabel) {
        if (bigLyricBannerLabel != null) {
            delay(1600)
            bigLyricBannerLabel = null
        }
    }

    if (!isFullscreen) {
        BackHandler { onSetFullscreen(true) }
    }

    val activeIdx = lyricsState.activeLineIndex
    val previousLyric = if (activeIdx > 0) {
        lyricsState.lyrics?.lines?.getOrNull(activeIdx - 1)?.text?.takeIf { it.isNotBlank() }
    } else null
    val currentLyric = lyricsState.lyrics?.lines?.getOrNull(activeIdx)?.text
    val nextLyric = if (activeIdx >= 0) {
        lyricsState.lyrics?.lines?.getOrNull(activeIdx + 1)?.text?.takeIf { it.isNotBlank() }
    } else null

    Column(
        modifier = modifier
            .fillMaxSize()
            .then(if (isFullscreen) Modifier else Modifier.padding(12.dp)),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(if (isFullscreen) 0.dp else 24.dp),
                color = if (config.useOledBlackBg) Color.Black else Color(config.backgroundHex),
                border = if (isFullscreen) null else BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
            ) {
                var totalDx by remember { mutableFloatStateOf(0f) }
                var totalDy by remember { mutableFloatStateOf(0f) }
                var volStepAccum by remember { mutableFloatStateOf(0f) }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (isFullscreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier)
                ) {
                    val isWide = maxWidth > maxHeight
                    val landscapeMaxW = (maxWidth * 0.44f).coerceAtLeast(180.dp)
                    val landscapeMaxH = (maxHeight * 0.44f).coerceAtLeast(110.dp)

                    val allowTiltGesture = config.activeStyle.isDepthFamily ||
                        (config.activeStyle.isStereoMeter && config.stereo3dDepthEnabled) ||
                        (config.showLyricsOverlay && lyricsState.lyrics != null)

                    val visualizerTouchBox: @Composable (Modifier) -> Unit = { boxModifier ->
                        Box(
                            modifier = boxModifier
                                .fillMaxWidth()
                                .clipToBounds()
                                .testTag("visualizer_touch_surface")
                                .depthTwoFingerTiltGesture(allowTiltGesture)
                                .pointerInput(config.styleIndex, config.favoritesOnlyMode, allowTiltGesture) {
                                    detectDragGestures(
                                        onDragStart = {
                                            totalDx = 0f
                                            totalDy = 0f
                                            volStepAccum = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            totalDx += dragAmount.x
                                            totalDy += dragAmount.y
                                            if (abs(totalDy) > abs(totalDx) * 1.25f) {
                                                volStepAccum += dragAmount.y
                                                if (volStepAccum <= -56f) {
                                                    volumeBannerPercent = onAdjustVolume(1)
                                                    volStepAccum = 0f
                                                } else if (volStepAccum >= 56f) {
                                                    volumeBannerPercent = onAdjustVolume(-1)
                                                    volStepAccum = 0f
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            val suppressTwoFingerRelease =
                                                allowTiltGesture && DepthTiltController.isRecentMultiTouch()
                                            if (!suppressTwoFingerRelease && abs(totalDx) > abs(totalDy) && abs(totalDx) > 64f) {
                                                val delta = if (totalDx < 0f) 1 else -1
                                                onCycleVisualizer(delta)
                                                val list = config.displayableStyles()
                                                val cur = list.indexOfFirst { it.index == config.styleIndex }.coerceAtLeast(0)
                                                val nextStyle = list[((cur + delta) % list.size + list.size) % list.size]
                                                styleBannerTitle = nextStyle.title
                                            }
                                            totalDx = 0f
                                            totalDy = 0f
                                            volStepAccum = 0f
                                        }
                                    )
                                }
                                .pointerInput(
                                    config.lyricEngineStyle,
                                    config.showBigVisualizerLyrics,
                                    config.showLyricsOverlay,
                                    config.bigLyricAnimation,
                                    config.modernLyricAnimationStyle
                                ) {
                                    detectTapGestures(
                                        onTap = {
                                            showHud = !showHud
                                            if (showHud) {
                                                topBarInteractionTick++
                                                playerMenuInteractionTick++
                                            }
                                        },
                                        onDoubleTap = { offset ->
                                            val inCenter = offset.x in (size.width * 0.18f)..(size.width * 0.82f) &&
                                                offset.y in (size.height * 0.16f)..(size.height * 0.84f)
                                            if (config.lyricEngineStyle == LyricEngineStyle.CLASSIC &&
                                                config.showBigVisualizerLyrics &&
                                                config.showLyricsOverlay &&
                                                inCenter
                                            ) {
                                                val nextAnim = onCycleBigLyricAnimation()
                                                bigLyricBannerLabel = "Big Lyric: ${nextAnim.label}"
                                            } else {
                                                val nextPalette = onCycleColorScheme()
                                                paletteBannerLabel = nextPalette.label
                                            }
                                        },
                                        onLongPress = { offset ->
                                            val inCenter = offset.x in (size.width * 0.18f)..(size.width * 0.82f) &&
                                                offset.y in (size.height * 0.16f)..(size.height * 0.84f)
                                            if (config.lyricEngineStyle == LyricEngineStyle.CLASSIC && config.showBigVisualizerLyrics && inCenter) {
                                                onSetBigVisualizerLyrics(false)
                                                bigLyricBannerLabel = "Returned to Lyric Box"
                                            }
                                        }
                                    )
                                }
                        ) {
                            VisualizerStageHost(
                                frameProvider = { renderedFrameState.value },
                                config = config,
                                phaseProvider = { phaseState.floatValue },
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

                            if (config.lyricEngineStyle == LyricEngineStyle.CLASSIC &&
                                config.showBigVisualizerLyrics &&
                                config.showLyricsOverlay &&
                                lyricsState.lyrics != null
                            ) {
                                BigVisualizerLyricsOverlay(
                                    lyricText = currentLyric.orEmpty(),
                                    config = config,
                                    albumBitmap = albumBitmap,
                                    albumPrimary = albumColors.first,
                                    albumSecondary = albumColors.second,
                                    activeLine = lyricsState.lyrics.lines.getOrNull(activeIdx),
                                    allLines = lyricsState.lyrics.lines,
                                    playback = playback,
                                    syncOffsetMs = lyricsState.syncOffsetMs,
                                    isSyncedLyrics = lyricsState.lyrics.isSynced,
                                    onUpdatePosition = onSetBigLyricPosition,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .depthLyricOverlayTilt(
                                            enabled = true,
                                            depthStrength = config.depthStrength
                                        )
                                )
                            }

                            val isStereoStyle = config.activeStyle.isStereoMeter
                            if (showHud &&
                                isStereoStyle &&
                                activeSource == AudioInputSource.EXTERNAL_SESSION &&
                                !dismissedStereoCapturePrompt &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("stereo_internal_capture_prompt"),
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.Black.copy(alpha = 0.82f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.GraphicEq,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Use Internal Capture for true L/R stereo",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        FilledTonalButton(
                                            onClick = launchInternalCapture,
                                            colors = ButtonDefaults.filledTonalButtonColors(
                                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                                contentColor = MaterialTheme.colorScheme.primary
                                            ),
                                            modifier = Modifier.testTag("stereo_switch_internal_capture_button")
                                        ) {
                                            Text("Switch")
                                        }
                                        IconButton(
                                            onClick = { dismissedStereoCapturePrompt = true },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Dismiss capture prompt",
                                                tint = Color.White.copy(alpha = 0.7f),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                androidx.compose.animation.AnimatedVisibility(visible = volumeBannerPercent != null) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color.Black.copy(alpha = 0.78f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Text(
                                                text = "Media Volume ${volumeBannerPercent ?: mediaVolumePercent}%",
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                                androidx.compose.animation.AnimatedVisibility(visible = styleBannerTitle != null) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color.Black.copy(alpha = 0.78f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary)
                                    ) {
                                        Text(
                                            text = styleBannerTitle.orEmpty(),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                        )
                                    }
                                }
                                androidx.compose.animation.AnimatedVisibility(visible = paletteBannerLabel != null) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color.Black.copy(alpha = 0.78f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(Icons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                            Text(
                                                text = "Palette: ${paletteBannerLabel.orEmpty()}",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = Color.White,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                androidx.compose.animation.AnimatedVisibility(visible = bigLyricBannerLabel != null) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color.Black.copy(alpha = 0.80f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                    ) {
                                        Text(
                                            text = bigLyricBannerLabel.orEmpty(),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                                .testTag("big_lyric_feedback_banner")
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isWide) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            visualizerTouchBox(Modifier.fillMaxSize())

                            if (config.showLyricsOverlay && lyricsState.lyrics != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .depthLyricOverlayTilt(
                                            enabled = true,
                                            depthStrength = config.depthStrength
                                        )
                                ) {
                                    when (config.lyricEngineStyle) {
                                        LyricEngineStyle.MODERN -> {
                                            ModernKineticLyricsOverlay(
                                                lyricsState = lyricsState,
                                                playback = playback,
                                                frame = renderedFrameState.value,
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
                                                compact = false,
                                                offsetXFrac = config.modernLyricOffsetX,
                                                offsetYFrac = config.modernLyricOffsetY,
                                                dragEnabled = config.modernLyricDragEnabled,
                                                onUpdatePosition = onSetModernLyricPosition,
                                                doubleTapStyleEnabled = config.modernLyricDoubleTapStyleEnabled,
                                                onDoubleTapLyric = {
                                                    val nextStyle = onCycleModernAnimationStyle()
                                                    bigLyricBannerLabel = "Kinetic: ${nextStyle.label}"
                                                },
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        LyricEngineStyle.KINETIC -> {
                                            CinemaKineticLyricsOverlay(
                                                lyricsState = lyricsState,
                                                playback = playback,
                                                frame = renderedFrameState.value,
                                                intensity = config.cinemaIntensity,
                                                speed = config.cinemaSpeed,
                                                scale = config.cinemaScale,
                                                spacing = config.cinemaSpacing,
                                                opacity = config.cinemaOpacity,
                                                matchVideoMotion = config.cinemaMatchVideoMotion,
                                                isVideoBackground = config.activeStyle.isVideoBackground,
                                                compact = false,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        LyricEngineStyle.CLASSIC -> {
                                            if (showHud && !config.showBigVisualizerLyrics) {
                                                TimedLyricBannerHost(
                                                    lyricText = currentLyric,
                                                    fontSize = config.lyricFontSize,
                                                    fontFamily = config.lyricFontFamily,
                                                    transitionEffect = config.lyricTransitionEffect,
                                                    visualEffect = config.lyricVisualEffect,
                                                    wordMode = config.classicWordMode,
                                                    wordZoomLevel = config.wordZoomLevel,
                                                    wordGapScale = config.wordGapScale,
                                                    activeLine = lyricsState.lyrics.lines.getOrNull(activeIdx),
                                                    allLines = lyricsState.lyrics.lines,
                                                    playback = playback,
                                                    syncOffsetMs = lyricsState.syncOffsetMs,
                                                    isSyncedLyrics = lyricsState.lyrics.isSynced,
                                                    onCycleFontSize = onCycleLyricFontSize,
                                                    onCycleTransitionEffect = onCycleLyricTransitionEffect,
                                                    onLongClickBanner = {
                                                        onSetBigVisualizerLyrics(true)
                                                        bigLyricBannerLabel = "Big Lyrics: ${config.bigLyricAnimation.label}"
                                                    },
                                                    modifier = Modifier
                                                        .align(Alignment.TopCenter)
                                                        .padding(top = if (showTopBar) 62.dp else 12.dp, start = 16.dp, end = 16.dp)
                                                        .widthIn(max = (this@BoxWithConstraints.maxWidth * 0.64f).coerceAtLeast(240.dp))
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = showHud && showTopBar,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically(),
                                modifier = Modifier.align(Alignment.TopCenter)
                            ) {
                                CarAutoTopBar(
                                    config = config,
                                    isFullscreen = isFullscreen,
                                    glassStyleEnabled = config.playerMenuGlassEnabled,
                                    onToggleFavorite = { idx ->
                                        topBarInteractionTick++
                                        playerMenuInteractionTick++
                                        onToggleFavorite(idx)
                                    },
                                    onSetFavoritesOnly = { enabled ->
                                        topBarInteractionTick++
                                        playerMenuInteractionTick++
                                        onSetFavoritesOnly(enabled)
                                    },
                                    onToggleFullscreen = {
                                        topBarInteractionTick++
                                        playerMenuInteractionTick++
                                        onSetFullscreen(!isFullscreen)
                                    },
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = showHud,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically(),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(10.dp)
                                    .widthIn(max = landscapeMaxW)
                                    .heightIn(max = landscapeMaxH)
                            ) {
                                CarCompactLandscapeControlsBox(
                                    playback = playback,
                                    activeSource = activeSource,
                                    albumBitmap = albumBitmap,
                                    glassStyleEnabled = config.playerMenuGlassEnabled,
                                    playerMenuAlpha = playerMenuAlpha,
                                    onPlayerMenuInteract = { playerMenuInteractionTick++ },
                                    onPrevTrack = onPrevTrack,
                                    onTogglePlayPause = onTogglePlayPause,
                                    onNextTrack = onNextTrack,
                                    onSeekTo = onSeekTo,
                                    onNavigateVisualizerStyles = onNavigateVisualizerStyles,
                                    onNavigateLyrics = onNavigateLyrics,
                                    onNavigateSettings = onNavigateSettings
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = showHud && showTopBar,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically()
                            ) {
                                CarAutoTopBar(
                                    config = config,
                                    isFullscreen = isFullscreen,
                                    glassStyleEnabled = config.playerMenuGlassEnabled,
                                    onToggleFavorite = { idx ->
                                        topBarInteractionTick++
                                        playerMenuInteractionTick++
                                        onToggleFavorite(idx)
                                    },
                                    onSetFavoritesOnly = { enabled ->
                                        topBarInteractionTick++
                                        playerMenuInteractionTick++
                                        onSetFavoritesOnly(enabled)
                                    },
                                    onToggleFullscreen = {
                                        topBarInteractionTick++
                                        playerMenuInteractionTick++
                                        onSetFullscreen(!isFullscreen)
                                    },
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            ) {
                                visualizerTouchBox(Modifier.fillMaxSize())

                                if (config.showLyricsOverlay && lyricsState.lyrics != null) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .depthLyricOverlayTilt(
                                                enabled = true,
                                                depthStrength = config.depthStrength
                                            )
                                    ) {
                                        when (config.lyricEngineStyle) {
                                            LyricEngineStyle.MODERN -> {
                                                ModernKineticLyricsOverlay(
                                                    lyricsState = lyricsState,
                                                    playback = playback,
                                                    frame = renderedFrameState.value,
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
                                                    compact = false,
                                                    offsetXFrac = config.modernLyricOffsetX,
                                                    offsetYFrac = config.modernLyricOffsetY,
                                                    dragEnabled = config.modernLyricDragEnabled,
                                                    onUpdatePosition = onSetModernLyricPosition,
                                                    doubleTapStyleEnabled = config.modernLyricDoubleTapStyleEnabled,
                                                    onDoubleTapLyric = {
                                                        val nextStyle = onCycleModernAnimationStyle()
                                                        bigLyricBannerLabel = "Kinetic: ${nextStyle.label}"
                                                    },
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                            LyricEngineStyle.KINETIC -> {
                                                CinemaKineticLyricsOverlay(
                                                    lyricsState = lyricsState,
                                                    playback = playback,
                                                    frame = renderedFrameState.value,
                                                    intensity = config.cinemaIntensity,
                                                    speed = config.cinemaSpeed,
                                                    scale = config.cinemaScale,
                                                    spacing = config.cinemaSpacing,
                                                    opacity = config.cinemaOpacity,
                                                    matchVideoMotion = config.cinemaMatchVideoMotion,
                                                    isVideoBackground = config.activeStyle.isVideoBackground,
                                                    compact = false,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                            LyricEngineStyle.CLASSIC -> Unit
                                        }
                                    }
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = showHud,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically()
                            ) {
                                CarAutoBottomDeck(
                                    isWide = false,
                                    config = config,
                                    playback = playback,
                                    currentDevice = currentDevice,
                                    activeSource = activeSource,
                                    albumBitmap = albumBitmap,
                                    currentLyric = currentLyric,
                                    activeLine = lyricsState.lyrics?.lines?.getOrNull(activeIdx),
                                    allLines = lyricsState.lyrics?.lines.orEmpty(),
                                    syncOffsetMs = lyricsState.syncOffsetMs,
                                    isSyncedLyrics = lyricsState.lyrics?.isSynced == true,
                                    glassStyleEnabled = config.playerMenuGlassEnabled,
                                    playerMenuAlpha = playerMenuAlpha,
                                    onPlayerMenuInteract = { playerMenuInteractionTick++ },
                                    onPrevTrack = onPrevTrack,
                                    onTogglePlayPause = onTogglePlayPause,
                                    onNextTrack = onNextTrack,
                                    onSeekTo = onSeekTo,
                                    onNavigateVisualizerStyles = onNavigateVisualizerStyles,
                                    onNavigateLyrics = onNavigateLyrics,
                                    onNavigateSettings = onNavigateSettings,
                                    onCycleLyricFontSize = onCycleLyricFontSize,
                                    onCycleLyricTransitionEffect = onCycleLyricTransitionEffect,
                                    onPromoteToBigLyrics = {
                                        onSetBigVisualizerLyrics(true)
                                        bigLyricBannerLabel = "Big Lyrics: ${config.bigLyricAnimation.label}"
                                    },
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
