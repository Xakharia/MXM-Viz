package com.example.ui.lyrics

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.remote.LrcParser
import com.example.model.AudioAnalysisFrame
import com.example.model.CinemaKineticPreset
import com.example.model.LyricLine
import com.example.model.LyricWord
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.VideoMotionFrame
import com.example.ui.theme.BarlowCondensedFontFamily
import com.example.ui.visualizer.VideoMotionBus
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private val CinemaBackdropDark = Color(0xFF06070B)
private val CinemaWhite = Color(0xFFFFFFFF)
private val CinemaInkShadow = Color(0xFF000000).copy(alpha = 0.34f)

/**
 * Pure preset selector separated from lyric data.
 * Deterministically rotates through distinct choreography presets so adjacent lines never look identical.
 */
fun selectCinemaPresetForLine(lineIndex: Int): CinemaKineticPreset {
    val presets = CinemaKineticPreset.entries
    if (lineIndex <= 0) return CinemaKineticPreset.OVERSIZED_CROP_ZOOM
    val stride = 5
    val blockShift = ((lineIndex / presets.size) * 2) % presets.size
    val idx = (lineIndex * stride + blockShift) % presets.size
    return presets[idx]
}

@Immutable
data class CinemaLineTransform(
    val progress: Float,
    val opacity: Float,
    val scale: Float,
    val translationX: Float,
    val translationY: Float,
    val anchorVerticalBias: Float,
    val isOversizedCrop: Boolean
)

/**
 * Computes pure timestamp-driven cinematic transform for an active lyric line.
 * Zero frame-count accumulation: freezes cleanly on pause and jumps accurately on seek.
 */
fun computeCinemaLineTransform(
    nowMs: Long,
    lineStartMs: Long,
    lineEndMs: Long,
    lineIndex: Int,
    preset: CinemaKineticPreset,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    intensity: Float,
    speed: Float,
    baseScale: Float,
    spacing: Float,
    baseOpacity: Float,
    beatIntensity: Float,
    bassIntensity: Float,
    videoMotion: VideoMotionFrame? = null
): CinemaLineTransform {
    val safeIntensity = intensity.coerceIn(0.2f, 1.5f)
    val safeSpeed = speed.coerceIn(0.5f, 1.8f)
    val safeScale = baseScale.coerceIn(0.6f, 1.6f)
    val safeSpacing = spacing.coerceIn(0.6f, 1.6f)
    val safeOpacity = baseOpacity.coerceIn(0.3f, 1.0f)

    val spanMs = (lineEndMs - lineStartMs).coerceAtLeast(900L)
    val rawP = ((nowMs - lineStartMs).toFloat() / spanMs.toFloat()).coerceIn(0f, 1f)

    // Smooth entry/exit envelope driven by speed
    val entryWindow = (0.20f / safeSpeed).coerceIn(0.08f, 0.38f)
    val exitWindow = (0.18f / safeSpeed).coerceIn(0.07f, 0.34f)
    val entryT = (rawP / entryWindow).coerceIn(0f, 1f)
    val exitT = ((1f - rawP) / exitWindow).coerceIn(0f, 1f)
    val entryEase = 1f - (1f - entryT).pow(3f)
    val exitEase = 1f - (1f - exitT).pow(2.4f)
    val envelopeAlpha = min(entryEase, exitEase)

    // Alternating vertical focal lanes across lines, spaced cleanly by user spacing
    val lanePattern = when (lineIndex.mod(4)) {
        0 -> -0.10f
        1 -> 0.08f
        2 -> -0.04f
        else -> 0.13f
    } * safeSpacing

    val beatLift = (beatIntensity.coerceIn(0f, 1f) * 0.055f + bassIntensity.coerceIn(0f, 1f) * 0.035f) * safeIntensity
    val w = viewportWidthPx.coerceAtLeast(100f)
    val h = viewportHeightPx.coerceAtLeast(100f)
    val dir = if (lineIndex % 2 == 0) 1f else -1f

    var scale = 1f
    var tx = 0f
    var ty = 0f
    var oversized = false

    when (preset) {
        CinemaKineticPreset.OVERSIZED_CROP_ZOOM -> {
            oversized = true
            val zoomCurve = 1.48f - 0.34f * entryEase - 0.12f * rawP
            scale = (1f + (zoomCurve - 1f) * (0.65f + 0.35f * safeIntensity)) * safeScale
            tx = dir * (1f - entryEase) * w * 0.16f * safeIntensity
            ty = (rawP - 0.5f) * -h * 0.05f * safeIntensity
        }
        CinemaKineticPreset.CROSS_SLIDE_SPLIT -> {
            // Slides cleanly from outside viewport across center toward exit edge
            val enterOffset = -dir * w * 0.58f * (1f - entryEase)
            val glideOffset = dir * w * 0.14f * (rawP - 0.3f) * safeIntensity
            val exitOffset = dir * w * 0.42f * (1f - exitEase)
            tx = enterOffset + glideOffset + exitOffset
            ty = (0.5f - rawP) * h * 0.04f * dir * safeIntensity
            scale = (0.94f + 0.10f * entryEase) * safeScale
        }
        CinemaKineticPreset.LAYERED_DEPTH_DRIFT -> {
            scale = (0.82f + 0.24f * entryEase + 0.06f * rawP) * safeScale
            tx = -dir * (rawP - 0.5f) * w * 0.10f * safeIntensity
            ty = (1f - entryEase) * h * 0.12f * safeIntensity - rawP * h * 0.06f * safeIntensity
        }
        CinemaKineticPreset.WORD_EMPHASIS_IMPACT -> {
            oversized = true
            scale = (1.16f - 0.08f * rawP) * safeScale
            tx = dir * (1f - entryEase) * w * 0.10f * safeIntensity
            ty = -dir * (rawP - 0.5f) * h * 0.04f * safeIntensity
        }
        CinemaKineticPreset.CINEMA_WIDE_TRACK -> {
            // Sweeping lateral track with gentle zoom-out
            tx = dir * ((1f - entryEase) * w * 0.72f - rawP * w * 0.16f * safeIntensity)
            ty = (rawP - 0.5f) * h * 0.05f * safeIntensity
            scale = (1.22f - 0.16f * rawP) * safeScale
        }
        CinemaKineticPreset.ECHO_DISSOLVE -> {
            val breathe = sin(rawP * PI.toFloat()) * 0.06f * safeIntensity
            scale = (0.98f + breathe - (1f - exitEase) * 0.10f) * safeScale
            tx = cos(rawP * PI.toFloat()) * w * 0.03f * dir * safeIntensity
            ty = -(rawP - 0.5f) * h * 0.07f * safeIntensity
        }
    }

    scale *= (1f + beatLift)

    if (videoMotion != null && videoMotion.isTracking) {
        tx += videoMotion.dx * w * 0.16f * safeIntensity
        ty += videoMotion.dy * h * 0.14f * safeIntensity
        scale *= (1f + videoMotion.zoom * 0.18f * safeIntensity).coerceIn(0.84f, 1.24f)
    }

    return CinemaLineTransform(
        progress = rawP,
        opacity = (envelopeAlpha * safeOpacity).coerceIn(0f, 1f),
        scale = scale.coerceIn(0.45f, 2.35f),
        translationX = tx,
        translationY = ty + lanePattern * h,
        anchorVerticalBias = lanePattern,
        isOversizedCrop = oversized
    )
}

/**
 * Full-stage Kinetic engine used in the Lyrics screen and Fullscreen Lyrics mode.
 * Minimalist dark stage with editorial uppercase typography, layered depth, and zero visual clutter.
 */
@Composable
fun CinemaKineticLyricsStage(
    lyricsState: LyricsUiState,
    playback: PlaybackMetadata,
    frame: AudioAnalysisFrame,
    intensity: Float,
    speed: Float,
    scale: Float,
    spacing: Float,
    opacity: Float,
    isFullscreen: Boolean,
    onSeekToLine: ((Long) -> Unit)? = null,
    onDoubleTapLyric: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val clockProvider = rememberSyncedLyricClockMs(playback, lyricsState.syncOffsetMs)
    val lines = lyricsState.lyrics?.lines.orEmpty()
    val isSynced = lyricsState.lyrics?.isSynced == true
    val activeIdx = lyricsState.activeLineIndex

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (isFullscreen) CinemaBackdropDark else Color(0xFF07080D))
            .clipToBounds()
            .testTag("cinema_kinetic_lyrics_stage"),
        contentAlignment = Alignment.Center
    ) {
        when {
            lyricsState.isLoading -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    CircularProgressIndicator(color = CinemaWhite)
                    Text(
                        text = "LOADING KINETIC LYRICS",
                        fontFamily = BarlowCondensedFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        letterSpacing = 1.5.sp,
                        color = CinemaWhite.copy(alpha = 0.78f)
                    )
                }
            }
            lines.isEmpty() -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(28.dp)
                ) {
                    Text(
                        text = "MXM CINEMA ENGINE",
                        fontFamily = BarlowCondensedFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 28.sp,
                        letterSpacing = 2.sp,
                        color = CinemaWhite.copy(alpha = 0.9f)
                    )
                    Text(
                        text = (lyricsState.errorMessage ?: "Play a track or search lyrics to launch kinetic typography.")
                            .uppercase(Locale.getDefault()),
                        fontFamily = BarlowCondensedFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        color = CinemaWhite.copy(alpha = 0.62f),
                        textAlign = TextAlign.Center
                    )
                }
            }
            else -> {
                CinemaKineticComposition(
                    lines = lines,
                    activeIndex = activeIdx,
                    isSynced = isSynced,
                    clockProvider = clockProvider,
                    frame = frame,
                    intensity = intensity,
                    speed = speed,
                    scale = scale,
                    spacing = spacing,
                    opacity = opacity,
                    matchVideoMotion = false,
                    isVideoBackground = false,
                    compact = false,
                    onSeekToLine = onSeekToLine,
                    onDoubleTapLyric = onDoubleTapLyric,
                    primaryTagName = "cinema_kinetic_active_line"
                )
            }
        }
    }
}

/**
 * Transparent Kinetic typography overlay rendered directly over Video, Visualizer Canvas, or Album Art.
 * Optionally synchronizes movement & scale with live video optical flow when [matchVideoMotion] is true.
 */
@Composable
fun CinemaKineticLyricsOverlay(
    lyricsState: LyricsUiState,
    playback: PlaybackMetadata,
    frame: AudioAnalysisFrame,
    intensity: Float,
    speed: Float,
    scale: Float,
    spacing: Float,
    opacity: Float,
    matchVideoMotion: Boolean,
    isVideoBackground: Boolean,
    compact: Boolean,
    onDoubleTapLyric: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val lines = lyricsState.lyrics?.lines.orEmpty()
    if (lines.isEmpty()) return

    val clockProvider = rememberSyncedLyricClockMs(playback, lyricsState.syncOffsetMs)
    val isSynced = lyricsState.lyrics?.isSynced == true
    val activeIdx = lyricsState.activeLineIndex

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .testTag("cinema_kinetic_lyrics_overlay"),
        contentAlignment = Alignment.Center
    ) {
        CinemaKineticComposition(
            lines = lines,
            activeIndex = activeIdx,
            isSynced = isSynced,
            clockProvider = clockProvider,
            frame = frame,
            intensity = intensity,
            speed = speed,
            scale = scale,
            spacing = spacing,
            opacity = opacity,
            matchVideoMotion = matchVideoMotion,
            isVideoBackground = isVideoBackground,
            compact = compact,
            onSeekToLine = null,
            onDoubleTapLyric = onDoubleTapLyric,
            primaryTagName = "cinema_kinetic_overlay_active_line"
        )
    }
}

@Composable
private fun CinemaKineticComposition(
    lines: List<LyricLine>,
    activeIndex: Int,
    isSynced: Boolean,
    clockProvider: () -> Long,
    frame: AudioAnalysisFrame,
    intensity: Float,
    speed: Float,
    scale: Float,
    spacing: Float,
    opacity: Float,
    matchVideoMotion: Boolean,
    isVideoBackground: Boolean,
    compact: Boolean,
    onSeekToLine: ((Long) -> Unit)?,
    onDoubleTapLyric: (() -> Unit)?,
    primaryTagName: String
) {
    if (lines.isEmpty()) return

    val resolvedIdx = activeIndex.coerceIn(0, lines.lastIndex)
    val videoMotionState by VideoMotionBus.motionFrame.collectAsStateWithLifecycle()
    val effectiveVideoMotion = if (matchVideoMotion && isVideoBackground && videoMotionState.isTracking) {
        videoMotionState
    } else {
        null
    }

    // Tick clock smoothly on every vsync when active
    var nowMs by remember(lines, resolvedIdx) { mutableLongStateOf(clockProvider()) }
    LaunchedEffect(lines, resolvedIdx, isSynced) {
        while (isActive) {
            withFrameNanos {
                val sample = clockProvider()
                if (sample != nowMs) nowMs = sample
            }
        }
    }

    val safeIntensity = intensity.coerceIn(0.2f, 1.5f)
    val safeSpeed = speed.coerceIn(0.5f, 1.8f)
    val safeScale = scale.coerceIn(0.6f, 1.6f)
    val safeSpacing = spacing.coerceIn(0.6f, 1.6f)
    val safeOpacity = opacity.coerceIn(0.3f, 1.0f)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(120f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(120f)
        val baseDimSp = min(maxWidth.value, maxHeight.value)

        // Base editorial sizing: allows intentional giant cropped typography as well as dynamic multi-line wrap
        val primaryBaseSp = when {
            compact -> (baseDimSp * 0.145f).coerceIn(28f, 52f)
            else -> (baseDimSp * 0.155f).coerceIn(38f, 76f)
        }
        val secondaryBaseSp = (primaryBaseSp * 0.44f).coerceIn(15f, 34f)
        val echoBgBaseSp = (primaryBaseSp * 1.42f).coerceIn(52f, 128f)

        val primaryLine = lines[resolvedIdx]
        val prevLine = lines.getOrNull(resolvedIdx - 1)?.takeIf { it.text.isNotBlank() }
        val nextLine = lines.getOrNull(resolvedIdx + 1)?.takeIf { it.text.isNotBlank() }
        val bgEchoLine = lines.getOrNull(resolvedIdx + 2)?.takeIf { it.text.isNotBlank() }
            ?: prevLine

        val primaryPreset = remember(resolvedIdx) { selectCinemaPresetForLine(resolvedIdx) }
        val lineStartMs = primaryLine.timeMs
        val lineEndMs = (primaryLine.endTimeMs
            ?: lines.getOrNull(resolvedIdx + 1)?.timeMs
            ?: (lineStartMs + 4000L)).coerceAtLeast(lineStartMs + 900L)

        // Synchronized clock position for unsynced vs synced tracks:
        // If track isn't synced, settle at midpoint (static clean editorial arrival on line index change)
        val effectiveClockMs = if (isSynced) {
            nowMs
        } else {
            lineStartMs + ((lineEndMs - lineStartMs) * 0.45f).toLong()
        }

        val primaryTransform = computeCinemaLineTransform(
            nowMs = effectiveClockMs,
            lineStartMs = lineStartMs,
            lineEndMs = lineEndMs,
            lineIndex = resolvedIdx,
            preset = primaryPreset,
            viewportWidthPx = widthPx,
            viewportHeightPx = heightPx,
            intensity = safeIntensity,
            speed = safeSpeed,
            baseScale = safeScale,
            spacing = safeSpacing,
            baseOpacity = safeOpacity,
            beatIntensity = frame.beatIntensity,
            bassIntensity = frame.bass,
            videoMotion = effectiveVideoMotion
        )

        // 1. Background echo layer: gigantic, cropped, very subtle low-opacity previous/upcoming fragment
        if (bgEchoLine != null && bgEchoLine.text.isNotBlank()) {
            val bgDir = if (resolvedIdx % 2 == 0) -1f else 1f
            val vidShiftX = (effectiveVideoMotion?.dx ?: 0f) * widthPx * 0.06f * safeIntensity
            val vidShiftY = (effectiveVideoMotion?.dy ?: 0f) * heightPx * 0.05f * safeIntensity
            val bgDriftX = bgDir * (primaryTransform.progress - 0.5f) * widthPx * 0.14f * safeIntensity + vidShiftX
            val bgDriftY = -bgDir * (primaryTransform.progress - 0.5f) * heightPx * 0.08f * safeIntensity + vidShiftY
            val bgAlpha = (0.11f * safeOpacity * (0.7f + 0.3f * (1f - primaryTransform.progress))).coerceIn(0.03f, 0.20f)
            val bgUpper = remember(bgEchoLine.text) { bgEchoLine.text.uppercase(Locale.getDefault()) }

            Box(
                modifier = Modifier
                    .fillMaxWidth(1.35f)
                    .zIndex(0f)
                    .graphicsLayer {
                        alpha = bgAlpha
                        translationX = bgDriftX
                        translationY = bgDriftY - heightPx * 0.10f * safeSpacing * bgDir
                        scaleX = 1.15f * safeScale
                        scaleY = 1.15f * safeScale
                    }
                    .testTag("cinema_background_layer"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = bgUpper,
                    fontFamily = BarlowCondensedFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = echoBgBaseSp.sp,
                    lineHeight = (echoBgBaseSp * 0.88f * safeSpacing).sp,
                    letterSpacing = (-1.2).sp,
                    color = CinemaWhite,
                    textAlign = TextAlign.Center,
                    softWrap = true,
                    overflow = TextOverflow.Clip
                )
            }
        }

        // 2. Secondary layer: upcoming or previous context line at smaller scale & low opacity, counter-drifting
        val secondaryLine = nextLine ?: prevLine
        val secondaryIsUpcoming = nextLine != null
        if (secondaryLine != null && secondaryLine.text.isNotBlank()) {
            val secSign = if (secondaryIsUpcoming) 1f else -1f
            val secCounterDir = if (resolvedIdx % 2 == 0) -1f else 1f
            val secAlpha = (0.32f * safeOpacity).coerceIn(0.08f, 0.48f)
            val vidShiftX = (effectiveVideoMotion?.dx ?: 0f) * widthPx * 0.10f * safeIntensity
            val vidShiftY = (effectiveVideoMotion?.dy ?: 0f) * heightPx * 0.09f * safeIntensity
            val secShiftY = secSign * heightPx * 0.25f * safeSpacing +
                (primaryTransform.progress - 0.5f) * -secSign * heightPx * 0.05f * safeIntensity +
                vidShiftY
            val secShiftX = secCounterDir * (0.5f - primaryTransform.progress) * widthPx * 0.09f * safeIntensity + vidShiftX
            val secUpper = remember(secondaryLine.text) { secondaryLine.text.uppercase(Locale.getDefault()) }
            val secIsRtl = remember(secUpper) { containsRtlScript(secUpper) }

            CompositionLocalProvider(
                LocalLayoutDirection provides if (secIsRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .zIndex(1f)
                        .then(
                            if (isSynced && onSeekToLine != null) {
                                Modifier.clickable { onSeekToLine(secondaryLine.timeMs) }
                            } else Modifier
                        )
                        .graphicsLayer {
                            alpha = secAlpha
                            translationX = secShiftX
                            translationY = secShiftY
                            scaleX = (0.94f + 0.06f * primaryTransform.progress) * safeScale
                            scaleY = (0.94f + 0.06f * primaryTransform.progress) * safeScale
                        }
                        .testTag("cinema_secondary_layer"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = secUpper,
                        style = TextStyle(
                            fontFamily = BarlowCondensedFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = secondaryBaseSp.sp,
                            lineHeight = (secondaryBaseSp * 0.98f * safeSpacing).sp,
                            letterSpacing = 0.6.sp,
                            color = CinemaWhite,
                            textAlign = if (secCounterDir > 0) TextAlign.End else TextAlign.Start,
                            textDirection = if (secIsRtl) TextDirection.Rtl else TextDirection.Content,
                            shadow = Shadow(color = CinemaInkShadow, offset = Offset(0f, 2f), blurRadius = 4f)
                        ),
                        softWrap = true,
                        maxLines = 3,
                        overflow = TextOverflow.Clip
                    )
                }
            }
        }

        // 3. Primary Layer: large bright white condensed uppercase lyrics with preset choreography & word emphasis
        if (primaryLine.text.isNotBlank()) {
            val oversizedMultiplier = when (primaryPreset) {
                CinemaKineticPreset.OVERSIZED_CROP_ZOOM -> 1.38f
                CinemaKineticPreset.WORD_EMPHASIS_IMPACT -> 1.18f
                CinemaKineticPreset.CINEMA_WIDE_TRACK -> 1.06f
                else -> 1.0f
            }
            val effectiveFontSp = (primaryBaseSp * oversizedMultiplier).coerceIn(24f, 118f)
            val useWordChoreography = isSynced && (
                primaryPreset == CinemaKineticPreset.WORD_EMPHASIS_IMPACT ||
                    primaryPreset == CinemaKineticPreset.LAYERED_DEPTH_DRIFT ||
                    primaryPreset == CinemaKineticPreset.CROSS_SLIDE_SPLIT ||
                    primaryPreset == CinemaKineticPreset.CINEMA_WIDE_TRACK
                )

            val timedWords = remember(resolvedIdx, primaryLine, isSynced) {
                if (isSynced) buildTimedWordsForLine(primaryLine, isSynced = true) else emptyList()
            }

            val boxWidthFraction = if (primaryTransform.isOversizedCrop) 1.24f else 0.96f
            val alignBias = when (primaryPreset) {
                CinemaKineticPreset.CROSS_SLIDE_SPLIT -> if (resolvedIdx % 2 == 0) TextAlign.Start else TextAlign.End
                CinemaKineticPreset.CINEMA_WIDE_TRACK -> if (resolvedIdx % 2 == 0) TextAlign.End else TextAlign.Start
                else -> TextAlign.Center
            }

            val primaryUpper = remember(primaryLine.text) { primaryLine.text.uppercase(Locale.getDefault()) }
            val primaryIsRtl = remember(primaryUpper) { containsRtlScript(primaryUpper) }

            CompositionLocalProvider(
                LocalLayoutDirection provides if (primaryIsRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(boxWidthFraction)
                        .zIndex(4f)
                        .graphicsLayer {
                            alpha = primaryTransform.opacity
                            translationX = primaryTransform.translationX
                            translationY = primaryTransform.translationY
                            scaleX = primaryTransform.scale
                            scaleY = primaryTransform.scale
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                        }
                        .testTag(primaryTagName),
                    contentAlignment = Alignment.Center
                ) {
                    if (useWordChoreography && timedWords.isNotEmpty()) {
                        CinemaStaggeredWordBlock(
                            words = timedWords,
                            nowMs = effectiveClockMs,
                            fontSp = effectiveFontSp,
                            spacing = safeSpacing,
                            speed = safeSpeed,
                            intensity = safeIntensity,
                            textAlign = alignBias,
                            isRtl = primaryIsRtl,
                            beatIntensity = frame.beatIntensity,
                            allowOversizedEmphasis = primaryPreset == CinemaKineticPreset.WORD_EMPHASIS_IMPACT,
                            onDoubleTapText = onDoubleTapLyric
                        )
                    } else {
                        val currentDoubleTap by rememberUpdatedState(onDoubleTapLyric)
                        val primaryTapMod = if (onDoubleTapLyric != null) {
                            Modifier.pointerInput(Unit) {
                                detectTapGestures(onDoubleTap = { currentDoubleTap?.invoke() })
                            }
                        } else Modifier
                        Text(
                            text = primaryUpper,
                            style = TextStyle(
                                fontFamily = BarlowCondensedFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = effectiveFontSp.sp,
                                lineHeight = (effectiveFontSp * 0.90f * safeSpacing).sp,
                                letterSpacing = (-0.8).sp,
                                color = CinemaWhite,
                                textAlign = alignBias,
                                textDirection = if (primaryIsRtl) TextDirection.Rtl else TextDirection.Content,
                                shadow = Shadow(
                                    color = CinemaInkShadow,
                                    offset = Offset(0f, 3f),
                                    blurRadius = 6f
                                )
                            ),
                            softWrap = true,
                            overflow = TextOverflow.Clip,
                            modifier = Modifier
                                .wrapContentWidth()
                                .then(primaryTapMod)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CinemaStaggeredWordBlock(
    words: List<LyricWord>,
    nowMs: Long,
    fontSp: Float,
    spacing: Float,
    speed: Float,
    intensity: Float,
    textAlign: TextAlign,
    isRtl: Boolean,
    beatIntensity: Float,
    allowOversizedEmphasis: Boolean,
    onDoubleTapText: (() -> Unit)? = null
) {
    val currentDoubleTap by rememberUpdatedState(onDoubleTapText)
    val flowTapMod = if (onDoubleTapText != null) {
        Modifier.pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { currentDoubleTap?.invoke() })
        }
    } else Modifier
    val arrangementH = when (textAlign) {
        TextAlign.Start -> Arrangement.Start
        TextAlign.End -> Arrangement.End
        else -> Arrangement.Center
    }
    val wordGapDp = (fontSp * 0.16f * spacing).coerceIn(4f, 18f).dp
    val lineGapDp = (fontSp * 0.08f * spacing).coerceIn(1f, 12f).dp

    FlowRow(
        modifier = Modifier
            .wrapContentWidth()
            .then(flowTapMod)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(wordGapDp, when (textAlign) {
            TextAlign.Start -> Alignment.Start
            TextAlign.End -> Alignment.End
            else -> Alignment.CenterHorizontally
        }),
        verticalArrangement = Arrangement.spacedBy(lineGapDp, Alignment.CenterVertically)
    ) {
        words.forEachIndexed { idx, word ->
            val wordUpper = remember(word.text) { word.text.uppercase(Locale.getDefault()) }
            val wordDur = (word.endTimeMs - word.timeMs).coerceAtLeast(180L)
            val appearSpan = (wordDur.toFloat() * (0.48f / speed)).coerceIn(90f, 380f)
            val wProgress = ((nowMs - word.timeMs).toFloat() / appearSpan).coerceIn(0f, 1f)
            val isTriggered = nowMs >= word.timeMs

            val easeIn = 1f - (1f - wProgress).pow(3f)
            val isImportant = word.isEmphasized || LrcParser.isDramaticWord(word.text)
            val impactPeak = if (isImportant) {
                val boost = if (allowOversizedEmphasis) 0.34f else 0.22f
                1f + boost * intensity + beatIntensity * 0.06f * intensity
            } else {
                1f
            }

            // Crisp staggered entrance without karaoke coloring: pre-cue subtle ghost -> sharp editorial arrival
            val wordAlpha = if (!isTriggered) {
                0.24f
            } else {
                (0.24f + 0.76f * easeIn).coerceIn(0f, 1f)
            }
            val startScale = if (isImportant) 1.48f else 0.78f
            val wordScale = if (!isTriggered) {
                0.92f
            } else {
                (startScale + (impactPeak - startScale) * easeIn).coerceIn(0.6f, 1.85f)
            }
            val slideSign = if (idx % 2 == 0) 1f else -1f
            val slideY = if (!isTriggered) {
                slideSign * fontSp * 0.25f * intensity
            } else {
                slideSign * fontSp * 0.25f * intensity * (1f - easeIn)
            }

            val wordWeight = when {
                isImportant -> FontWeight.Black
                else -> FontWeight.Bold
            }
            val wordSp = if (isImportant) fontSp * 1.12f else fontSp

            Text(
                text = wordUpper,
                style = TextStyle(
                    fontFamily = BarlowCondensedFontFamily,
                    fontWeight = wordWeight,
                    fontSize = wordSp.sp,
                    lineHeight = (wordSp * 0.90f * spacing).sp,
                    letterSpacing = if (isImportant) (-0.6).sp else (-0.4).sp,
                    color = CinemaWhite,
                    textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
                    shadow = Shadow(
                        color = CinemaInkShadow,
                        offset = Offset(0f, 2f),
                        blurRadius = 5f
                    )
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = Modifier
                    .zIndex(if (isImportant) 3f else 1f)
                    .testTag("cinema_word_$idx")
                    .offset { IntOffset(0, slideY.roundToInt()) }
                    .graphicsLayer {
                        alpha = wordAlpha
                        scaleX = wordScale
                        scaleY = wordScale
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                    }
            )
        }
    }
}
