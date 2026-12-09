package com.example.ui.lyrics

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.zIndex
import com.example.data.remote.LrcParser
import com.example.model.AudioAnalysisFrame
import com.example.model.LyricLine
import com.example.model.LyricWord
import com.example.model.LyricsUiState
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.PlaybackMetadata
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val NeonWhite = Color(0xFFF8FAFF)
private val NeonCyan = Color(0xFF38F2FF)
private val NeonViolet = Color(0xFFA76BFF)
private val NeonMagenta = Color(0xFFFF4DA6)

private val CinematicEase = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
private val CinematicExitEase = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

@Immutable
data class KineticLineTarget(
    val index: Int,
    val line: LyricLine,
    val isSynced: Boolean
)

@Stable
class KineticAudioEnvelope {
    var bassSmooth by mutableFloatStateOf(0f)
    var energySmooth by mutableFloatStateOf(0f)
    var beatPulse by mutableFloatStateOf(0f)
    var ambientPhase by mutableFloatStateOf(0f)
    var neonFlickerGain by mutableFloatStateOf(1f)
}

@Composable
fun rememberKineticAudioEnvelope(
    frame: AudioAnalysisFrame,
    isPlaying: Boolean,
    animationsEnabled: Boolean
): KineticAudioEnvelope {
    val envelope = remember { KineticAudioEnvelope() }
    val latestFrame by rememberUpdatedState(frame)
    val playingState by rememberUpdatedState(isPlaying)
    val enabledState by rememberUpdatedState(animationsEnabled)

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        var lastBeatTrigger = 0f
        while (isActive) {
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = nanos
                if (!enabledState) {
                    envelope.bassSmooth = 0f
                    envelope.energySmooth = 0f
                    envelope.beatPulse = 0f
                    return@withFrameNanos
                }
                val f = latestFrame
                val targetBass = if (playingState || f.bass > 0.04f) f.bass.coerceIn(0f, 1f) else 0f
                val targetRms = if (playingState || f.rms > 0.03f) f.rms.coerceIn(0f, 1f) else 0f

                val attackAlpha = (dt * 14f).coerceIn(0.08f, 0.55f)
                val decayAlpha = (dt * 5.5f).coerceIn(0.04f, 0.30f)

                envelope.bassSmooth += (targetBass - envelope.bassSmooth) *
                    if (targetBass > envelope.bassSmooth) attackAlpha else decayAlpha
                envelope.energySmooth += (targetRms - envelope.energySmooth) *
                    if (targetRms > envelope.energySmooth) attackAlpha else decayAlpha

                val rawBeat = f.beatIntensity.coerceIn(0f, 1f)
                if (rawBeat > 0.56f && rawBeat > lastBeatTrigger + 0.08f) {
                    envelope.beatPulse = max(envelope.beatPulse, rawBeat)
                }
                lastBeatTrigger = rawBeat
                envelope.beatPulse = (envelope.beatPulse - dt * 3.8f).coerceAtLeast(0f)
                envelope.ambientPhase = (envelope.ambientPhase + dt * (0.22f + envelope.energySmooth * 0.28f)) % 1000f

                val sec = nanos / 1_000_000_000.0
                val hum = 0.90f + 0.10f * sin(sec * 29.0).toFloat()
                val ripple = sin(sec * 67.0).toFloat() * sin(sec * 19.3).toFloat()
                val burstGate = sin(sec * 5.8).toFloat()
                val dip = if (burstGate > 0.68f && ripple > 0.18f) 0.42f else 1.0f
                val surge = if (burstGate < -0.74f && ripple < -0.15f) 1.22f else 1.0f
                envelope.neonFlickerGain = (hum * dip * surge).coerceIn(0.38f, 1.24f)
            }
        }
    }
    return envelope
}

/**
 * Tracks real playback timestamps smoothly at display refresh rate between 250ms session polls.
 * Snaps immediately on seeking and freezes cleanly on pause or lifecycle backgrounding.
 */
@Composable
fun rememberSyncedLyricClockMs(
    playback: PlaybackMetadata,
    syncOffsetMs: Long
): () -> Long {
    val clockState = remember { mutableLongStateOf((playback.positionMs + syncOffsetMs).coerceAtLeast(0L)) }
    val latestPos by rememberUpdatedState(playback.positionMs)
    val latestPlaying by rememberUpdatedState(playback.isPlaying)
    val latestOffset by rememberUpdatedState(syncOffsetMs)

    LaunchedEffect(playback.positionMs, playback.isPlaying, syncOffsetMs) {
        val anchorPos = (latestPos + latestOffset).coerceAtLeast(0L)
        clockState.longValue = anchorPos
        if (!latestPlaying) return@LaunchedEffect

        var startNanos = 0L
        while (isActive && latestPlaying) {
            withFrameNanos { nanos ->
                if (startNanos == 0L) startNanos = nanos
                val elapsedMs = ((nanos - startNanos) / 1_000_000L).coerceIn(0L, 340L)
                clockState.longValue = (anchorPos + elapsedMs).coerceAtLeast(0L)
            }
        }
    }

    return { clockState.longValue }
}

/**
 * Computes word-level timing slots strictly from synced timestamps.
 * Never fabricates timing for unsynced plain lyrics.
 */
fun buildTimedWordsForLine(line: LyricLine, isSynced: Boolean): List<LyricWord> {
    if (!isSynced || line.text.isBlank()) return emptyList()
    if (line.words.isNotEmpty()) return line.words

    val tokens = line.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return emptyList()

    val startMs = line.timeMs
    val lineEndMs = (line.endTimeMs ?: (startMs + 4200L)).coerceAtLeast(startMs + 600L)
    val totalSpanMs = (lineEndMs - startMs).coerceAtLeast(500L)
    // Complete progressive reveal by ~86% of the line window so the final word shines before exit.
    val revealSpanMs = (totalSpanMs * 0.86f).toLong().coerceAtLeast(350L)

    val weights = tokens.map { token ->
        val punctBonus = if (token.endsWith(",") || token.endsWith(".") || token.endsWith("!") || token.endsWith("?")) 2.2f else 0f
        token.length.coerceIn(2, 10).toFloat() + punctBonus
    }
    val totalWeight = weights.sum().coerceAtLeast(1f)

    var cursorMs = startMs
    return tokens.mapIndexed { idx, token ->
        val frac = weights[idx] / totalWeight
        val wordDurMs = max(130L, (revealSpanMs * frac).toLong())
        val wordStart = cursorMs
        val wordEnd = if (idx == tokens.lastIndex) {
            lineEndMs
        } else {
            min(lineEndMs, wordStart + wordDurMs)
        }
        cursorMs = wordEnd
        LyricWord(
            timeMs = wordStart,
            endTimeMs = max(wordStart + 140L, wordEnd),
            text = token,
            isEmphasized = LrcParser.isDramaticWord(token)
        )
    }
}

@Composable
fun ModernKineticLyricsStage(
    lyricsState: LyricsUiState,
    playback: PlaybackMetadata,
    frame: AudioAnalysisFrame,
    animationStyle: ModernLyricAnimationStyle,
    wordMode: ModernLyricWordMode,
    intensity: Float,
    speed: Float,
    animationsEnabled: Boolean,
    albumPrimary: Color?,
    albumSecondary: Color?,
    isFullscreen: Boolean,
    modifier: Modifier = Modifier,
    wordZoomEnabled: Boolean = true,
    neonStyle: ModernLyricNeonStyle = ModernLyricNeonStyle.SMOOTH,
    offsetXFrac: Float = 0f,
    offsetYFrac: Float = 0f,
    dragEnabled: Boolean = true,
    onUpdatePosition: ((Float, Float) -> Unit)? = null,
    doubleTapStyleEnabled: Boolean = true,
    onDoubleTapLyric: (() -> Unit)? = null,
    onSeekToLine: ((Long) -> Unit)? = null
) {
    val envelope = rememberKineticAudioEnvelope(frame, playback.isPlaying, animationsEnabled)
    val clockProvider = rememberSyncedLyricClockMs(playback, lyricsState.syncOffsetMs)

    val lines = lyricsState.lyrics?.lines.orEmpty()
    val isSynced = lyricsState.lyrics?.isSynced == true
    val activeIdx = lyricsState.activeLineIndex
    val activeLine = lines.getOrNull(activeIdx)
    val prevLine = if (activeIdx > 0) lines.getOrNull(activeIdx - 1) else null
    val nextLine1 = if (activeIdx >= 0) lines.getOrNull(activeIdx + 1) else lines.firstOrNull()
    val nextLine2 = if (activeIdx >= 0) lines.getOrNull(activeIdx + 2) else lines.getOrNull(1)

    var dragFracX by remember { mutableFloatStateOf(offsetXFrac.coerceIn(-0.42f, 0.42f)) }
    var dragFracY by remember { mutableFloatStateOf(offsetYFrac.coerceIn(-0.42f, 0.42f)) }
    LaunchedEffect(offsetXFrac, offsetYFrac) {
        dragFracX = offsetXFrac.coerceIn(-0.42f, 0.42f)
        dragFracY = offsetYFrac.coerceIn(-0.42f, 0.42f)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("modern_kinetic_lyrics_stage")
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val compactHeight = maxHeight < 340.dp
        val focalSp = when {
            isFullscreen && maxWidth > 620.dp -> 34f
            isFullscreen -> 28f
            compactHeight -> 22f
            else -> 26f
        }
        val contextSp = (focalSp * 0.62f).coerceIn(13f, 20f)

        val currentOnDoubleTap by rememberUpdatedState(onDoubleTapLyric)
        val currentOnUpdatePosition by rememberUpdatedState(onUpdatePosition)

        when {
            lyricsState.isLoading -> {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(color = NeonCyan)
                    Text(
                        text = "Syncing kinetic typography...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NeonWhite.copy(alpha = 0.78f)
                    )
                }
            }
            lines.isEmpty() -> {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "KINETIC STAGE READY",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCyan.copy(alpha = 0.85f)
                    )
                    Text(
                        text = lyricsState.errorMessage ?: "Play a track or search lyrics to launch timed typography.",
                        style = MaterialTheme.typography.titleMedium,
                        color = NeonWhite.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center
                    )
                }
            }
            else -> {
                val dragModifier = if (dragEnabled) {
                    Modifier.pointerInput(widthPx, heightPx, dragEnabled) {
                        detectDragGestures(
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragFracX = (dragFracX + dragAmount.x / widthPx).coerceIn(-0.42f, 0.42f)
                                dragFracY = (dragFracY + dragAmount.y / heightPx).coerceIn(-0.42f, 0.42f)
                            },
                            onDragEnd = {
                                currentOnUpdatePosition?.invoke(dragFracX, dragFracY)
                            },
                            onDragCancel = {
                                currentOnUpdatePosition?.invoke(dragFracX, dragFracY)
                            }
                        )
                    }
                } else Modifier

                val tapModifier = if (doubleTapStyleEnabled && onDoubleTapLyric != null) {
                    Modifier.pointerInput(doubleTapStyleEnabled) {
                        detectTapGestures(
                            onDoubleTap = { currentOnDoubleTap?.invoke() }
                        )
                    }
                } else Modifier

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = if (isFullscreen) 32.dp else 22.dp, vertical = 20.dp)
                        .graphicsLayer {
                            translationX = dragFracX * widthPx
                            translationY = dragFracY * heightPx
                        }
                        .then(dragModifier)
                        .then(tapModifier)
                        .testTag("modern_kinetic_lyrics_content"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    // Previous receding context line
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (compactHeight) 34.dp else 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = prevLine != null,
                            enter = fadeIn(tween(340)),
                            exit = fadeOut(tween(280))
                        ) {
                            prevLine?.let { pLine ->
                                KineticContextLine(
                                    text = pLine.text,
                                    fontSp = contextSp,
                                    alpha = 0.34f,
                                    blurPx = if (animationsEnabled) 2.2f else 0f,
                                    onClick = if (isSynced && onSeekToLine != null) {
                                        { onSeekToLine(pLine.timeMs) }
                                    } else null
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(if (compactHeight) 10.dp else 18.dp))

                    // Focal Kinetic Lyric Centerpiece
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .widthIn(max = 760.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        KineticAnimatedLineHost(
                            target = activeLine?.let { KineticLineTarget(activeIdx, it, isSynced) },
                            clockProvider = clockProvider,
                            envelope = envelope,
                            animationStyle = animationStyle,
                            wordMode = wordMode,
                            wordZoomEnabled = wordZoomEnabled,
                            neonStyle = neonStyle,
                            intensity = intensity,
                            speed = speed,
                            animationsEnabled = animationsEnabled,
                            fontSp = focalSp,
                            maxLines = 4,
                            testTagName = "modern_kinetic_active_line"
                        )
                    }

                    Spacer(Modifier.height(if (compactHeight) 10.dp else 18.dp))

                    // Upcoming context lines
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (compactHeight) 32.dp else 42.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            nextLine1?.let { n1 ->
                                KineticContextLine(
                                    text = n1.text,
                                    fontSp = contextSp,
                                    alpha = 0.38f,
                                    blurPx = if (animationsEnabled) 1.5f else 0f,
                                    onClick = if (isSynced && onSeekToLine != null) {
                                        { onSeekToLine(n1.timeMs) }
                                    } else null
                                )
                            }
                        }
                        if (!compactHeight && nextLine2 != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                KineticContextLine(
                                    text = nextLine2.text,
                                    fontSp = (contextSp * 0.9f),
                                    alpha = 0.20f,
                                    blurPx = if (animationsEnabled) 3.0f else 0f,
                                    onClick = if (isSynced && onSeekToLine != null) {
                                        { onSeekToLine(nextLine2.timeMs) }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reusable stage overlay for Car Dashboard & Visualizer screens when Modern mode is active.
 * Background-free transparent typography supporting drag-and-drop positioning and double-tap style switching.
 */
@Composable
fun ModernKineticLyricsOverlay(
    lyricsState: LyricsUiState,
    playback: PlaybackMetadata,
    frame: AudioAnalysisFrame,
    animationStyle: ModernLyricAnimationStyle,
    wordMode: ModernLyricWordMode,
    intensity: Float,
    speed: Float,
    animationsEnabled: Boolean,
    albumPrimary: Color?,
    albumSecondary: Color?,
    compact: Boolean,
    modifier: Modifier = Modifier,
    wordZoomEnabled: Boolean = true,
    neonStyle: ModernLyricNeonStyle = ModernLyricNeonStyle.SMOOTH,
    offsetXFrac: Float = 0f,
    offsetYFrac: Float = 0f,
    dragEnabled: Boolean = true,
    onUpdatePosition: ((Float, Float) -> Unit)? = null,
    doubleTapStyleEnabled: Boolean = true,
    onDoubleTapLyric: (() -> Unit)? = null
) {
    val envelope = rememberKineticAudioEnvelope(frame, playback.isPlaying, animationsEnabled)
    val clockProvider = rememberSyncedLyricClockMs(playback, lyricsState.syncOffsetMs)

    val lines = lyricsState.lyrics?.lines.orEmpty()
    val isSynced = lyricsState.lyrics?.isSynced == true
    val activeIdx = lyricsState.activeLineIndex
    val activeLine = lines.getOrNull(activeIdx)
    val prevLine = if (activeIdx > 0) lines.getOrNull(activeIdx - 1) else null
    val nextLine = if (activeIdx >= 0) lines.getOrNull(activeIdx + 1) else null

    var dragFracX by remember { mutableFloatStateOf(offsetXFrac.coerceIn(-0.42f, 0.42f)) }
    var dragFracY by remember { mutableFloatStateOf(offsetYFrac.coerceIn(-0.42f, 0.42f)) }
    LaunchedEffect(offsetXFrac, offsetYFrac) {
        dragFracX = offsetXFrac.coerceIn(-0.42f, 0.42f)
        dragFracY = offsetYFrac.coerceIn(-0.42f, 0.42f)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("modern_kinetic_lyrics_overlay"),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(with(density) { 120.dp.toPx() })

        val focalSp = if (compact) {
            (maxWidth.value * 0.052f).coerceIn(17f, 24f)
        } else {
            (min(maxWidth.value, maxHeight.value) * 0.072f).coerceIn(22f, 36f)
        }
        val contextSp = (focalSp * 0.62f).coerceIn(12f, 18f)

        val currentOnDoubleTap by rememberUpdatedState(onDoubleTapLyric)
        val currentOnUpdatePosition by rememberUpdatedState(onUpdatePosition)

        val dragModifier = if (dragEnabled) {
            Modifier.pointerInput(widthPx, heightPx, dragEnabled) {
                detectDragGestures(
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragFracX = (dragFracX + dragAmount.x / widthPx).coerceIn(-0.42f, 0.42f)
                        dragFracY = (dragFracY + dragAmount.y / heightPx).coerceIn(-0.42f, 0.42f)
                    },
                    onDragEnd = {
                        currentOnUpdatePosition?.invoke(dragFracX, dragFracY)
                    },
                    onDragCancel = {
                        currentOnUpdatePosition?.invoke(dragFracX, dragFracY)
                    }
                )
            }
        } else Modifier

        val tapModifier = if (doubleTapStyleEnabled && onDoubleTapLyric != null) {
            Modifier.pointerInput(doubleTapStyleEnabled) {
                detectTapGestures(
                    onDoubleTap = { currentOnDoubleTap?.invoke() }
                )
            }
        } else Modifier

        AnimatedVisibility(
            visible = activeLine != null,
            enter = fadeIn(tween(260, easing = CinematicEase)),
            exit = fadeOut(tween(420, easing = CinematicExitEase))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationX = dragFracX * widthPx
                        translationY = dragFracY * heightPx
                    }
                    .then(dragModifier)
                    .then(tapModifier)
                    .padding(horizontal = 18.dp, vertical = if (compact) 8.dp else 16.dp)
                    .testTag("modern_kinetic_lyric_interactive_container"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 10.dp)
            ) {
                if (!compact && prevLine != null) {
                    KineticContextLine(
                        text = prevLine.text,
                        fontSp = contextSp,
                        alpha = 0.42f,
                        blurPx = if (animationsEnabled) 1.5f else 0f
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            if (animationsEnabled) {
                                val glowScale = 1f + envelope.energySmooth * 0.015f * intensity
                                scaleX = glowScale
                                scaleY = glowScale
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    KineticAnimatedLineHost(
                        target = activeLine?.let { KineticLineTarget(activeIdx, it, isSynced) },
                        clockProvider = clockProvider,
                        envelope = envelope,
                        animationStyle = animationStyle,
                        wordMode = wordMode,
                        wordZoomEnabled = wordZoomEnabled,
                        neonStyle = neonStyle,
                        intensity = intensity,
                        speed = speed,
                        animationsEnabled = animationsEnabled,
                        fontSp = focalSp,
                        maxLines = if (compact) 2 else 3,
                        testTagName = "modern_kinetic_overlay_active_line"
                    )
                }

                if (!compact && nextLine != null) {
                    KineticContextLine(
                        text = nextLine.text,
                        fontSp = contextSp,
                        alpha = 0.44f,
                        blurPx = if (animationsEnabled) 1.2f else 0f
                    )
                }
            }
        }
    }
}

@Composable
private fun KineticAnimatedLineHost(
    target: KineticLineTarget?,
    clockProvider: () -> Long,
    envelope: KineticAudioEnvelope,
    animationStyle: ModernLyricAnimationStyle,
    wordMode: ModernLyricWordMode,
    wordZoomEnabled: Boolean,
    neonStyle: ModernLyricNeonStyle,
    intensity: Float,
    speed: Float,
    animationsEnabled: Boolean,
    fontSp: Float,
    maxLines: Int,
    testTagName: String
) {
    val effectiveSpeed = speed.coerceIn(0.5f, 1.8f)
    val effectiveIntensity = intensity.coerceIn(0.2f, 1.5f)
    val inDurationMs = (540f / effectiveSpeed).toInt().coerceIn(220, 1100)
    val outDurationMs = (420f / effectiveSpeed).toInt().coerceIn(180, 900)

    AnimatedContent(
        targetState = target,
        contentAlignment = Alignment.Center,
        transitionSpec = {
            if (!animationsEnabled) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                val enter = fadeIn(
                    animationSpec = tween(durationMillis = inDurationMs, easing = CinematicEase)
                )
                val exit = fadeOut(
                    animationSpec = tween(durationMillis = outDurationMs, easing = CinematicExitEase)
                )
                enter togetherWith exit
            }
        },
        label = "kineticLyricTransition"
    ) { lineTarget ->
        if (lineTarget == null) {
            Spacer(modifier = Modifier.height(8.dp))
            return@AnimatedContent
        }

        val animProgress = remember(lineTarget.index, lineTarget.line.text, animationStyle) {
            Animatable(if (animationsEnabled) 0f else 1f)
        }
        val exitProgress = remember(lineTarget.index, lineTarget.line.text) {
            Animatable(0f)
        }

        LaunchedEffect(transition.targetState, animationsEnabled, animationStyle, effectiveSpeed) {
            if (!animationsEnabled) {
                animProgress.snapTo(1f)
                exitProgress.snapTo(if (transition.targetState == EnterExitState.PostExit) 1f else 0f)
                return@LaunchedEffect
            }
            when (transition.targetState) {
                EnterExitState.Visible -> {
                    exitProgress.snapTo(0f)
                    when (animationStyle) {
                        ModernLyricAnimationStyle.CINEMATIC -> animProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(
                                dampingRatio = 0.84f,
                                stiffness = (210f * effectiveSpeed).coerceIn(100f, 500f)
                            )
                        )
                        ModernLyricAnimationStyle.FLOW -> animProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = inDurationMs, easing = CinematicEase)
                        )
                        ModernLyricAnimationStyle.PULSE -> animProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(
                                dampingRatio = 0.72f,
                                stiffness = (320f * effectiveSpeed).coerceIn(140f, 650f)
                            )
                        )
                        ModernLyricAnimationStyle.MINIMAL -> animProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = (inDurationMs * 0.8f).toInt(), easing = FastOutSlowInEasing)
                        )
                    }
                }
                EnterExitState.PostExit -> {
                    exitProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = outDurationMs, easing = CinematicExitEase)
                    )
                }
                EnterExitState.PreEnter -> Unit
            }
        }

        val timedWords = remember(lineTarget.index, lineTarget.line, lineTarget.isSynced) {
            buildTimedWordsForLine(lineTarget.line, lineTarget.isSynced)
        }
        val useWordMode = wordMode == ModernLyricWordMode.WORD_BY_WORD &&
            lineTarget.isSynced &&
            timedWords.isNotEmpty()

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    if (!animationsEnabled) {
                        alpha = 1f
                        scaleX = 1f
                        scaleY = 1f
                        translationY = 0f
                        rotationX = 0f
                        return@graphicsLayer
                    }
                    val p = animProgress.value.coerceIn(0f, 1.15f)
                    val ex = exitProgress.value.coerceIn(0f, 1f)
                    val invIn = (1f - p).coerceIn(0f, 1f)

                    val bassLift = when (animationStyle) {
                        ModernLyricAnimationStyle.PULSE ->
                            envelope.bassSmooth * 0.032f * effectiveIntensity + envelope.beatPulse * 0.042f * effectiveIntensity
                        ModernLyricAnimationStyle.CINEMATIC ->
                            envelope.bassSmooth * 0.018f * effectiveIntensity + envelope.beatPulse * 0.020f * effectiveIntensity
                        ModernLyricAnimationStyle.FLOW ->
                            envelope.energySmooth * 0.014f * effectiveIntensity
                        ModernLyricAnimationStyle.MINIMAL -> 0f
                    }

                    val baseScaleIn = when (animationStyle) {
                        ModernLyricAnimationStyle.CINEMATIC -> 1f - 0.11f * effectiveIntensity * invIn
                        ModernLyricAnimationStyle.FLOW -> 1f - 0.05f * effectiveIntensity * invIn
                        ModernLyricAnimationStyle.PULSE -> 1f - 0.09f * effectiveIntensity * invIn
                        ModernLyricAnimationStyle.MINIMAL -> 1f - 0.02f * invIn
                    }
                    val scaleOut = when (animationStyle) {
                        ModernLyricAnimationStyle.CINEMATIC -> 1f - 0.10f * effectiveIntensity * ex
                        ModernLyricAnimationStyle.FLOW -> 1f - 0.04f * effectiveIntensity * ex
                        ModernLyricAnimationStyle.PULSE -> 1f - 0.07f * effectiveIntensity * ex
                        ModernLyricAnimationStyle.MINIMAL -> 1f
                    }
                    val finalScale = (baseScaleIn * scaleOut + bassLift).coerceIn(0.75f, 1.16f)
                    scaleX = finalScale
                    scaleY = finalScale

                    val travelPx = when (animationStyle) {
                        ModernLyricAnimationStyle.CINEMATIC -> 36f * density * effectiveIntensity
                        ModernLyricAnimationStyle.FLOW -> 26f * density * effectiveIntensity
                        ModernLyricAnimationStyle.PULSE -> 18f * density * effectiveIntensity
                        ModernLyricAnimationStyle.MINIMAL -> 7f * density * effectiveIntensity
                    }
                    translationY = travelPx * invIn - (travelPx * 0.92f) * ex

                    rotationX = when (animationStyle) {
                        ModernLyricAnimationStyle.CINEMATIC -> (13f * effectiveIntensity * invIn) - (11f * effectiveIntensity * ex)
                        ModernLyricAnimationStyle.FLOW -> (5f * effectiveIntensity * invIn) - (4f * effectiveIntensity * ex)
                        else -> 0f
                    }
                    cameraDistance = 14f * density
                    transformOrigin = TransformOrigin(0.5f, 0.5f)

                    val maxBlurPx = when (animationStyle) {
                        ModernLyricAnimationStyle.CINEMATIC -> 15f * effectiveIntensity
                        ModernLyricAnimationStyle.FLOW -> 8f * effectiveIntensity
                        ModernLyricAnimationStyle.PULSE -> 6f * effectiveIntensity
                        ModernLyricAnimationStyle.MINIMAL -> 3f * effectiveIntensity
                    }
                    val blurPx = maxBlurPx * max(invIn, ex)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.6f) {
                        renderEffect = BlurEffect(blurPx, blurPx, TileMode.Decal)
                    } else {
                        renderEffect = null
                    }
                    alpha = ((p.coerceIn(0f, 1f)) * (1f - ex)).coerceIn(0f, 1f)
                }
                .testTag(testTagName),
            contentAlignment = Alignment.Center
        ) {
            if (useWordMode) {
                KineticWordFlow(
                    words = timedWords,
                    fullText = lineTarget.line.text,
                    clockProvider = clockProvider,
                    envelope = envelope,
                    animationStyle = animationStyle,
                    wordZoomEnabled = wordZoomEnabled,
                    neonStyle = neonStyle,
                    intensity = effectiveIntensity,
                    speed = effectiveSpeed,
                    animationsEnabled = animationsEnabled,
                    fontSp = fontSp
                )
            } else {
                KineticLineText(
                    text = lineTarget.line.text,
                    envelope = envelope,
                    animationStyle = animationStyle,
                    intensity = effectiveIntensity,
                    animationsEnabled = animationsEnabled,
                    fontSp = fontSp,
                    maxLines = maxLines
                )
            }
        }
    }
}

private val TurnedOffNeonTubeColor = Color(0xFF838CA4)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KineticWordFlow(
    words: List<LyricWord>,
    fullText: String,
    clockProvider: () -> Long,
    envelope: KineticAudioEnvelope,
    animationStyle: ModernLyricAnimationStyle,
    wordZoomEnabled: Boolean,
    neonStyle: ModernLyricNeonStyle,
    intensity: Float,
    speed: Float,
    animationsEnabled: Boolean,
    fontSp: Float
) {
    val isRtl = remember(fullText) { containsRtlScript(fullText) }
    var activeWordIndex by remember(words) { mutableIntStateOf(-1) }

    // Poll word boundary transitions efficiently (recomposes ONLY when the sung word changes, ~2-3 Hz)
    LaunchedEffect(words, animationsEnabled) {
        if (!animationsEnabled) {
            activeWordIndex = words.lastIndex
            return@LaunchedEffect
        }
        while (isActive) {
            withFrameNanos {
                val now = clockProvider()
                var idx = -1
                for (i in words.indices) {
                    if (now >= words[i].timeMs) idx = i else break
                }
                if (idx != activeWordIndex) {
                    activeWordIndex = idx
                }
            }
        }
    }

    val neonGradientBrush = remember {
        Brush.linearGradient(
            colors = listOf(Color.White, NeonCyan, Color(0xFFD0A8FF), NeonWhite)
        )
    }

    val zoomOutScale = if (wordZoomEnabled && animationsEnabled) 0.92f else 1.0f
    val zoomSpringStiffness = (240f * speed).coerceIn(110f, 520f)
    val wordGapH = if (wordZoomEnabled) (fontSp * 0.36f).dp else (fontSp * 0.28f).dp
    val wordGapV = if (wordZoomEnabled) 8.dp else 4.dp

    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(wordGapH, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(wordGapV, Alignment.CenterVertically)
        ) {
            words.forEachIndexed { idx, word ->
                val isCurrentWord = idx == activeWordIndex

                val targetZoom = when {
                    !animationsEnabled -> 1.0f
                    isCurrentWord && wordZoomEnabled -> {
                        val emphasisZoom = if (word.isEmphasized) 0.06f else 0f
                        val intensityZoom = (intensity - 0.5f).coerceIn(0f, 1f) * 0.08f
                        (1.26f + intensityZoom + emphasisZoom).coerceIn(1.18f, 1.40f)
                    }
                    isCurrentWord -> 1.05f
                    else -> zoomOutScale
                }

                val wordZoomScale by animateFloatAsState(
                    targetValue = targetZoom,
                    animationSpec = spring(
                        dampingRatio = 0.72f,
                        stiffness = zoomSpringStiffness
                    ),
                    label = "kineticWordZoom"
                )

                // All zoomed-out words have 60% transparency (alpha = 0.40f); zoomed-in word is crystal clear (alpha = 1f)
                val targetAlpha = when {
                    !animationsEnabled -> 1f
                    isCurrentWord -> 1f
                    else -> 0.40f
                }
                val wordAlpha by animateFloatAsState(
                    targetValue = targetAlpha,
                    animationSpec = tween(durationMillis = (200f / speed).toInt().coerceIn(90, 320), easing = FastOutSlowInEasing),
                    label = "kineticWordAlpha"
                )

                val wordColor by animateColorAsState(
                    targetValue = when {
                        !animationsEnabled -> NeonWhite
                        isCurrentWord -> NeonWhite
                        else -> TurnedOffNeonTubeColor
                    },
                    animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                    label = "kineticWordColor"
                )

                val wordShadow = when {
                    isCurrentWord && animationsEnabled -> Shadow(
                        color = if (neonStyle == ModernLyricNeonStyle.FLICKER) {
                            NeonMagenta.copy(alpha = (0.72f * intensity).coerceIn(0.28f, 0.95f))
                        } else {
                            NeonCyan.copy(alpha = (0.76f * intensity).coerceIn(0.30f, 0.96f))
                        },
                        offset = Offset.Zero,
                        blurRadius = (if (neonStyle == ModernLyricNeonStyle.FLICKER) 28f else 24f) * intensity
                    )
                    else -> Shadow(
                        color = Color(0xFF05070E).copy(alpha = 0.55f),
                        offset = Offset(0f, 1f),
                        blurRadius = 3f
                    )
                }

                val wordStyle = if (isCurrentWord && animationsEnabled) {
                    TextStyle(
                        brush = neonGradientBrush,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = fontSp.sp,
                        lineHeight = (fontSp * 1.24f).sp,
                        fontWeight = FontWeight.Black,
                        textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
                        shadow = wordShadow
                    )
                } else {
                    TextStyle(
                        color = wordColor,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = fontSp.sp,
                        lineHeight = (fontSp * 1.24f).sp,
                        fontWeight = if (isCurrentWord) FontWeight.Black else FontWeight.SemiBold,
                        textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
                        shadow = wordShadow
                    )
                }

                Text(
                    text = word.text,
                    style = wordStyle,
                    modifier = Modifier
                        .zIndex(if (isCurrentWord) 2f else 0f)
                        .testTag("kinetic_word_$idx")
                        .drawBehind {
                            if (!isCurrentWord || !animationsEnabled) return@drawBehind
                            val neonGain = if (neonStyle == ModernLyricNeonStyle.FLICKER) {
                                envelope.neonFlickerGain
                            } else {
                                1.0f + envelope.beatPulse * 0.16f
                            }
                            val radius = max(size.width * 0.72f, size.height * 0.95f) *
                                (1.0f + (neonGain - 1f) * 0.18f)
                            val primaryHalo = (0.34f * intensity * neonGain).coerceIn(0.10f, 0.72f)
                            val secondaryHalo = (0.20f * intensity * neonGain).coerceIn(0.05f, 0.45f)
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        NeonCyan.copy(alpha = primaryHalo),
                                        NeonViolet.copy(alpha = secondaryHalo),
                                        Color.Transparent
                                    ),
                                    center = Offset(size.width * 0.5f, size.height * 0.52f),
                                    radius = radius.coerceAtLeast(16f)
                                ),
                                radius = radius.coerceAtLeast(16f),
                                center = Offset(size.width * 0.5f, size.height * 0.52f)
                            )
                        }
                        .graphicsLayer {
                            if (!animationsEnabled) {
                                alpha = 1f
                                scaleX = 1f
                                scaleY = 1f
                                translationY = 0f
                                return@graphicsLayer
                            }
                            val beatMicro = if (isCurrentWord) {
                                val stylePulse = if (animationStyle == ModernLyricAnimationStyle.MINIMAL) 0.01f else 0.028f * intensity
                                envelope.beatPulse * stylePulse
                            } else 0f

                            val finalWordScale = (wordZoomScale + beatMicro).coerceIn(0.85f, 1.48f)
                            scaleX = finalWordScale
                            scaleY = finalWordScale

                            val flickerAlphaMod = if (isCurrentWord && neonStyle == ModernLyricNeonStyle.FLICKER) {
                                (0.76f + 0.24f * (envelope.neonFlickerGain / 1.22f)).coerceIn(0.74f, 1.0f)
                            } else {
                                1.0f
                            }
                            alpha = (wordAlpha * flickerAlphaMod).coerceIn(0.35f, 1.0f)
                            translationY = if (isCurrentWord) -1.5f * density else 0f
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                        }
                )
            }
        }
    }
}

@Composable
private fun KineticLineText(
    text: String,
    envelope: KineticAudioEnvelope,
    animationStyle: ModernLyricAnimationStyle,
    intensity: Float,
    animationsEnabled: Boolean,
    fontSp: Float,
    maxLines: Int
) {
    val isRtl = remember(text) { containsRtlScript(text) }
    val subtleBrush = remember {
        Brush.linearGradient(
            colors = listOf(
                NeonWhite,
                Color(0xFFE0FAFF),
                Color(0xFFEEE5FF),
                NeonWhite
            )
        )
    }

    val lineShadow = Shadow(
        color = if (animationsEnabled) {
            NeonCyan.copy(alpha = (0.32f * intensity).coerceIn(0.10f, 0.65f))
        } else {
            Color.Black.copy(alpha = 0.75f)
        },
        offset = Offset(0f, 3f),
        blurRadius = if (animationsEnabled) 18f * intensity else 10f
    )

    val style = if (animationsEnabled) {
        TextStyle(
            brush = subtleBrush,
            fontFamily = OutfitFontFamily,
            fontSize = fontSp.sp,
            lineHeight = (fontSp * 1.26f).sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
            shadow = lineShadow
        )
    } else {
        TextStyle(
            color = NeonWhite,
            fontFamily = OutfitFontFamily,
            fontSize = fontSp.sp,
            lineHeight = (fontSp * 1.26f).sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
            shadow = lineShadow
        )
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        Text(
            text = text,
            style = style,
            textAlign = TextAlign.Center,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    if (animationsEnabled && animationStyle == ModernLyricAnimationStyle.PULSE) {
                        val b = 1f + envelope.beatPulse * 0.028f * intensity
                        scaleX = b
                        scaleY = b
                    }
                }
        )
    }
}

@Composable
private fun KineticContextLine(
    text: String,
    fontSp: Float,
    alpha: Float,
    blurPx: Float,
    onClick: (() -> Unit)? = null
) {
    val isRtl = remember(text) { containsRtlScript(text) }
    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        Text(
            text = text,
            style = TextStyle(
                fontFamily = OutfitFontFamily,
                fontSize = fontSp.sp,
                lineHeight = (fontSp * 1.22f).sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.78f),
                    offset = Offset(0f, 2f),
                    blurRadius = 8f
                )
            ),
            color = NeonWhite.copy(alpha = alpha),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .graphicsLayer {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.5f) {
                        renderEffect = BlurEffect(blurPx, blurPx, TileMode.Decal)
                    } else {
                        renderEffect = null
                    }
                }
        )
    }
}
