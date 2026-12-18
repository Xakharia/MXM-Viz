package com.example.ui.lyrics

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.BoxWithConstraints
import com.example.model.AudioAnalysisFrame
import com.example.model.BigLyricAnimation
import com.example.model.BigLyricColorOption
import com.example.model.KineticLyricColorMode
import com.example.model.LyricDoubleTapAdvance
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontFamily
import com.example.model.LyricFontSize
import com.example.model.LyricTransitionEffect
import com.example.model.LyricVisualEffect
import com.example.model.LyricsUiState
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.PlaybackMetadata
import android.graphics.Bitmap
import com.example.model.WordZoomLevel
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.VisualizerConfig
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.toComposeFontFamily
import com.example.ui.visualizer.DepthGravitySensorTracker
import com.example.ui.visualizer.DepthTiltController
import com.example.ui.visualizer.depthTwoFingerTiltGesture
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsScreen(
    playback: PlaybackMetadata,
    lyricsState: LyricsUiState,
    autoLyricsEnabled: Boolean,
    lyricFontSize: LyricFontSize = LyricFontSize.NORMAL,
    lyricFontFamily: LyricFontFamily = LyricFontFamily.DEFAULT,
    lyricTransitionEffect: LyricTransitionEffect = LyricTransitionEffect.FLOW,
    bigLyricAnimation: BigLyricAnimation = BigLyricAnimation.SCROLL_UP,
    bigLyricColor: BigLyricColorOption = BigLyricColorOption.AUTO,
    bigLyricTransparencyPercent: Int = 20,
    lyricVisualEffect: LyricVisualEffect = LyricVisualEffect.NONE,
    classicWordMode: ModernLyricWordMode = ModernLyricWordMode.LINE_BY_LINE,
    onSelectClassicWordMode: (ModernLyricWordMode) -> Unit = {},
    hasCustomBigLyricPosition: Boolean = false,
    onSetAutoLyrics: (Boolean) -> Unit,
    onRefreshLyrics: (String, String, Int) -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onCycleFontSize: () -> Unit = {},
    onCycleTransitionEffect: () -> Unit = {},
    onSelectFontSize: (LyricFontSize) -> Unit = {},
    onSelectFontFamily: (LyricFontFamily) -> Unit = {},
    onSelectTransitionEffect: (LyricTransitionEffect) -> Unit = {},
    onCycleBigLyricAnimation: () -> Unit = {},
    onSelectBigLyricAnimation: (BigLyricAnimation) -> Unit = {},
    onSelectBigLyricColor: (BigLyricColorOption) -> Unit = {},
    onSetBigLyricTransparencyPercent: (Int) -> Unit = {},
    onSelectVisualEffect: (LyricVisualEffect) -> Unit = {},
    onCycleVisualEffect: () -> Unit = {},
    onResetBigLyricPosition: () -> Unit = {},
    lyricEngineStyle: LyricEngineStyle = LyricEngineStyle.MODERN,
    modernAnimationStyle: ModernLyricAnimationStyle = ModernLyricAnimationStyle.CINEMATIC,
    modernWordMode: ModernLyricWordMode = ModernLyricWordMode.WORD_BY_WORD,
    modernWordZoomEnabled: Boolean = true,
    modernNeonStyle: ModernLyricNeonStyle = ModernLyricNeonStyle.SMOOTH,
    modernIntensity: Float = 1.0f,
    modernSpeed: Float = 1.0f,
    modernAnimationsEnabled: Boolean = true,
    modernOffsetX: Float = 0f,
    modernOffsetY: Float = 0f,
    modernDragEnabled: Boolean = true,
    modernDoubleTapStyleEnabled: Boolean = true,
    isFullscreen: Boolean? = null,
    onSetFullscreen: ((Boolean) -> Unit)? = null,
    frame: AudioAnalysisFrame = AudioAnalysisFrame(),
    albumColors: Pair<Color?, Color?> = null to null,
    onSelectEngineStyle: (LyricEngineStyle) -> Unit = {},
    onSelectModernAnimationStyle: (ModernLyricAnimationStyle) -> Unit = {},
    onCycleModernAnimationStyle: () -> Unit = {},
    onSelectModernWordMode: (ModernLyricWordMode) -> Unit = {},
    onSetModernWordZoomEnabled: (Boolean) -> Unit = {},
    onSelectModernNeonStyle: (ModernLyricNeonStyle) -> Unit = {},
    onSetModernIntensity: (Float) -> Unit = {},
    onSetModernSpeed: (Float) -> Unit = {},
    onSetModernAnimationsEnabled: (Boolean) -> Unit = {},
    onSetModernPosition: (Float, Float) -> Unit = { _, _ -> },
    onResetModernPosition: () -> Unit = {},
    onSetModernDragEnabled: (Boolean) -> Unit = {},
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
    onSeekTo: (Long) -> Unit = {},
    config: VisualizerConfig = VisualizerConfig(),
    albumBitmap: Bitmap? = null,
    onCycleLyricOnDoubleTap: () -> LyricDoubleTapAdvance = {
        val adv = VisualizerConfig(
            lyricEngineStyle = lyricEngineStyle,
            bigLyricAnimation = bigLyricAnimation,
            modernLyricAnimationStyle = modernAnimationStyle
        ).advanceLyricModeOrStyleOnDoubleTap()
        when (adv.engineStyle) {
            LyricEngineStyle.CLASSIC -> {
                onSelectEngineStyle(LyricEngineStyle.CLASSIC)
                onSelectBigLyricAnimation(adv.bigLyricAnimation)
            }
            LyricEngineStyle.MODERN -> {
                onSelectEngineStyle(LyricEngineStyle.MODERN)
                onSelectModernAnimationStyle(adv.modernLyricAnimationStyle)
            }
            LyricEngineStyle.KINETIC -> {
                onSelectEngineStyle(LyricEngineStyle.KINETIC)
            }
        }
        adv
    },
    modifier: Modifier = Modifier
) {
    val currentCycleLyric by rememberUpdatedState(onCycleLyricOnDoubleTap)
    var localFullscreenLyrics by remember { mutableStateOf(false) }
    val fullscreenLyrics = isFullscreen ?: localFullscreenLyrics
    val setFullscreen: (Boolean) -> Unit = { value ->
        localFullscreenLyrics = value
        onSetFullscreen?.invoke(value)
    }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showCustomizeSheet by remember { mutableStateOf(false) }
    var showModernFullList by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sensorTracker = remember(context) { DepthGravitySensorTracker(context) }
    DisposableEffect(lifecycleOwner, sensorTracker) {
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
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
    LaunchedEffect(sensorTracker) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                val dt = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                lastNs = nowNs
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

    var feedbackBanner by remember { mutableStateOf<String?>(null) }
    var skipFirstFont by remember { mutableStateOf(true) }
    var skipFirstFamily by remember { mutableStateOf(true) }
    var skipFirstEffect by remember { mutableStateOf(true) }
    var skipFirstVisualFx by remember { mutableStateOf(true) }

    var skipFirstEngine by remember { mutableStateOf(true) }
    var skipFirstModernStyle by remember { mutableStateOf(true) }
    var skipFirstModernWordMode by remember { mutableStateOf(true) }
    var skipFirstClassicWordMode by remember { mutableStateOf(true) }
    var skipFirstWordZoomLevel by remember { mutableStateOf(true) }
    var skipFirstCinemaColor by remember { mutableStateOf(true) }

    LaunchedEffect(lyricFontSize) {
        if (skipFirstFont) skipFirstFont = false
        else feedbackBanner = "Font Size: ${lyricFontSize.label}"
    }
    LaunchedEffect(lyricFontFamily) {
        if (skipFirstFamily) skipFirstFamily = false
        else feedbackBanner = "Font: ${lyricFontFamily.label}"
    }
    LaunchedEffect(lyricTransitionEffect) {
        if (skipFirstEffect) skipFirstEffect = false
        else feedbackBanner = "Effect: ${lyricTransitionEffect.label}"
    }
    LaunchedEffect(lyricVisualEffect) {
        if (skipFirstVisualFx) skipFirstVisualFx = false
        else feedbackBanner = "Lyric FX: ${lyricVisualEffect.label}"
    }
    LaunchedEffect(lyricEngineStyle) {
        if (skipFirstEngine) skipFirstEngine = false
        else feedbackBanner = "Engine: ${lyricEngineStyle.label}"
    }
    LaunchedEffect(modernAnimationStyle) {
        if (skipFirstModernStyle) skipFirstModernStyle = false
        else feedbackBanner = "Kinetic: ${modernAnimationStyle.label}"
    }
    LaunchedEffect(modernWordMode) {
        if (skipFirstModernWordMode) skipFirstModernWordMode = false
        else feedbackBanner = "Timing: ${modernWordMode.label}"
    }
    LaunchedEffect(classicWordMode) {
        if (skipFirstClassicWordMode) skipFirstClassicWordMode = false
        else feedbackBanner = "Classic Reveal: ${classicWordMode.label}"
    }
    LaunchedEffect(wordZoomLevel) {
        if (skipFirstWordZoomLevel) skipFirstWordZoomLevel = false
        else feedbackBanner = "Word Zoom: ${wordZoomLevel.label}"
    }
    LaunchedEffect(cinemaColorMode) {
        if (skipFirstCinemaColor) skipFirstCinemaColor = false
        else feedbackBanner = "Kinetic Color: ${cinemaColorMode.label}"
    }
    LaunchedEffect(feedbackBanner) {
        if (feedbackBanner != null) {
            delay(1800)
            feedbackBanner = null
        }
    }

    LaunchedEffect(lyricsState.activeLineIndex) {
        if (lyricsState.activeLineIndex >= 0) {
            runCatching {
                listState.animateScrollToItem((lyricsState.activeLineIndex - 2).coerceAtLeast(0))
            }
        }
    }

    if (fullscreenLyrics) {
        BackHandler { setFullscreen(false) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    when (lyricEngineStyle) {
                        LyricEngineStyle.MODERN -> MaterialTheme.colorScheme.background
                        LyricEngineStyle.KINETIC -> Color(0xFF06070B)
                        LyricEngineStyle.CLASSIC -> Color.Black
                    }
                )
                .then(if (lyricEngineStyle == LyricEngineStyle.CLASSIC) Modifier.padding(24.dp) else Modifier)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            when (lyricEngineStyle) {
                LyricEngineStyle.MODERN -> {
                    ModernKineticLyricsStage(
                        lyricsState = lyricsState,
                        playback = playback,
                        frame = frame,
                        animationStyle = modernAnimationStyle,
                        wordMode = modernWordMode,
                        wordZoomEnabled = modernWordZoomEnabled,
                        wordZoomLevel = wordZoomLevel,
                        wordGapScale = wordGapScale,
                        charPreZoomEnabled = charPreZoomEnabled,
                        neonStyle = modernNeonStyle,
                        intensity = modernIntensity,
                        speed = modernSpeed,
                        animationsEnabled = modernAnimationsEnabled,
                        albumPrimary = albumColors.first,
                        albumSecondary = albumColors.second,
                        isFullscreen = true,
                        offsetXFrac = modernOffsetX,
                        offsetYFrac = modernOffsetY,
                        dragEnabled = modernDragEnabled,
                        onUpdatePosition = onSetModernPosition,
                        doubleTapStyleEnabled = modernDoubleTapStyleEnabled,
                        onDoubleTapLyric = {
                            val adv = currentCycleLyric()
                            feedbackBanner = adv.feedbackLabel
                        },
                        onSeekToLine = onSeekTo,
                        modifier = Modifier
                            .fillMaxSize()
                            .depthTwoFingerTiltGesture(true)
                            .globalLyric3dTiltAndShadow(tiltEnabled = true, castShadows = true, weightTexture = true)
                    )
                }
                LyricEngineStyle.KINETIC -> {
                    CinemaKineticLyricsStage(
                        lyricsState = lyricsState,
                        playback = playback,
                        frame = frame,
                        intensity = cinemaIntensity,
                        speed = cinemaSpeed,
                        scale = cinemaScale,
                        spacing = cinemaSpacing,
                        opacity = cinemaOpacity,
                        colorMode = cinemaColorMode,
                        albumPrimary = albumColors.first,
                        albumSecondary = albumColors.second,
                        albumBitmap = albumBitmap,
                        isFullscreen = true,
                        onSeekToLine = onSeekTo,
                        onDoubleTapLyric = {
                            val adv = currentCycleLyric()
                            feedbackBanner = adv.feedbackLabel
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .depthTwoFingerTiltGesture(true)
                            .globalLyric3dTiltAndShadow(tiltEnabled = true, castShadows = false, weightTexture = false)
                    )
                }
                LyricEngineStyle.CLASSIC -> {
                    LyricsListContent(
                        lyricsState = lyricsState,
                        playback = playback,
                        listState = listState,
                        isFullscreen = true,
                        lyricFontSize = lyricFontSize,
                        lyricFontFamily = lyricFontFamily,
                        lyricTransitionEffect = lyricTransitionEffect,
                        lyricVisualEffect = lyricVisualEffect,
                        classicWordMode = classicWordMode,
                        wordZoomLevel = wordZoomLevel,
                        wordGapScale = wordGapScale,
                        charPreZoomEnabled = charPreZoomEnabled,
                        onCycleFontSize = onCycleFontSize,
                        onCycleTransitionEffect = onCycleTransitionEffect,
                        modifier = Modifier
                            .fillMaxSize()
                            .depthTwoFingerTiltGesture(true)
                            .globalLyric3dTiltAndShadow(tiltEnabled = true, castShadows = true, weightTexture = true)
                    )
                }
            }
            IconButton(
                onClick = { setFullscreen(false) },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(if (lyricEngineStyle != LyricEngineStyle.CLASSIC) 16.dp else 0.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("exit_fullscreen_lyrics_button")
            ) {
                Icon(
                    Icons.Default.FullscreenExit,
                    contentDescription = "Exit fullscreen lyrics",
                    tint = if (lyricEngineStyle == LyricEngineStyle.MODERN) MaterialTheme.colorScheme.onBackground else Color.White
                )
            }
            AnimatedVisibility(
                visible = feedbackBanner != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)
            ) {
                LyricFeedbackPill(feedbackBanner.orEmpty())
            }
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Track & LRCLIB Header
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playback.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${playback.artist} • LRCLIB (metadata minimized)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row {
                        IconButton(
                            onClick = { showSearchDialog = true },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("search_lyrics_button")
                        ) {
                            Icon(Icons.Default.Search, contentDescription = "Search LRCLIB lyrics")
                        }
                        IconButton(
                            onClick = {
                                onRefreshLyrics(
                                    playback.title,
                                    playback.artist,
                                    (playback.durationMs / 1000L).toInt()
                                )
                            },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh lyrics")
                        }
                        IconButton(
                            onClick = { showCustomizeSheet = true },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("lyrics_customize_button")
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = "Lyric overlay & animation settings")
                        }
                        IconButton(
                            onClick = { setFullscreen(true) },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("fullscreen_lyrics_button")
                        ) {
                            Icon(Icons.Default.Fullscreen, contentDescription = "Fullscreen lyrics")
                        }
                    }
                }

                if (playback.durationMs > 0L) {
                    val progress = (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(4.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { onAdjustOffset(-500L) }) { Text("-0.5s") }
                        Text(
                            text = "Sync ${"%+.1f".format(Locale.US, lyricsState.syncOffsetMs / 1000f)}s",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedButton(onClick = { onAdjustOffset(500L) }) { Text("+0.5s") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Auto", style = MaterialTheme.typography.labelLarge)
                        Switch(checked = autoLyricsEnabled, onCheckedChange = onSetAutoLyrics)
                    }
                }

                // Engine mode toggle: Modern Kinetic (default) vs Classic (legacy presets)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LyricEngineStyle.entries.forEach { engine ->
                        val isSelected = lyricEngineStyle == engine
                        Surface(
                            onClick = { onSelectEngineStyle(engine) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("lyric_engine_chip_${engine.name}")
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = when (engine) {
                                        LyricEngineStyle.MODERN -> "Modern Kinetic"
                                        LyricEngineStyle.CLASSIC -> "Classic"
                                        LyricEngineStyle.KINETIC -> "Kinetic"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                when (lyricEngineStyle) {
                    LyricEngineStyle.MODERN -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ModernLyricAnimationStyle.entries.forEach { style ->
                                CompactLyricControlTile(
                                    icon = modernStyleIcon(style),
                                    label = style.label,
                                    selected = modernAnimationStyle == style,
                                    onClick = { onSelectModernAnimationStyle(style) },
                                    modifier = Modifier.weight(1f).testTag("modern_style_quick_${style.name}")
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CompactLyricControlTile(
                                icon = Icons.Default.Subtitles,
                                label = if (modernWordMode == ModernLyricWordMode.WORD_BY_WORD) "Word Focus" else "Line Focus",
                                selected = modernWordMode == ModernLyricWordMode.WORD_BY_WORD,
                                onClick = { onSelectModernWordMode(modernWordMode.next()) },
                                modifier = Modifier.weight(1f).testTag("modern_word_mode_quick")
                            )
                            CompactLyricControlTile(
                                icon = Icons.Default.SlowMotionVideo,
                                label = if (modernAnimationsEnabled) "Motion: On" else "Motion: Off",
                                selected = modernAnimationsEnabled,
                                onClick = {
                                    val next = !modernAnimationsEnabled
                                    onSetModernAnimationsEnabled(next)
                                    feedbackBanner = if (next) "Kinetic motion enabled" else "Kinetic motion off"
                                },
                                modifier = Modifier.weight(1f).testTag("modern_anim_toggle_quick")
                            )
                            CompactLyricControlTile(
                                icon = Icons.AutoMirrored.Filled.List,
                                label = if (showModernFullList) "Stage View" else "All Lines",
                                selected = showModernFullList,
                                onClick = { showModernFullList = !showModernFullList },
                                modifier = Modifier.weight(1f).testTag("modern_view_mode_quick")
                            )
                            CompactLyricControlTile(
                                icon = Icons.Default.Tune,
                                label = "Intensity ${(modernIntensity * 100).toInt()}%",
                                selected = false,
                                onClick = { showCustomizeSheet = true },
                                modifier = Modifier.weight(1f).testTag("modern_tune_quick")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (modernWordMode == ModernLyricWordMode.WORD_BY_WORD) {
                                CompactLyricControlTile(
                                    icon = Icons.Default.CenterFocusStrong,
                                    label = if (modernWordZoomEnabled) "Zoom: On" else "Zoom: Off",
                                    selected = modernWordZoomEnabled,
                                    onClick = {
                                        val next = !modernWordZoomEnabled
                                        onSetModernWordZoomEnabled(next)
                                        feedbackBanner = if (next) "Word Zoom In/Out enabled" else "Word Zoom off"
                                    },
                                    modifier = Modifier.weight(1f).testTag("modern_word_zoom_quick")
                                )
                                CompactLyricControlTile(
                                    icon = Icons.Default.Bolt,
                                    label = modernNeonStyle.label,
                                    selected = modernNeonStyle == ModernLyricNeonStyle.FLICKER,
                                    onClick = {
                                        val next = modernNeonStyle.next()
                                        onSelectModernNeonStyle(next)
                                        feedbackBanner = "Active Word: ${next.label}"
                                    },
                                    modifier = Modifier.weight(1f).testTag("modern_neon_style_quick")
                                )
                            }
                            CompactLyricControlTile(
                                icon = Icons.Default.CenterFocusStrong,
                                label = "Reset Pos",
                                selected = modernOffsetX != 0f || modernOffsetY != 0f,
                                onClick = {
                                    onResetModernPosition()
                                    feedbackBanner = "Lyric position reset to center"
                                },
                                modifier = Modifier.weight(1f).testTag("reset_modern_lyric_position_chip")
                            )
                        }
                    }
                }
                LyricEngineStyle.KINETIC -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            CompactLyricControlTile(
                                icon = Icons.Default.Palette,
                                label = cinemaColorMode.label,
                                selected = cinemaColorMode != KineticLyricColorMode.WHITE,
                                onClick = { onSetCinemaColorMode(cinemaColorMode.next()) },
                                modifier = Modifier.weight(1f).testTag("cinema_color_mode_quick")
                            )
                            CompactLyricControlTile(
                                icon = Icons.Default.FormatSize,
                                label = "Scale ${(cinemaScale * 100).toInt()}%",
                                selected = cinemaScale != 1.0f,
                                onClick = {
                                    val next = when {
                                        cinemaScale < 0.95f -> 1.0f
                                        cinemaScale < 1.20f -> 1.25f
                                        cinemaScale < 1.40f -> 1.45f
                                        else -> 0.85f
                                    }
                                    onSetCinemaScale(next)
                                    feedbackBanner = "Scale: ${(next * 100).toInt()}%"
                                },
                                modifier = Modifier.weight(1f).testTag("cinema_scale_quick")
                            )
                            CompactLyricControlTile(
                                icon = Icons.Default.SpaceBar,
                                label = "Space ${(cinemaSpacing * 100).toInt()}%",
                                selected = cinemaSpacing != 1.0f,
                                onClick = {
                                    val next = when {
                                        cinemaSpacing < 0.95f -> 1.0f
                                        cinemaSpacing < 1.25f -> 1.30f
                                        else -> 0.80f
                                    }
                                    onSetCinemaSpacing(next)
                                    feedbackBanner = "Spacing: ${(next * 100).toInt()}%"
                                },
                                modifier = Modifier.weight(1f).testTag("cinema_spacing_quick")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            CompactLyricControlTile(
                                icon = Icons.Default.MovieFilter,
                                label = if (cinemaMatchVideoMotion) "Video: Sync" else "Video: Off",
                                selected = cinemaMatchVideoMotion,
                                onClick = {
                                    val next = !cinemaMatchVideoMotion
                                    onSetCinemaMatchVideoMotion(next)
                                    feedbackBanner = if (next) "Video motion match on" else "Video motion match off"
                                },
                                modifier = Modifier.weight(1f).testTag("cinema_match_video_quick")
                            )
                            CompactLyricControlTile(
                                icon = Icons.AutoMirrored.Filled.List,
                                label = if (showModernFullList) "Stage View" else "All Lines",
                                selected = showModernFullList,
                                onClick = { showModernFullList = !showModernFullList },
                                modifier = Modifier.weight(1f).testTag("cinema_view_mode_quick")
                            )
                            CompactLyricControlTile(
                                icon = Icons.Default.Tune,
                                label = "Tune ${(cinemaIntensity * 100).toInt()}%",
                                selected = false,
                                onClick = { showCustomizeSheet = true },
                                modifier = Modifier.weight(1f).testTag("cinema_tune_quick")
                            )
                        }
                    }
                }
                LyricEngineStyle.CLASSIC -> {
                    var showFxMenu by remember { mutableStateOf(false) }

                    // Two-row compact grid fitting all Classic lyric controls onscreen without horizontal scroll
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            CompactLyricControlTile(
                                icon = Icons.Default.AutoAwesomeMotion,
                                label = bigLyricAnimation.label,
                                selected = bigLyricAnimation != BigLyricAnimation.SCROLL_UP,
                                onClick = onCycleBigLyricAnimation,
                                modifier = Modifier.weight(1f).testTag("lyric_big_anim_chip")
                            )
                            CompactLyricControlTile(
                                icon = Icons.Default.TextFields,
                                label = lyricFontFamily.label,
                                selected = lyricFontFamily != LyricFontFamily.DEFAULT,
                                onClick = { onSelectFontFamily(lyricFontFamily.next()) },
                                modifier = Modifier.weight(1f).testTag("lyric_font_family_chip")
                            )
                            CompactLyricControlTile(
                                icon = Icons.Default.FormatSize,
                                label = "Font: ${lyricFontSize.label}",
                                selected = lyricFontSize != LyricFontSize.NORMAL,
                                onClick = onCycleFontSize,
                                modifier = Modifier.weight(1f).testTag("lyric_font_size_chip")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            CompactLyricControlTile(
                                icon = Icons.Default.CenterFocusStrong,
                                label = if (classicWordMode == ModernLyricWordMode.WORD_BY_WORD) "Word Focus" else "1-Line",
                                selected = classicWordMode == ModernLyricWordMode.WORD_BY_WORD,
                                onClick = { onSelectClassicWordMode(classicWordMode.next()) },
                                modifier = Modifier.weight(1f).testTag("classic_word_mode_quick")
                            )
                            CompactLyricControlTile(
                                icon = Icons.Default.Animation,
                                label = "Effect: ${lyricTransitionEffect.label}",
                                selected = lyricTransitionEffect != LyricTransitionEffect.NORMAL,
                                onClick = onCycleTransitionEffect,
                                modifier = Modifier.weight(1f).testTag("lyric_effect_chip")
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                CompactLyricControlTile(
                                    icon = visualEffectIcon(lyricVisualEffect),
                                    label = "FX: ${lyricVisualEffect.label}",
                                    selected = lyricVisualEffect != LyricVisualEffect.NONE,
                                    onClick = { showFxMenu = true },
                                    modifier = Modifier.fillMaxWidth().testTag("lyric_visual_effect_chip")
                                )
                                DropdownMenu(
                                    expanded = showFxMenu,
                                    onDismissRequest = { showFxMenu = false }
                                ) {
                                    LyricVisualEffect.entries.forEach { fx ->
                                        DropdownMenuItem(
                                            text = { Text(fx.label) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = visualEffectIcon(fx),
                                                    contentDescription = null,
                                                    tint = if (lyricVisualEffect == fx) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            },
                                            onClick = {
                                                onSelectVisualEffect(fx)
                                                showFxMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                            CompactLyricControlTile(
                                icon = Icons.Default.Palette,
                                label = "${bigLyricColor.label} ${bigLyricTransparencyPercent}%",
                                selected = false,
                                onClick = { showCustomizeSheet = true },
                                modifier = Modifier.weight(1f).testTag("lyric_overlay_menu_chip")
                            )
                            CompactLyricControlTile(
                                icon = Icons.Default.CenterFocusStrong,
                                label = "Reset",
                                selected = hasCustomBigLyricPosition,
                                onClick = {
                                    onResetBigLyricPosition()
                                    feedbackBanner = "Lyric position reset to center"
                                },
                                modifier = Modifier.weight(1f).testTag("reset_lyric_position_chip")
                            )
                        }
                    }
                }
                }
            }
        }

        // Synchronized Lyrics Body
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
                when {
                    lyricEngineStyle == LyricEngineStyle.MODERN && !showModernFullList -> {
                        ModernKineticLyricsStage(
                            lyricsState = lyricsState,
                            playback = playback,
                            frame = frame,
                            animationStyle = modernAnimationStyle,
                            wordMode = modernWordMode,
                            wordZoomEnabled = modernWordZoomEnabled,
                            wordZoomLevel = wordZoomLevel,
                            wordGapScale = wordGapScale,
                            charPreZoomEnabled = charPreZoomEnabled,
                            neonStyle = modernNeonStyle,
                            intensity = modernIntensity,
                            speed = modernSpeed,
                            animationsEnabled = modernAnimationsEnabled,
                            albumPrimary = albumColors.first,
                            albumSecondary = albumColors.second,
                            isFullscreen = false,
                            offsetXFrac = modernOffsetX,
                            offsetYFrac = modernOffsetY,
                            dragEnabled = modernDragEnabled,
                            onUpdatePosition = onSetModernPosition,
                            doubleTapStyleEnabled = modernDoubleTapStyleEnabled,
                            onDoubleTapLyric = {
                                val adv = currentCycleLyric()
                                feedbackBanner = adv.feedbackLabel
                            },
                            onSeekToLine = onSeekTo,
                            modifier = Modifier
                                .fillMaxSize()
                                .depthTwoFingerTiltGesture(true)
                                .globalLyric3dTiltAndShadow(tiltEnabled = true, castShadows = true, weightTexture = true)
                        )
                    }
                    lyricEngineStyle == LyricEngineStyle.KINETIC && !showModernFullList -> {
                        CinemaKineticLyricsStage(
                            lyricsState = lyricsState,
                            playback = playback,
                            frame = frame,
                            intensity = cinemaIntensity,
                            speed = cinemaSpeed,
                            scale = cinemaScale,
                            spacing = cinemaSpacing,
                            opacity = cinemaOpacity,
                            colorMode = cinemaColorMode,
                            albumPrimary = albumColors.first,
                            albumSecondary = albumColors.second,
                            albumBitmap = albumBitmap,
                            isFullscreen = false,
                            onSeekToLine = onSeekTo,
                            onDoubleTapLyric = {
                                val adv = currentCycleLyric()
                                feedbackBanner = adv.feedbackLabel
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .depthTwoFingerTiltGesture(true)
                                .globalLyric3dTiltAndShadow(tiltEnabled = true, castShadows = false, weightTexture = false)
                        )
                    }
                    else -> {
                        LyricsListContent(
                            lyricsState = lyricsState,
                            playback = playback,
                            listState = listState,
                            isFullscreen = false,
                            lyricFontSize = lyricFontSize,
                            lyricFontFamily = lyricFontFamily,
                            lyricTransitionEffect = lyricTransitionEffect,
                            lyricVisualEffect = lyricVisualEffect,
                            classicWordMode = classicWordMode,
                            wordZoomLevel = wordZoomLevel,
                            wordGapScale = wordGapScale,
                            charPreZoomEnabled = charPreZoomEnabled,
                            onCycleFontSize = onCycleFontSize,
                            onCycleTransitionEffect = onCycleTransitionEffect,
                            modifier = Modifier
                                .fillMaxSize()
                                .depthTwoFingerTiltGesture(true)
                                .globalLyric3dTiltAndShadow(tiltEnabled = true, castShadows = true, weightTexture = true)
                        )
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = feedbackBanner != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                ) {
                    LyricFeedbackPill(feedbackBanner.orEmpty())
                }
            }
        }
    }

    if (showSearchDialog) {
        ManualLyricsSearchDialog(
            initialTitle = playback.title,
            initialArtist = playback.artist,
            onDismiss = { showSearchDialog = false },
            onSearch = { title, artist ->
                onRefreshLyrics(title, artist, 0)
                showSearchDialog = false
            }
        )
    }

    if (showCustomizeSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showCustomizeSheet = false },
            sheetState = sheetState
        ) {
            LyricsCustomizationSheet(
                lyricFontSize = lyricFontSize,
                lyricFontFamily = lyricFontFamily,
                bigLyricAnimation = bigLyricAnimation,
                bigLyricColor = bigLyricColor,
                bigLyricTransparencyPercent = bigLyricTransparencyPercent,
                onSelectFontSize = onSelectFontSize,
                onSelectFontFamily = onSelectFontFamily,
                onSelectBigLyricAnimation = onSelectBigLyricAnimation,
                onSelectBigLyricColor = onSelectBigLyricColor,
                onSetBigLyricTransparencyPercent = onSetBigLyricTransparencyPercent,
                lyricVisualEffect = lyricVisualEffect,
                onSelectVisualEffect = onSelectVisualEffect,
                classicWordMode = classicWordMode,
                onSelectClassicWordMode = onSelectClassicWordMode,
                hasCustomBigLyricPosition = hasCustomBigLyricPosition,
                onResetBigLyricPosition = {
                    onResetBigLyricPosition()
                    feedbackBanner = "Lyric position reset to center"
                },
                lyricEngineStyle = lyricEngineStyle,
                modernAnimationStyle = modernAnimationStyle,
                modernWordMode = modernWordMode,
                modernWordZoomEnabled = modernWordZoomEnabled,
                modernNeonStyle = modernNeonStyle,
                modernIntensity = modernIntensity,
                modernSpeed = modernSpeed,
                modernAnimationsEnabled = modernAnimationsEnabled,
                onSelectEngineStyle = onSelectEngineStyle,
                onSelectModernAnimationStyle = onSelectModernAnimationStyle,
                onSelectModernWordMode = onSelectModernWordMode,
                onSetModernWordZoomEnabled = onSetModernWordZoomEnabled,
                onSelectModernNeonStyle = onSelectModernNeonStyle,
                onSetModernIntensity = onSetModernIntensity,
                onSetModernSpeed = onSetModernSpeed,
                onSetModernAnimationsEnabled = onSetModernAnimationsEnabled,
                hasCustomModernLyricPosition = modernOffsetX != 0f || modernOffsetY != 0f,
                onResetModernLyricPosition = {
                    onResetModernPosition()
                    feedbackBanner = "Lyric position reset to center"
                },
                modernDragEnabled = modernDragEnabled,
                onSetModernDragEnabled = onSetModernDragEnabled,
                modernDoubleTapStyleEnabled = modernDoubleTapStyleEnabled,
                onSetModernDoubleTapStyleEnabled = onSetModernDoubleTapStyleEnabled,
                cinemaIntensity = cinemaIntensity,
                cinemaSpeed = cinemaSpeed,
                cinemaScale = cinemaScale,
                cinemaSpacing = cinemaSpacing,
                cinemaOpacity = cinemaOpacity,
                cinemaMatchVideoMotion = cinemaMatchVideoMotion,
                cinemaColorMode = cinemaColorMode,
                onSetCinemaIntensity = onSetCinemaIntensity,
                onSetCinemaSpeed = onSetCinemaSpeed,
                onSetCinemaScale = onSetCinemaScale,
                onSetCinemaSpacing = onSetCinemaSpacing,
                onSetCinemaOpacity = onSetCinemaOpacity,
                onSetCinemaMatchVideoMotion = onSetCinemaMatchVideoMotion,
                onSetCinemaColorMode = onSetCinemaColorMode,
                wordZoomLevel = wordZoomLevel,
                wordGapScale = wordGapScale,
                onSelectWordZoomLevel = onSelectWordZoomLevel,
                onSetWordGapScale = onSetWordGapScale,
                charPreZoomEnabled = charPreZoomEnabled,
                onSetCharPreZoomEnabled = onSetCharPreZoomEnabled,
                onEnterFullscreen = {
                    showCustomizeSheet = false
                    setFullscreen(true)
                },
                visualizerConfig = config,
                frame = frame,
                playback = playback,
                lyricsState = lyricsState,
                albumBitmap = albumBitmap,
                albumColors = albumColors
            )
        }
    }
}

@Composable
private fun CompactLyricControlTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            }
        ),
        modifier = modifier.minimumInteractiveComponentSize()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun modernStyleIcon(style: ModernLyricAnimationStyle) = when (style) {
    ModernLyricAnimationStyle.CINEMATIC -> Icons.Default.MovieFilter
    ModernLyricAnimationStyle.FLOW -> Icons.Default.Waves
    ModernLyricAnimationStyle.PIXELATE -> Icons.Default.GridView
    ModernLyricAnimationStyle.MINIMAL -> Icons.Default.SpaceBar
}

private fun visualEffectIcon(effect: LyricVisualEffect) = when (effect) {
    LyricVisualEffect.NONE -> Icons.Default.AutoAwesome
    LyricVisualEffect.FIRE -> Icons.Default.Whatshot
    LyricVisualEffect.WATER_DROP -> Icons.Default.WaterDrop
    LyricVisualEffect.FROZEN -> Icons.Default.AcUnit
    LyricVisualEffect.SMOKE -> Icons.Default.Cloud
    LyricVisualEffect.MIST -> Icons.Default.BlurOn
}

@Composable
private fun LyricFeedbackPill(text: String) {
    val pillShape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .clip(pillShape)
            .background(Color.Black.copy(alpha = 0.84f), pillShape)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), pillShape)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier
                .padding(horizontal = 14.dp, vertical = 7.dp)
                .testTag("lyrics_feedback_pill")
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LyricsListContent(
    lyricsState: LyricsUiState,
    playback: PlaybackMetadata,
    listState: androidx.compose.foundation.lazy.LazyListState,
    isFullscreen: Boolean,
    lyricFontSize: LyricFontSize,
    lyricFontFamily: LyricFontFamily,
    lyricTransitionEffect: LyricTransitionEffect,
    lyricVisualEffect: LyricVisualEffect,
    classicWordMode: ModernLyricWordMode,
    wordZoomLevel: WordZoomLevel,
    wordGapScale: Float,
    charPreZoomEnabled: Boolean = true,
    onCycleFontSize: () -> Unit,
    onCycleTransitionEffect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clockProvider = rememberSyncedLyricClockMs(playback, lyricsState.syncOffsetMs)
    val interactiveModifier = modifier.combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        role = Role.Button,
        onClickLabel = "Change lyric font size",
        onLongClickLabel = "Change lyric transition effect",
        onClick = onCycleFontSize,
        onLongClick = onCycleTransitionEffect
    ).testTag("lyrics_list_container")

    when {
        lyricsState.isLoading -> {
            Box(modifier = interactiveModifier, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator()
                    Text("Fetching synchronized LRC from LRCLIB...", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        lyricsState.lyrics == null || lyricsState.lyrics.lines.isEmpty() -> {
            Box(modifier = interactiveModifier.padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(
                        Icons.Default.Lyrics,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(42.dp)
                    )
                    if (lyricVisualEffect != LyricVisualEffect.NONE) {
                        Box(
                            modifier = Modifier
                                .wrapContentWidth()
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            LyricTextEffectAura(
                                effect = lyricVisualEffect,
                                lineKey = "sample_${lyricVisualEffect.name}",
                                textBaselineFractionY = 0.62f,
                                compact = true,
                                modifier = Modifier.matchParentSize()
                            )
                            Text(
                                text = "Feel the rhythm glow in the dark",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = lyricFontFamily.toComposeFontFamily(),
                                    fontSize = lyricFontSize.overlaySp.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    Text(
                        text = lyricsState.errorMessage ?: "Start playback or search a track title to load timed lyrics.",
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Tap lyrics to change font size • Hold to change effect",
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    )
                }
            }
        }
        isFullscreen -> {
            // Classic Fullscreen stage: renders full wrapped multi-line lyrics with smooth scrolling when long
            val lines = lyricsState.lyrics.lines
            val activeLine = lines.getOrNull(lyricsState.activeLineIndex)
            val isSynced = lyricsState.lyrics.isSynced
            val composeFont = lyricFontFamily.toComposeFontFamily()

            BoxWithConstraints(
                modifier = interactiveModifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                val density = LocalDensity.current
                val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                val availWidthPx = (widthPx - with(density) { 32.dp.toPx() }).coerceAtLeast(24f)
                val availHeightPx = (heightPx * 0.62f).coerceAtLeast(36f)

                val fittedFullscreenSp = if (classicWordMode == ModernLyricWordMode.WORD_BY_WORD && isSynced) {
                    rememberFittedMultiLineWordFontSp(
                        allLines = lines,
                        maxWidthPx = availWidthPx,
                        maxHeightPx = availHeightPx,
                        targetBaseSp = lyricFontSize.fullscreenActiveSp,
                        fontFamily = composeFont,
                        wordZoomEnabled = true,
                        wordZoomLevel = wordZoomLevel,
                        wordGapScale = wordGapScale,
                        minSp = 14f
                    )
                } else {
                    rememberFittedMultiLineFontSp(
                        allLines = lines,
                        maxWidthPx = availWidthPx,
                        maxHeightPx = availHeightPx,
                        targetBaseSp = lyricFontSize.fullscreenActiveSp,
                        fontFamily = composeFont,
                        fontWeight = FontWeight.ExtraBold,
                        minSp = 13f
                    )
                }

                val primaryTint = MaterialTheme.colorScheme.primary
                AnimatedVisibility(
                    visible = activeLine != null && activeLine.text.isNotBlank(),
                    enter = fadeIn(tween(240, easing = FastOutSlowInEasing)),
                    exit = fadeOut(tween(400, easing = FastOutSlowInEasing))
                ) {
                    var lastActive by remember { mutableStateOf(activeLine) }
                    if (activeLine != null && activeLine.text.isNotBlank()) {
                        lastActive = activeLine
                    }
                    val shownLine = lastActive ?: return@AnimatedVisibility

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 16.dp)
                            .testTag("classic_fullscreen_active_line"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (lyricVisualEffect != LyricVisualEffect.NONE) {
                            LyricTextEffectAura(
                                effect = lyricVisualEffect,
                                lineKey = "${lyricsState.activeLineIndex}_${shownLine.text}",
                                textBaselineFractionY = 0.62f,
                                compact = false,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                        AnimatedContent(
                            targetState = shownLine,
                            contentAlignment = Alignment.Center,
                            transitionSpec = {
                                val exitMs = 110
                                val enterDelay = 115
                                val enterMs = 180
                                val fastFadeExit = fadeOut(tween(exitMs, easing = FastOutSlowInEasing))
                                when (lyricTransitionEffect) {
                                    LyricTransitionEffect.NORMAL -> EnterTransition.None togetherWith ExitTransition.None
                                    LyricTransitionEffect.SCROLL_UP -> {
                                        (slideInVertically(tween(enterMs, delayMillis = enterDelay, easing = FastOutSlowInEasing)) { h -> h / 2 } +
                                            fadeIn(tween(enterMs, delayMillis = enterDelay))) togetherWith fastFadeExit
                                    }
                                    LyricTransitionEffect.SLIDE_RTL -> {
                                        (slideInHorizontally(tween(enterMs, delayMillis = enterDelay, easing = FastOutSlowInEasing)) { w -> w } +
                                            fadeIn(tween(enterMs, delayMillis = enterDelay))) togetherWith fastFadeExit
                                    }
                                    LyricTransitionEffect.FLOW -> {
                                        (slideInVertically(tween(enterMs, delayMillis = enterDelay, easing = FastOutSlowInEasing)) { h -> h / 2 } +
                                            fadeIn(tween(enterMs, delayMillis = enterDelay)) +
                                            scaleIn(initialScale = 0.94f, animationSpec = tween(enterMs, delayMillis = enterDelay))) togetherWith fastFadeExit
                                    }
                                }
                            },
                            label = "classicFullscreenLine"
                        ) { currentLine ->
                            val isRtl = remember(currentLine.text) { containsRtlScript(currentLine.text) }
                            val wordTokens = remember(currentLine, classicWordMode, isSynced) {
                                if (classicWordMode == ModernLyricWordMode.WORD_BY_WORD) {
                                    buildTimedWordsForLine(currentLine, isSynced = isSynced)
                                } else emptyList()
                            }
                            val lineStyle = MaterialTheme.typography.headlineMedium.copy(
                                fontFamily = composeFont,
                                fontSize = fittedFullscreenSp.sp,
                                lineHeight = (fittedFullscreenSp * 1.22f).sp,
                                fontWeight = FontWeight.ExtraBold,
                                textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content
                            )
                            CompositionLocalProvider(
                                LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                            ) {
                                if (wordTokens.isNotEmpty()) {
                                    FourWordZoomLine(
                                        words = wordTokens,
                                        fullText = currentLine.text,
                                        clockProvider = clockProvider,
                                        wordZoomEnabled = true,
                                        neonStyle = ModernLyricNeonStyle.SMOOTH,
                                        intensity = 1.0f,
                                        speed = 1.0f,
                                        animationsEnabled = true,
                                        fontSp = fittedFullscreenSp,
                                        fontFamily = composeFont,
                                        activeColor = primaryTint,
                                        inactiveColor = Color.White.copy(alpha = 0.55f),
                                        useNeonGradientBrush = false,
                                        shadowColor = Color.Black.copy(alpha = 0.72f),
                                        wordZoomLevel = wordZoomLevel,
                                        wordGapScale = wordGapScale,
                                        charPreZoomEnabled = charPreZoomEnabled,
                                        maxViewportWidthPx = availWidthPx,
                                        maxViewportHeightPx = availHeightPx,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else if (isSynced && charPreZoomEnabled && currentLine.text.isNotBlank()) {
                                    LineByLinePreZoomText(
                                        line = currentLine,
                                        clockProvider = clockProvider,
                                        style = lineStyle,
                                        isSynced = true,
                                        charPreZoomEnabled = true,
                                        animationsEnabled = true,
                                        textColorOverride = primaryTint,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    Text(
                                        text = currentLine.text,
                                        style = lineStyle,
                                        color = primaryTint,
                                        textAlign = TextAlign.Center,
                                        maxLines = 8,
                                        softWrap = true,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        else -> {
            val lines = lyricsState.lyrics.lines
            val isSynced = lyricsState.lyrics.isSynced
            val trackHasRtl = remember(lines) { lines.any { containsRtlScript(it.text) } }
            val composeFont = lyricFontFamily.toComposeFontFamily()
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                val rowPadPx = with(density) { 128.dp.toPx() }
                val availListWidthPx = (widthPx - rowPadPx).coerceAtLeast(24f)
                val availListHeightPx = (heightPx * 0.42f).coerceAtLeast(36f)
                val fittedListActiveSp = if (classicWordMode == ModernLyricWordMode.WORD_BY_WORD && isSynced) {
                    rememberFittedMultiLineWordFontSp(
                        allLines = lines,
                        maxWidthPx = availListWidthPx,
                        maxHeightPx = availListHeightPx,
                        targetBaseSp = lyricFontSize.listActiveSp,
                        fontFamily = composeFont,
                        wordZoomEnabled = true,
                        wordZoomLevel = wordZoomLevel,
                        wordGapScale = wordGapScale,
                        minSp = 12f
                    )
                } else {
                    rememberFittedMultiLineFontSp(
                        allLines = lines,
                        maxWidthPx = availListWidthPx,
                        maxHeightPx = availListHeightPx,
                        targetBaseSp = lyricFontSize.listActiveSp,
                        fontFamily = composeFont,
                        fontWeight = FontWeight.Bold,
                        minSp = 12f
                    )
                }

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = interactiveModifier
                ) {
                    itemsIndexed(lines) { index, line ->
                        val isActive = index == lyricsState.activeLineIndex
                        val mm = (line.timeMs / 60_000L)
                        val ss = (line.timeMs % 60_000L) / 1000L
                        val lineIsRtl = remember(line.text, trackHasRtl) {
                            containsRtlScript(line.text) || (trackHasRtl && line.text.isBlank())
                        }

                        val targetColor = when {
                            isActive -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        }
                        val targetAlpha = when {
                            isActive -> 1f
                            else -> 0.75f
                        }
                        val animatedColor by animateColorAsState(
                            targetValue = targetColor,
                            animationSpec = when (lyricTransitionEffect) {
                                LyricTransitionEffect.NORMAL -> tween(0)
                                LyricTransitionEffect.SCROLL_UP -> tween(380)
                                LyricTransitionEffect.SLIDE_RTL -> tween(280)
                                LyricTransitionEffect.FLOW -> spring(stiffness = Spring.StiffnessMediumLow)
                            },
                            label = "lyricColor"
                        )
                        val animatedAlpha by animateFloatAsState(
                            targetValue = targetAlpha,
                            animationSpec = when (lyricTransitionEffect) {
                                LyricTransitionEffect.NORMAL -> tween(0)
                                LyricTransitionEffect.SCROLL_UP -> tween(380)
                                LyricTransitionEffect.SLIDE_RTL -> tween(280)
                                LyricTransitionEffect.FLOW -> spring(stiffness = Spring.StiffnessMediumLow)
                            },
                            label = "lyricAlpha"
                        )

                        val offsetX = remember(index) { Animatable(0f) }
                        val offsetY = remember(index) { Animatable(0f) }
                        LaunchedEffect(isActive, lyricTransitionEffect) {
                            if (isActive) {
                                when (lyricTransitionEffect) {
                                    LyricTransitionEffect.NORMAL -> {
                                        offsetX.snapTo(0f)
                                        offsetY.snapTo(0f)
                                    }
                                    LyricTransitionEffect.SCROLL_UP -> {
                                        offsetX.snapTo(0f)
                                        offsetY.snapTo(32f)
                                        offsetY.animateTo(0f, animationSpec = tween(360))
                                    }
                                    LyricTransitionEffect.SLIDE_RTL -> {
                                        offsetY.snapTo(0f)
                                        offsetX.snapTo(140f)
                                        offsetX.animateTo(0f, animationSpec = tween(340))
                                    }
                                    LyricTransitionEffect.FLOW -> {
                                        offsetX.snapTo(0f)
                                        offsetY.snapTo(26f)
                                        offsetY.animateTo(
                                            0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.75f,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        )
                                    }
                                }
                            } else {
                                offsetX.snapTo(0f)
                                offsetY.snapTo(0f)
                            }
                        }

                        val targetScale = if (isActive && lyricTransitionEffect == LyricTransitionEffect.FLOW) 1.04f else 1f
                        val animatedScale by animateFloatAsState(
                            targetValue = targetScale,
                            animationSpec = spring(
                                dampingRatio = 0.78f,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "lyricScale"
                        )

                        val fontSp = if (isActive) fittedListActiveSp else lyricFontSize.listInactiveSp.coerceAtMost(fittedListActiveSp)

                        CompositionLocalProvider(
                            LocalLayoutDirection provides if (lineIsRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clipToBounds()
                                    .combinedClickable(
                                        onClick = onCycleFontSize,
                                        onLongClick = onCycleTransitionEffect
                                    )
                                    .padding(vertical = 2.dp)
                                    .graphicsLayer {
                                        translationX = offsetX.value
                                        translationY = offsetY.value
                                        scaleX = animatedScale
                                        scaleY = animatedScale
                                        alpha = animatedAlpha
                                        transformOrigin = TransformOrigin(
                                            pivotFractionX = 0.5f,
                                            pivotFractionY = 0.5f
                                        )
                                    }
                                    .testTag("lyric_line_$index")
                            ) {
                                Text(
                                    text = "%02d:%02d".format(Locale.US, mm, ss),
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = if (isActive) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.align(Alignment.CenterStart)
                                )
                                val isPrevDeparting = index == lyricsState.activeLineIndex - 1
                                Box(
                                    modifier = Modifier
                                        .wrapContentWidth()
                                        .padding(
                                            horizontal = if ((isActive || isPrevDeparting) && lyricVisualEffect != LyricVisualEffect.NONE) 14.dp else 0.dp,
                                            vertical = if (isActive && lyricVisualEffect != LyricVisualEffect.NONE) 12.dp else 2.dp
                                        )
                                        .align(Alignment.Center),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isActive && lyricVisualEffect != LyricVisualEffect.NONE) {
                                        LyricTextEffectAura(
                                            effect = lyricVisualEffect,
                                            lineKey = "${index}_${line.text}",
                                            textBaselineFractionY = 0.62f,
                                            compact = true,
                                            modifier = Modifier.matchParentSize()
                                        )
                                    } else if (isPrevDeparting) {
                                        LyricDepartingTrailAura(
                                            effect = lyricVisualEffect,
                                            triggerKey = "${lyricsState.activeLineIndex}_${line.text}",
                                            modifier = Modifier.matchParentSize()
                                        )
                                    }

                                    val rowTextStyle = MaterialTheme.typography.titleLarge.copy(
                                        fontFamily = composeFont,
                                        fontSize = fontSp.sp,
                                        lineHeight = (fontSp * 1.24f).sp,
                                        fontWeight = FontWeight.Bold,
                                        textDirection = if (lineIsRtl) TextDirection.Rtl else TextDirection.Content
                                    )

                                    val rowWordTokens = remember(line, isActive, classicWordMode, isSynced) {
                                        if (isActive && classicWordMode == ModernLyricWordMode.WORD_BY_WORD) {
                                            buildTimedWordsForLine(line, isSynced = isSynced)
                                        } else emptyList()
                                    }

                                    if (rowWordTokens.isNotEmpty()) {
                                        FourWordZoomLine(
                                            words = rowWordTokens,
                                            fullText = line.text,
                                            clockProvider = clockProvider,
                                            wordZoomEnabled = true,
                                            neonStyle = ModernLyricNeonStyle.SMOOTH,
                                            intensity = 1.0f,
                                            speed = 1.0f,
                                            animationsEnabled = true,
                                            fontSp = fontSp,
                                            fontFamily = composeFont,
                                            activeColor = animatedColor,
                                            inactiveColor = animatedColor.copy(alpha = 0.55f),
                                            useNeonGradientBrush = false,
                                            shadowColor = Color.Black.copy(alpha = 0.55f),
                                            wordZoomLevel = wordZoomLevel,
                                            wordGapScale = wordGapScale,
                                            charPreZoomEnabled = charPreZoomEnabled,
                                            maxViewportWidthPx = availListWidthPx,
                                            maxViewportHeightPx = availListHeightPx,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 44.dp)
                                        )
                                    } else {
                                        if (isActive && lyricVisualEffect != LyricVisualEffect.NONE) {
                                            val activeFxAppearance = resolveLyricEffectAppearance(
                                                effect = lyricVisualEffect,
                                                baseTextColor = animatedColor,
                                                baseShadowColor = Color.Black.copy(alpha = 0.65f),
                                                isAutoColor = true
                                            )
                                            LyricCastShadowText(
                                                text = line.text,
                                                style = rowTextStyle,
                                                effect = lyricVisualEffect,
                                                appearance = activeFxAppearance,
                                                maxLines = 6,
                                                modifier = Modifier.padding(horizontal = 44.dp)
                                            )
                                        }

                                        if (isActive && isSynced && charPreZoomEnabled && line.text.isNotBlank()) {
                                            LineByLinePreZoomText(
                                                line = line,
                                                clockProvider = clockProvider,
                                                style = rowTextStyle,
                                                isSynced = true,
                                                charPreZoomEnabled = true,
                                                animationsEnabled = true,
                                                textColorOverride = animatedColor,
                                                modifier = Modifier.padding(horizontal = 44.dp)
                                            )
                                        } else {
                                            Text(
                                                text = line.text,
                                                style = rowTextStyle,
                                                textAlign = TextAlign.Center,
                                                color = animatedColor,
                                                maxLines = 6,
                                                softWrap = true,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 44.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualLyricsSearchDialog(
    initialTitle: String,
    initialArtist: String,
    onDismiss: () -> Unit,
    onSearch: (String, String) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var artist by remember { mutableStateOf(initialArtist) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search LRCLIB Lyrics") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Song title") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artist name") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(onClick = { if (title.isNotBlank()) onSearch(title, artist) }) { Text("Fetch LRC") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
