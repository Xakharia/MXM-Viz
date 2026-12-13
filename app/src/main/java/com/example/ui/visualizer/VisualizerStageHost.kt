package com.example.ui.visualizer

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.AudioAnalysisFrame
import com.example.model.LyricEngineStyle
import com.example.model.LyricLine
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.RenderEngineMode
import com.example.model.SyncedLyrics
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.ui.lyrics.BigVisualizerLyricsOverlay
import com.example.ui.lyrics.CinemaKineticLyricsOverlay
import com.example.ui.lyrics.ModernKineticLyricsOverlay
import com.example.ui.lyrics.TimedLyricBannerHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Unified visualizer stage router shared across:
 * - Visualizer stage card
 * - Fullscreen visualizer stage
 * - Car Dashboard
 * - Live Settings previews
 *
 * Uses OpenGL ES 3.0+ (with clean ES 2.0 fallback) when OPENGL mode is active,
 * falling back to Standard Canvas if hardware lacks ES 2.0+ or initialization fails.
 * Also keeps phone-tilt gravity active for Stereo 3D needle shadows and global 3D lyrics.
 */
@Composable
fun VisualizerStageHost(
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    phaseProvider: () -> Float,
    peaks: FloatArray,
    albumBitmap: Bitmap?,
    albumColors: Pair<Color?, Color?>,
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    compactLyrics: Boolean = false,
    trackVideoMotion: Boolean = false,
    isFullscreenStage: Boolean = true,
    paused: Boolean = false,
    glStartupFailed: Boolean = false,
    onGlStartupFailed: (String) -> Unit = {},
    stageFallbackContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var localGlFailure by remember { mutableStateOf(false) }

    // Probe OpenGL ES 3.0+ / ES 2.0 upfront when OPENGL is configured
    LaunchedEffect(config.renderEngineMode, glStartupFailed) {
        if (config.renderEngineMode == RenderEngineMode.OPENGL && !glStartupFailed && !localGlFailure) {
            val probe = withContext(Dispatchers.Default) {
                GlCapabilityProbe.probeOpenGlEs()
            }
            probe.onFailure { err ->
                localGlFailure = true
                onGlStartupFailed(err.message ?: "OpenGL ES is unavailable on this device. Using Standard Canvas.")
            }
        }
    }

    val effectiveEngine = GlEngineRouting.resolveEffectiveEngine(
        config = config,
        glStartupFailed = glStartupFailed || localGlFailure
    )

    val needsNonDepthGravity = !config.activeStyle.isDepthFamily && (
        (config.activeStyle.isStereoMeter && config.stereo3dDepthEnabled) ||
            config.showLyricsOverlay ||
            config.showBigVisualizerLyrics
        )
    val sensorTracker = remember(context) { DepthGravitySensorTracker(context) }
    sensorTracker.tiltSensitivity = config.depthTiltSensitivity.coerceIn(0.2f, 2.5f)

    DisposableEffect(lifecycleOwner, sensorTracker, needsNonDepthGravity) {
        if (!needsNonDepthGravity) {
            sensorTracker.stop()
            onDispose { sensorTracker.stop() }
        } else {
            val started = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (started) {
                sensorTracker.start(resetBaseline = false)
            }
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START,
                    Lifecycle.Event.ON_RESUME -> sensorTracker.start(resetBaseline = false)
                    Lifecycle.Event.ON_PAUSE,
                    Lifecycle.Event.ON_STOP -> sensorTracker.stop()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                sensorTracker.stop()
            }
        }
    }

    // When Canvas or Video handles rendering (not GL render thread), drive DepthTiltController
    // so Stereo 3D needle shadows and global 3D tilted lyrics still react smoothly to phone tilt.
    LaunchedEffect(needsNonDepthGravity, effectiveEngine, paused, config.activeStyle) {
        if (needsNonDepthGravity && (effectiveEngine != RenderEngineMode.OPENGL || config.activeStyle.isVideoBackground)) {
            var lastNs = 0L
            while (true) {
                withFrameNanos { nowNs ->
                    val dt = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                    lastNs = nowNs
                    if (!paused) {
                        sensorTracker.syncRecalibrateNonce(DepthTiltController.recalibrateNonce)
                        val g = sensorTracker.latestGravity
                        DepthTiltController.stepFrame(
                            sensorX = g.tiltX,
                            sensorY = g.tiltY,
                            dtSec = dt,
                            movementAmount = 0f,
                            movementSpeed = 1f
                        )
                    }
                }
            }
        }
    }

    val readGravity: () -> CalibratedGravity = {
        sensorTracker.syncRecalibrateNonce(DepthTiltController.recalibrateNonce)
        sensorTracker.latestGravity
    }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            config.activeStyle.isDepthFamily -> {
                DepthVisualizerSurface(
                    frameProvider = frameProvider,
                    config = config,
                    albumBitmap = albumBitmap,
                    albumColors = albumColors,
                    paused = paused,
                    onGlStartupFailed = { msg ->
                        localGlFailure = true
                        onGlStartupFailed(msg)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            effectiveEngine == RenderEngineMode.OPENGL -> {
                UnifiedGlVisualizerSurface(
                    frameProvider = frameProvider,
                    config = config,
                    phaseProvider = phaseProvider,
                    peaks = peaks,
                    albumBitmap = albumBitmap,
                    albumColors = albumColors,
                    playback = playback,
                    lyricsState = lyricsState,
                    compactLyrics = compactLyrics,
                    paused = paused,
                    gravityProvider = readGravity,
                    onGlStartupFailed = { msg ->
                        localGlFailure = true
                        onGlStartupFailed(msg)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            config.activeStyle.isVideoBackground -> {
                if (stageFallbackContent != null && !isFullscreenStage) {
                    stageFallbackContent()
                } else {
                    LoopedVideoBackgroundSurface(
                        video = config.activeVideo(),
                        trackMotion = trackVideoMotion,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            else -> {
                if (config.showAlbumArtBg &&
                    albumBitmap != null &&
                    !config.useOledBlackBg &&
                    config.activeStyle.supportsAlbumArtBackdrop
                ) {
                    Image(
                        bitmap = albumBitmap.asImageBitmap(),
                        contentDescription = "Album artwork backdrop",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(0.20f)
                    )
                }

                val calG = if (needsNonDepthGravity) readGravity() else CalibratedGravity()
                VisualizerCanvas(
                    frameProvider = frameProvider,
                    config = config,
                    phaseProvider = phaseProvider,
                    peaks = peaks,
                    albumPrimary = albumColors.first,
                    albumSecondary = albumColors.second,
                    albumBitmap = albumBitmap,
                    gravityX = calG.gx,
                    gravityY = calG.gy,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

/**
 * Reusable live stage preview container embedded inside visualizer, lyric, and engine settings
 * menus. Acquires a [StagePreviewArbitrator] token so background stages pause automatically
 * while the user is inspecting or tweaking parameters.
 */
@Composable
fun StageLivePreviewBox(
    previewKey: String,
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    albumBitmap: Bitmap? = null,
    albumColors: Pair<Color?, Color?> = null to null,
    height: Dp = 176.dp,
    showLyricsPreview: Boolean = config.showLyricsOverlay,
    modifier: Modifier = Modifier,
    testTag: String = "live_stage_preview"
) {
    val previewToken = remember(previewKey) { "preview_${previewKey}_${UUID.randomUUID()}" }
    DisposableEffect(previewToken) {
        StagePreviewArbitrator.acquire(previewToken)
        onDispose { StagePreviewArbitrator.release(previewToken) }
    }

    val phaseState = remember { mutableFloatStateOf(0f) }
    val peaks = remember { FloatArray(68) }

    LaunchedEffect(config.animationSpeed, config.targetFps, config.styleIndex) {
        val fps = config.targetFps.coerceIn(30, 90)
        val intervalNs = (1_000_000_000L / fps).coerceAtLeast(10_000_000L)
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) {
                    lastNs = nowNs
                } else if (nowNs - lastNs >= intervalNs) {
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                    lastNs = nowNs
                    phaseState.floatValue += dt * config.animationSpeed
                }
            }
        }
    }

    val hasTrackLyrics = lyricsState.lyrics != null && lyricsState.lyrics.lines.isNotEmpty()
    val effectiveLyricsState = remember(lyricsState, playback.title, playback.artist) {
        val existing = lyricsState.lyrics
        if (existing != null && existing.lines.isNotEmpty()) {
            lyricsState
        } else {
            LyricsUiState(
                lyrics = SyncedLyrics(
                    trackTitle = playback.title.ifBlank { "Live Preview" },
                    artistName = playback.artist.ifBlank { "MXM Vis" },
                    durationSec = 180,
                    lines = listOf(
                        LyricLine(0L, "Feel the rhythm glow in the dark", endTimeMs = 3_000L),
                        LyricLine(3_000L, "Every beat shapes light and depth", endTimeMs = 6_000L)
                    ),
                    isSynced = true
                ),
                activeLineIndex = 0
            )
        }
    }

    val effectivePlayback = remember(playback, hasTrackLyrics) {
        if (hasTrackLyrics) playback else playback.copy(positionMs = 1_200L)
    }

    val effectiveActiveIndex = if (hasTrackLyrics) {
        lyricsState.activeLineIndex.coerceIn(0, lyricsState.lyrics.lines.lastIndex)
    } else {
        0
    }
    val resolvedPreviewLyrics = effectiveLyricsState.copy(activeLineIndex = effectiveActiveIndex)
    val previewActiveLyric = resolvedPreviewLyrics.lyrics?.lines?.getOrNull(effectiveActiveIndex)?.text

    val bgColor = if (config.useOledBlackBg || config.activeStyle.isVideoBackground) {
        Color.Black
    } else {
        Color(config.backgroundHex)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = bgColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(18.dp))
            .testTag(testTag)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            VisualizerStageHost(
                frameProvider = frameProvider,
                config = config,
                phaseProvider = { phaseState.floatValue },
                peaks = peaks,
                albumBitmap = albumBitmap,
                albumColors = albumColors,
                playback = effectivePlayback,
                lyricsState = resolvedPreviewLyrics,
                compactLyrics = true,
                trackVideoMotion = false,
                isFullscreenStage = false,
                paused = false,
                stageFallbackContent = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Video • ${config.activeVideo().title}",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .depthTwoFingerTiltGesture(
                        config.activeStyle.isDepthFamily ||
                            (config.activeStyle.isStereoMeter && config.stereo3dDepthEnabled) ||
                            showLyricsPreview
                    )
            )

            if (showLyricsPreview) {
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
                                lyricsState = resolvedPreviewLyrics,
                                playback = effectivePlayback,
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
                                dragEnabled = false,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        LyricEngineStyle.KINETIC -> {
                            CinemaKineticLyricsOverlay(
                                lyricsState = resolvedPreviewLyrics,
                                playback = effectivePlayback,
                                frame = frameProvider(),
                                intensity = config.cinemaIntensity,
                                speed = config.cinemaSpeed,
                                scale = config.cinemaScale,
                                spacing = config.cinemaSpacing,
                                opacity = config.cinemaOpacity,
                                matchVideoMotion = config.cinemaMatchVideoMotion,
                                isVideoBackground = config.activeStyle.isVideoBackground,
                                compact = true,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        LyricEngineStyle.CLASSIC -> {
                            if (config.showBigVisualizerLyrics) {
                                BigVisualizerLyricsOverlay(
                                    lyricText = previewActiveLyric.orEmpty(),
                                    config = config,
                                    albumBitmap = albumBitmap,
                                    albumPrimary = albumColors.first,
                                    albumSecondary = albumColors.second,
                                    activeLine = resolvedPreviewLyrics.lyrics?.lines?.getOrNull(effectiveActiveIndex),
                                    allLines = resolvedPreviewLyrics.lyrics?.lines.orEmpty(),
                                    playback = effectivePlayback,
                                    syncOffsetMs = resolvedPreviewLyrics.syncOffsetMs,
                                    isSyncedLyrics = true,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                TimedLyricBannerHost(
                                    lyricText = previewActiveLyric,
                                    fontSize = config.lyricFontSize,
                                    fontFamily = config.lyricFontFamily,
                                    transitionEffect = config.lyricTransitionEffect,
                                    visualEffect = config.lyricVisualEffect,
                                    wordMode = config.classicWordMode,
                                    wordZoomLevel = config.wordZoomLevel,
                                    wordGapScale = config.wordGapScale,
                                    activeLine = resolvedPreviewLyrics.lyrics?.lines?.getOrNull(effectiveActiveIndex),
                                    allLines = resolvedPreviewLyrics.lyrics?.lines.orEmpty(),
                                    playback = effectivePlayback,
                                    syncOffsetMs = resolvedPreviewLyrics.syncOffsetMs,
                                    isSyncedLyrics = true,
                                    onCycleFontSize = {},
                                    onCycleTransitionEffect = {},
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.56f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            ) {
                Text(
                    text = "LIVE PREVIEW • ${config.activeStyle.title}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

