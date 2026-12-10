package com.example.ui.lyrics

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private val NeonWhite = Color(0xFFF8FAFF)
private val NeonCyan = Color(0xFF38F2FF)
private val NeonViolet = Color(0xFFA76BFF)
private val NeonMagenta = Color(0xFFFF4DA6)
private val TurnedOffNeonTubeColor = Color(0xFF8C95AD)

private val CinematicEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val PixelExitEase = CubicBezierEasing(0.32f, 0f, 0.24f, 1f)

@Immutable
private data class PixelExitSnapshot(
    val id: Int,
    val text: String,
    val fontSp: Float
)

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

/**
 * Builds sliding 2-word focus windows ("1st+2nd", then "2nd+3rd", then "3rd+4th", etc.)
 * and divides the synced line duration evenly ("average time") across all steps (or uses
 * inline ELRC timestamps when available) so zoom transitions match the song smoothly.
 */
fun buildTimedWordPairsForLine(line: LyricLine, isSynced: Boolean): List<LyricWord> {
    if (!isSynced || line.text.isBlank()) return emptyList()

    val tokens = line.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return emptyList()

    val startMs = line.timeMs
    val lineEndMs = (line.endTimeMs ?: (startMs + 4000L)).coerceAtLeast(startMs + 600L)
    val totalSpanMs = (lineEndMs - startMs).coerceAtLeast(500L)

    if (tokens.size == 1) {
        return listOf(
            LyricWord(
                timeMs = startMs,
                endTimeMs = lineEndMs,
                text = tokens[0],
                isEmphasized = false
            )
        )
    }

    val stepCount = tokens.size - 1
    val hasMatchingElrc = line.words.size == tokens.size

    return (0 until stepCount).map { idx ->
        val pairText = "${tokens[idx]} ${tokens[idx + 1]}"
        val pairStart = if (hasMatchingElrc) {
            line.words[idx].timeMs.coerceIn(startMs, lineEndMs)
        } else {
            startMs + (totalSpanMs * idx) / stepCount
        }
        val pairEnd = if (idx == stepCount - 1) {
            lineEndMs
        } else if (hasMatchingElrc) {
            max(pairStart + 120L, line.words[idx + 1].timeMs.coerceIn(pairStart, lineEndMs))
        } else {
            startMs + (totalSpanMs * (idx + 1)) / stepCount
        }
        LyricWord(
            timeMs = pairStart,
            endTimeMs = max(pairStart + 120L, pairEnd),
            text = pairText,
            isEmphasized = false
        )
    }
}

/**
 * Determines the font size (in sp) such that the widest/longest lyric line in the song
 * fits cleanly on ONE single line inside [maxWidthPx] and [maxHeightPx] (reserving [zoomHeadroom]
 * so active 2-word zoom never wraps or clips). Only decreases from [targetBaseSp] — never increases.
 */
fun computeFittedSingleLineFontSp(
    allTexts: List<String>,
    maxWidthPx: Float,
    maxHeightPx: Float,
    targetBaseSp: Float,
    zoomHeadroom: Float = 1.18f,
    minSp: Float = 9f,
    measureText: (text: String, fontSizeSp: Float) -> Pair<Float, Float>
): Float {
    val nonBlank = allTexts.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
    if (nonBlank.isEmpty() || maxWidthPx <= 12f || maxHeightPx <= 12f) {
        return targetBaseSp.coerceAtLeast(minSp)
    }

    val safeHeadroom = zoomHeadroom.coerceAtLeast(1f)
    val allowedWidth = (maxWidthPx / safeHeadroom).coerceAtLeast(8f)
    val allowedHeight = (maxHeightPx / safeHeadroom).coerceAtLeast(8f)

    fun allFitAt(sp: Float): Boolean {
        for (line in nonBlank) {
            val (w, h) = measureText(line, sp)
            if (w > allowedWidth || h > allowedHeight) return false
        }
        return true
    }

    val upper = targetBaseSp.coerceAtLeast(minSp)
    if (allFitAt(upper)) return upper

    var lo = minSp.coerceAtMost(upper)
    var hi = upper
    repeat(12) {
        val mid = (lo + hi) * 0.5f
        if (allFitAt(mid)) {
            lo = mid
        } else {
            hi = mid
        }
    }
    return lo.coerceIn(minSp.coerceAtMost(upper), upper)
}

@Composable
fun rememberFittedSingleLineFontSp(
    allLines: List<LyricLine>,
    fallbackText: String = "",
    maxWidthPx: Float,
    maxHeightPx: Float,
    targetBaseSp: Float,
    fontFamily: FontFamily,
    fontWeight: FontWeight = FontWeight.ExtraBold,
    zoomHeadroom: Float = 1.18f,
    minSp: Float = 9f
): Float {
    val textMeasurer = rememberTextMeasurer()
    val widthBucket = (maxWidthPx / 4f).roundToInt()
    val heightBucket = (maxHeightPx / 4f).roundToInt()

    val candidateTexts = remember(allLines, fallbackText) {
        val list = ArrayList<String>(allLines.size + 1)
        allLines.forEach { if (it.text.isNotBlank()) list.add(it.text.trim()) }
        if (fallbackText.isNotBlank()) list.add(fallbackText.trim())
        list
    }

    return remember(candidateTexts, widthBucket, heightBucket, targetBaseSp, fontFamily, fontWeight, zoomHeadroom, minSp) {
        computeFittedSingleLineFontSp(
            allTexts = candidateTexts,
            maxWidthPx = maxWidthPx,
            maxHeightPx = maxHeightPx,
            targetBaseSp = targetBaseSp,
            zoomHeadroom = zoomHeadroom,
            minSp = minSp
        ) { sampleText, candidateSp ->
            val result = textMeasurer.measure(
                text = AnnotatedString(sampleText),
                style = TextStyle(
                    fontFamily = fontFamily,
                    fontSize = candidateSp.sp,
                    lineHeight = (candidateSp * 1.22f).sp,
                    fontWeight = fontWeight
                ),
                softWrap = false,
                maxLines = 1
            )
            // Add tiny spacing margin per word gap so Row gaps and focused zoom never clip
            val wordCount = sampleText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.size
            val extraGapPx = (wordCount - 1).coerceAtLeast(0) * candidateSp * 0.14f
            (result.size.width.toFloat() + extraGapPx) to result.size.height.toFloat()
        }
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
    val clockProvider = rememberSyncedLyricClockMs(playback, lyricsState.syncOffsetMs)
    val lines = lyricsState.lyrics?.lines.orEmpty()
    val isSynced = lyricsState.lyrics?.isSynced == true
    val activeIdx = lyricsState.activeLineIndex

    var dragFracX by remember { mutableFloatStateOf(offsetXFrac.coerceIn(-0.42f, 0.42f)) }
    var dragFracY by remember { mutableFloatStateOf(offsetYFrac.coerceIn(-0.42f, 0.42f)) }
    LaunchedEffect(offsetXFrac, offsetYFrac) {
        dragFracX = offsetXFrac.coerceIn(-0.42f, 0.42f)
        dragFracY = offsetYFrac.coerceIn(-0.42f, 0.42f)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .testTag("modern_kinetic_lyrics_stage")
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val isLandscape = maxWidth > maxHeight
        val targetBaseSp = when {
            isFullscreen && isLandscape -> 36f
            isFullscreen -> 32f
            isLandscape -> 28f
            else -> 28f
        }
        val lineHorizontalPadDp = if (isFullscreen) 24.dp else 16.dp
        val availLineWidthPx = (widthPx - with(density) { (lineHorizontalPadDp * 2).toPx() }).coerceAtLeast(24f)
        val availSingleLineHeightPx = (heightPx * 0.30f).coerceAtLeast(24f)
        val zoomHeadroom = if (wordMode == ModernLyricWordMode.WORD_BY_WORD && wordZoomEnabled && animationsEnabled) 1.20f else 1.04f

        val fittedFontSp = rememberFittedSingleLineFontSp(
            allLines = lines,
            maxWidthPx = availLineWidthPx,
            maxHeightPx = availSingleLineHeightPx,
            targetBaseSp = targetBaseSp,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.ExtraBold,
            zoomHeadroom = zoomHeadroom
        )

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
                            onDragEnd = { currentOnUpdatePosition?.invoke(dragFracX, dragFracY) },
                            onDragCancel = { currentOnUpdatePosition?.invoke(dragFracX, dragFracY) }
                        )
                    }
                } else Modifier

                val tapModifier = if (doubleTapStyleEnabled && onDoubleTapLyric != null) {
                    Modifier.pointerInput(doubleTapStyleEnabled) {
                        detectTapGestures(onDoubleTap = { currentOnDoubleTap?.invoke() })
                    }
                } else Modifier

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = lineHorizontalPadDp, vertical = 12.dp)
                        .graphicsLayer {
                            translationX = dragFracX * widthPx
                            translationY = dragFracY * heightPx
                        }
                        .then(dragModifier)
                        .then(tapModifier)
                        .testTag("modern_kinetic_lyrics_content"),
                    contentAlignment = Alignment.Center
                ) {
                    SmoothKineticScrollTrack(
                        lines = lines,
                        activeIndex = activeIdx,
                        isSynced = isSynced,
                        clockProvider = clockProvider,
                        animationStyle = animationStyle,
                        wordMode = wordMode,
                        wordZoomEnabled = wordZoomEnabled,
                        neonStyle = neonStyle,
                        intensity = intensity,
                        speed = speed,
                        animationsEnabled = animationsEnabled,
                        fontSp = fittedFontSp,
                        containerWidthPx = availLineWidthPx,
                        containerHeightPx = heightPx,
                        activeTagName = "modern_kinetic_active_line",
                        onSeekToLine = onSeekToLine
                    )
                }
            }
        }
    }
}

/**
 * Background-free Modern Kinetic overlay for Visualizer & Car Dashboard screens.
 * Supports smooth scrolling across lines, single-line pre-fit, 2-word zoom, drag & drop, and double-tap style switching.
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
    val clockProvider = rememberSyncedLyricClockMs(playback, lyricsState.syncOffsetMs)
    val lines = lyricsState.lyrics?.lines.orEmpty()
    val isSynced = lyricsState.lyrics?.isSynced == true
    val activeIdx = lyricsState.activeLineIndex

    var dragFracX by remember { mutableFloatStateOf(offsetXFrac.coerceIn(-0.42f, 0.42f)) }
    var dragFracY by remember { mutableFloatStateOf(offsetYFrac.coerceIn(-0.42f, 0.42f)) }
    LaunchedEffect(offsetXFrac, offsetYFrac) {
        dragFracX = offsetXFrac.coerceIn(-0.42f, 0.42f)
        dragFracY = offsetYFrac.coerceIn(-0.42f, 0.42f)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .testTag("modern_kinetic_lyrics_overlay"),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(with(density) { 120.dp.toPx() })
        val isLandscape = maxWidth > maxHeight

        val targetBaseSp = when {
            compact && isLandscape -> 24f
            compact -> 23f
            isLandscape -> 34f
            else -> 32f
        }
        val horizontalPadDp = if (compact) 14.dp else 22.dp
        val availLineWidthPx = (widthPx - with(density) { (horizontalPadDp * 2).toPx() }).coerceAtLeast(24f)
        val availSingleLineHeightPx = (heightPx * 0.28f).coerceAtLeast(22f)
        val zoomHeadroom = if (wordMode == ModernLyricWordMode.WORD_BY_WORD && wordZoomEnabled && animationsEnabled) 1.20f else 1.04f

        val fittedFontSp = rememberFittedSingleLineFontSp(
            allLines = lines,
            maxWidthPx = availLineWidthPx,
            maxHeightPx = availSingleLineHeightPx,
            targetBaseSp = targetBaseSp,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.ExtraBold,
            zoomHeadroom = zoomHeadroom
        )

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
                    onDragEnd = { currentOnUpdatePosition?.invoke(dragFracX, dragFracY) },
                    onDragCancel = { currentOnUpdatePosition?.invoke(dragFracX, dragFracY) }
                )
            }
        } else Modifier

        val tapModifier = if (doubleTapStyleEnabled && onDoubleTapLyric != null) {
            Modifier.pointerInput(doubleTapStyleEnabled) {
                detectTapGestures(onDoubleTap = { currentOnDoubleTap?.invoke() })
            }
        } else Modifier

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = dragFracX * widthPx
                    translationY = dragFracY * heightPx
                }
                .then(dragModifier)
                .then(tapModifier)
                .padding(horizontal = horizontalPadDp, vertical = if (compact) 6.dp else 14.dp)
                .testTag("modern_kinetic_lyric_interactive_container"),
            contentAlignment = Alignment.Center
        ) {
            SmoothKineticScrollTrack(
                lines = lines,
                activeIndex = activeIdx,
                isSynced = isSynced,
                clockProvider = clockProvider,
                animationStyle = animationStyle,
                wordMode = wordMode,
                wordZoomEnabled = wordZoomEnabled,
                neonStyle = neonStyle,
                intensity = intensity,
                speed = speed,
                animationsEnabled = animationsEnabled,
                fontSp = fittedFontSp,
                containerWidthPx = availLineWidthPx,
                containerHeightPx = heightPx,
                activeTagName = "modern_kinetic_overlay_active_line",
                onSeekToLine = null
            )
        }
    }
}

@Composable
private fun SmoothKineticScrollTrack(
    lines: List<LyricLine>,
    activeIndex: Int,
    isSynced: Boolean,
    clockProvider: () -> Long,
    animationStyle: ModernLyricAnimationStyle,
    wordMode: ModernLyricWordMode,
    wordZoomEnabled: Boolean,
    neonStyle: ModernLyricNeonStyle,
    intensity: Float,
    speed: Float,
    animationsEnabled: Boolean,
    fontSp: Float,
    containerWidthPx: Float,
    containerHeightPx: Float,
    activeTagName: String,
    onSeekToLine: ((Long) -> Unit)?
) {
    if (lines.isEmpty()) return

    val effectiveSpeed = speed.coerceIn(0.5f, 1.8f)
    val effectiveIntensity = intensity.coerceIn(0.2f, 1.5f)
    val scrollDurMs = (540f / effectiveSpeed).toInt().coerceIn(240, 920)
    val density = LocalDensity.current.density

    val resolvedTargetIndex = activeIndex.coerceIn(-1, lines.lastIndex)
    val scrollCursor = remember {
        Animatable(if (resolvedTargetIndex >= 0) resolvedTargetIndex.toFloat() else 0f)
    }

    var lastObservedActiveIdx by remember(lines) { mutableIntStateOf(resolvedTargetIndex) }
    var lastReachedActiveIdx by remember(lines) { mutableIntStateOf(resolvedTargetIndex) }
    var pixelExitSnapshot by remember(lines) { mutableStateOf<PixelExitSnapshot?>(null) }
    var pixelExitTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(resolvedTargetIndex, animationStyle, animationsEnabled, effectiveSpeed) {
        val prevIdx = lastObservedActiveIdx
        if (prevIdx >= 0 &&
            prevIdx != resolvedTargetIndex &&
            animationsEnabled &&
            animationStyle == ModernLyricAnimationStyle.PIXELATE
        ) {
            lines.getOrNull(prevIdx)?.let { oldLine ->
                if (oldLine.text.isNotBlank()) {
                    pixelExitTick++
                    pixelExitSnapshot = PixelExitSnapshot(
                        id = pixelExitTick,
                        text = oldLine.text,
                        fontSp = fontSp
                    )
                }
            }
        } else if (animationStyle != ModernLyricAnimationStyle.PIXELATE) {
            pixelExitSnapshot = null
        }
        lastObservedActiveIdx = resolvedTargetIndex
        if (resolvedTargetIndex >= 0) {
            lastReachedActiveIdx = resolvedTargetIndex
        }

        if (resolvedTargetIndex < 0) return@LaunchedEffect

        val targetFloat = resolvedTargetIndex.toFloat()
        if (!animationsEnabled || abs(targetFloat - scrollCursor.value) > 2.5f) {
            scrollCursor.snapTo(targetFloat)
        } else {
            scrollCursor.animateTo(
                targetValue = targetFloat,
                animationSpec = tween(durationMillis = scrollDurMs, easing = CinematicEase)
            )
        }
    }

    val stageAlpha by animateFloatAsState(
        targetValue = if (resolvedTargetIndex >= 0) 1f else 0f,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "kineticStageVisibilityAlpha"
    )

    val cursorVal = scrollCursor.value
    val slotStepPx = min(
        containerHeightPx * 0.28f,
        max(fontSp * density * 2.15f, 44f * density)
    )

    val startIdx = (floor(cursorVal).toInt() - 2).coerceIn(0, lines.lastIndex)
    val endIdx = (ceil(cursorVal).toInt() + 2).coerceIn(0, lines.lastIndex)

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        for (idx in startIdx..endIdx) {
            val line = lines[idx]
            val rel = idx - cursorVal
            val absRel = abs(rel)
            if (absRel > 1.85f) continue

            val isTargetActive = idx == resolvedTargetIndex && resolvedTargetIndex >= 0

            // Exact slot transparency rule:
            // Active line = 100% opaque (1.0f)
            // Previous line (rel == -1) = 80% transparent (0.20f)
            // Next line (rel == +1) = 60% transparent (0.40f)
            val baseSlotAlpha = when {
                rel < 0f && absRel <= 1f -> 1f - 0.80f * absRel
                rel >= 0f && absRel <= 1f -> 1f - 0.60f * absRel
                rel < -1f -> 0.20f * (1f - ((absRel - 1f) / 0.85f)).coerceIn(0f, 1f)
                else -> 0.40f * (1f - ((absRel - 1f) / 0.85f)).coerceIn(0f, 1f)
            }.coerceIn(0f, 1f)

            // In Pixelate mode, finished lines are never shown again once pixelated out.
            val hideFinishedInPixelate = animationStyle == ModernLyricAnimationStyle.PIXELATE &&
                ((resolvedTargetIndex >= 0 && idx < resolvedTargetIndex) ||
                    (resolvedTargetIndex < 0 && lastReachedActiveIdx >= 0 && idx <= lastReachedActiveIdx))

            val effectiveAlpha = if (hideFinishedInPixelate) {
                0f
            } else {
                (baseSlotAlpha * stageAlpha).coerceIn(0f, 1f)
            }

            if (effectiveAlpha <= 0.005f && !isTargetActive) continue

            val verticalY = rel * slotStepPx
            val horizontalX = when {
                !animationsEnabled -> 0f
                animationStyle == ModernLyricAnimationStyle.FLOW -> rel * containerWidthPx * 0.11f * effectiveIntensity
                else -> 0f
            }
            val tiltX = when {
                !animationsEnabled -> 0f
                animationStyle == ModernLyricAnimationStyle.CINEMATIC -> (-24f * rel * effectiveIntensity).coerceIn(-34f, 34f)
                else -> 0f
            }
            val slotScale = when {
                !animationsEnabled -> if (absRel < 0.5f) 1f else 0.82f
                animationStyle == ModernLyricAnimationStyle.CINEMATIC -> (1f - 0.16f * absRel).coerceIn(0.72f, 1f)
                animationStyle == ModernLyricAnimationStyle.FLOW -> (1f - 0.12f * absRel).coerceIn(0.78f, 1f)
                animationStyle == ModernLyricAnimationStyle.PIXELATE -> (1f - 0.14f * absRel).coerceIn(0.75f, 1f)
                animationStyle == ModernLyricAnimationStyle.MINIMAL -> (1f - 0.10f * absRel).coerceIn(0.80f, 1f)
                else -> 1f
            }
            val slotBlurPx = if (animationsEnabled &&
                animationStyle == ModernLyricAnimationStyle.CINEMATIC &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ) {
                (3.2f * absRel * effectiveIntensity).coerceIn(0f, 6f)
            } else {
                0f
            }

            val wordPairs = remember(idx, line, isSynced) {
                buildTimedWordPairsForLine(line, isSynced)
            }
            val useWordPairs = isTargetActive &&
                wordMode == ModernLyricWordMode.WORD_BY_WORD &&
                isSynced &&
                wordPairs.isNotEmpty()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(if (isTargetActive) 4f else (2f - absRel).coerceAtLeast(0f))
                    .then(
                        if (!isTargetActive && isSynced && onSeekToLine != null && line.text.isNotBlank()) {
                            Modifier.clickable { onSeekToLine(line.timeMs) }
                        } else {
                            Modifier
                        }
                    )
                    .graphicsLayer {
                        alpha = effectiveAlpha
                        translationY = verticalY
                        translationX = horizontalX
                        scaleX = slotScale
                        scaleY = slotScale
                        rotationX = tiltX
                        cameraDistance = 16f * density
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                        renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && slotBlurPx > 0.6f) {
                            BlurEffect(slotBlurPx, slotBlurPx, TileMode.Decal)
                        } else {
                            null
                        }
                    }
                    .then(if (isTargetActive) Modifier.testTag(activeTagName) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                if (useWordPairs) {
                    val activeAccentGlow = when (animationStyle) {
                        ModernLyricAnimationStyle.FLOW -> NeonMagenta
                        ModernLyricAnimationStyle.CINEMATIC -> NeonCyan
                        ModernLyricAnimationStyle.PIXELATE -> NeonCyan
                        ModernLyricAnimationStyle.MINIMAL -> Color.White.copy(alpha = 0.7f)
                    }
                    KineticCoupleWordLine(
                        words = wordPairs,
                        fullText = line.text,
                        clockProvider = clockProvider,
                        wordZoomEnabled = wordZoomEnabled,
                        neonStyle = neonStyle,
                        intensity = effectiveIntensity,
                        speed = effectiveSpeed,
                        animationsEnabled = animationsEnabled,
                        fontSp = fontSp,
                        fontFamily = SpaceGroteskFontFamily,
                        activeColor = NeonWhite,
                        inactiveColor = TurnedOffNeonTubeColor,
                        useNeonGradientBrush = animationStyle != ModernLyricAnimationStyle.MINIMAL,
                        neonGlowColor = activeAccentGlow
                    )
                } else {
                    KineticSingleLineText(
                        text = line.text,
                        animationStyle = animationStyle,
                        intensity = effectiveIntensity,
                        animationsEnabled = animationsEnabled,
                        fontSp = fontSp,
                        isPrimary = isTargetActive
                    )
                }
            }
        }

        // Pixelate exit animation: outgoing or last lyric shrinks, pixelates, and fades out cleanly.
        val snap = pixelExitSnapshot
        if (snap != null && animationStyle == ModernLyricAnimationStyle.PIXELATE && animationsEnabled) {
            PixelatingOutgoingLyric(
                snapshot = snap,
                widthPx = containerWidthPx,
                slotStepPx = slotStepPx,
                speed = effectiveSpeed,
                movingUpToPrevSlot = resolvedTargetIndex >= 0,
                onFinished = {
                    if (pixelExitSnapshot?.id == snap.id) {
                        pixelExitSnapshot = null
                    }
                }
            )
        }
    }
}

/**
 * Shared sliding 2-word focus zoom-in / zoom-out renderer for BOTH Modern Kinetic & Classic modes.
 * Focuses (1st & 2nd), then (2nd & 3rd), then (3rd & 4th), etc. on ONE single line with
 * average timing and zero word background halo.
 */
@Composable
fun KineticCoupleWordLine(
    words: List<LyricWord>,
    fullText: String,
    clockProvider: () -> Long,
    wordZoomEnabled: Boolean,
    neonStyle: ModernLyricNeonStyle,
    intensity: Float,
    speed: Float,
    animationsEnabled: Boolean,
    fontSp: Float,
    fontFamily: FontFamily = SpaceGroteskFontFamily,
    activeColor: Color = NeonWhite,
    inactiveColor: Color = TurnedOffNeonTubeColor,
    useNeonGradientBrush: Boolean = true,
    shadowColor: Color = Color(0xFF05070E).copy(alpha = 0.65f),
    neonGlowColor: Color = NeonCyan,
    modifier: Modifier = Modifier
) {
    val isRtl = remember(fullText) { containsRtlScript(fullText) }
    val tokens = remember(fullText, words) {
        val parsed = fullText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parsed.isNotEmpty()) parsed else words.map { it.text }
    }
    var activeStepIndex by remember(words, tokens) { mutableIntStateOf(if (words.isNotEmpty()) 0 else -1) }

    LaunchedEffect(words, animationsEnabled) {
        if (!animationsEnabled) {
            activeStepIndex = words.lastIndex
            return@LaunchedEffect
        }
        while (isActive) {
            withFrameNanos {
                val now = clockProvider()
                var idx = 0
                for (i in words.indices) {
                    if (now >= words[i].timeMs) idx = i else break
                }
                if (idx != activeStepIndex) {
                    activeStepIndex = idx
                }
            }
        }
    }

    val neonGradientBrush = remember(activeColor, neonGlowColor) {
        Brush.linearGradient(
            colors = listOf(Color.White, neonGlowColor, Color(0xFFD0A8FF), activeColor)
        )
    }

    val zoomDurationMs = (260f / speed.coerceIn(0.5f, 1.8f)).toInt().coerceIn(130, 420)
    val wordGapDp = (fontSp * 0.28f).coerceAtLeast(4f).dp

    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tokens.forEachIndexed { wIdx, tokenText ->
                if (wIdx > 0) {
                    Spacer(Modifier.width(wordGapDp))
                }
                val isCurrentWord = when {
                    !animationsEnabled -> true
                    tokens.size <= 1 -> activeStepIndex >= 0
                    else -> wIdx == activeStepIndex || wIdx == activeStepIndex + 1
                }
                val targetZoom = when {
                    !animationsEnabled -> 1.0f
                    isCurrentWord && wordZoomEnabled ->
                        (1.14f + (intensity - 0.5f).coerceIn(0f, 1f) * 0.04f).coerceIn(1.10f, 1.18f)
                    isCurrentWord -> 1.04f
                    wordZoomEnabled -> 0.88f
                    else -> 1.0f
                }
                val wordZoomScale by animateFloatAsState(
                    targetValue = targetZoom,
                    animationSpec = tween(durationMillis = zoomDurationMs, easing = FastOutSlowInEasing),
                    label = "kineticCoupleZoom"
                )

                val targetAlpha = when {
                    !animationsEnabled -> 1f
                    isCurrentWord -> 1f
                    else -> 0.40f
                }
                val wordAlpha by animateFloatAsState(
                    targetValue = targetAlpha,
                    animationSpec = tween(durationMillis = zoomDurationMs, easing = FastOutSlowInEasing),
                    label = "kineticCoupleAlpha"
                )

                val wordShadow = if (isCurrentWord && animationsEnabled && useNeonGradientBrush) {
                    val glowTint = if (neonStyle == ModernLyricNeonStyle.FLICKER) NeonMagenta else neonGlowColor
                    Shadow(
                        color = glowTint.copy(alpha = (0.72f * intensity).coerceIn(0.28f, 0.92f)),
                        offset = Offset.Zero,
                        blurRadius = (if (neonStyle == ModernLyricNeonStyle.FLICKER) 24f else 18f) * intensity
                    )
                } else {
                    Shadow(
                        color = shadowColor,
                        offset = Offset(0f, 2f),
                        blurRadius = 6f
                    )
                }

                val wordStyle = if (isCurrentWord && animationsEnabled && useNeonGradientBrush) {
                    TextStyle(
                        brush = neonGradientBrush,
                        fontFamily = fontFamily,
                        fontSize = fontSp.sp,
                        lineHeight = (fontSp * 1.20f).sp,
                        fontWeight = FontWeight.Black,
                        textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
                        shadow = wordShadow
                    )
                } else {
                    TextStyle(
                        color = if (isCurrentWord || !animationsEnabled) activeColor else inactiveColor,
                        fontFamily = fontFamily,
                        fontSize = fontSp.sp,
                        lineHeight = (fontSp * 1.20f).sp,
                        fontWeight = if (isCurrentWord) FontWeight.Black else FontWeight.SemiBold,
                        textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
                        shadow = wordShadow
                    )
                }

                Text(
                    text = tokenText,
                    style = wordStyle,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .zIndex(if (isCurrentWord) 2f else 0f)
                        .testTag("kinetic_word_$wIdx")
                        .graphicsLayer {
                            alpha = wordAlpha
                            scaleX = wordZoomScale
                            scaleY = wordZoomScale
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                        }
                )
            }
        }
    }
}

@Composable
private fun KineticSingleLineText(
    text: String,
    animationStyle: ModernLyricAnimationStyle,
    intensity: Float,
    animationsEnabled: Boolean,
    fontSp: Float,
    isPrimary: Boolean
) {
    val isRtl = remember(text) { containsRtlScript(text) }
    val brush = remember(animationStyle) {
        when (animationStyle) {
            ModernLyricAnimationStyle.FLOW -> Brush.linearGradient(
                colors = listOf(NeonCyan, NeonWhite, NeonViolet, NeonMagenta)
            )
            ModernLyricAnimationStyle.CINEMATIC -> Brush.linearGradient(
                colors = listOf(NeonWhite, Color(0xFFD8F7FF), Color(0xFFE7DBFF), NeonWhite)
            )
            ModernLyricAnimationStyle.PIXELATE,
            ModernLyricAnimationStyle.MINIMAL -> Brush.linearGradient(
                colors = listOf(NeonWhite, NeonWhite)
            )
        }
    }

    val shadow = when {
        !animationsEnabled -> Shadow(color = Color.Black.copy(alpha = 0.72f), offset = Offset(0f, 2f), blurRadius = 8f)
        animationStyle == ModernLyricAnimationStyle.CINEMATIC && isPrimary -> Shadow(
            color = NeonCyan.copy(alpha = (0.48f * intensity).coerceIn(0.14f, 0.75f)),
            offset = Offset(0f, 4f),
            blurRadius = 20f * intensity
        )
        animationStyle == ModernLyricAnimationStyle.FLOW && isPrimary -> Shadow(
            color = NeonViolet.copy(alpha = (0.44f * intensity).coerceIn(0.14f, 0.72f)),
            offset = Offset(0f, 3f),
            blurRadius = 16f * intensity
        )
        else -> Shadow(
            color = Color.Black.copy(alpha = 0.75f),
            offset = Offset(0f, 2f),
            blurRadius = 8f
        )
    }

    val style = if (isPrimary && animationsEnabled && animationStyle != ModernLyricAnimationStyle.MINIMAL) {
        TextStyle(
            brush = brush,
            fontFamily = OutfitFontFamily,
            fontSize = fontSp.sp,
            lineHeight = (fontSp * 1.20f).sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
            shadow = shadow
        )
    } else {
        TextStyle(
            color = NeonWhite,
            fontFamily = OutfitFontFamily,
            fontSize = fontSp.sp,
            lineHeight = (fontSp * 1.20f).sp,
            fontWeight = if (isPrimary) FontWeight.ExtraBold else FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
            shadow = shadow
        )
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        Text(
            text = text,
            style = style,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PixelatingOutgoingLyric(
    snapshot: PixelExitSnapshot,
    widthPx: Float,
    slotStepPx: Float,
    speed: Float,
    movingUpToPrevSlot: Boolean,
    onFinished: () -> Unit
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current.density
    val progress = remember(snapshot.id) { Animatable(0f) }

    LaunchedEffect(snapshot.id, speed) {
        progress.snapTo(0f)
        val durationMs = (540f / speed.coerceIn(0.5f, 1.8f)).toInt().coerceIn(280, 900)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = durationMs, easing = PixelExitEase)
        )
        onFinished()
    }

    val rasterizedBitmap = remember(snapshot.id, snapshot.text, snapshot.fontSp, widthPx.roundToInt()) {
        val w = widthPx.roundToInt().coerceIn(1, 2048)
        val isRtl = containsRtlScript(snapshot.text)
        val layout = textMeasurer.measure(
            text = AnnotatedString(snapshot.text),
            style = TextStyle(
                color = NeonWhite,
                fontFamily = OutfitFontFamily,
                fontSize = snapshot.fontSp.sp,
                lineHeight = (snapshot.fontSp * 1.20f).sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content
            ),
            maxLines = 1,
            softWrap = false
        )
        val bmpW = layout.size.width.coerceIn(2, w)
        val bmpH = layout.size.height.coerceIn(2, (snapshot.fontSp * density * 2.4f).roundToInt().coerceAtLeast(48))
        runCatching {
            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            val composeCanvas = androidx.compose.ui.graphics.Canvas(canvas)
            val drawScope = androidx.compose.ui.graphics.drawscope.CanvasDrawScope()
            drawScope.draw(
                density = androidx.compose.ui.unit.Density(density),
                layoutDirection = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                canvas = composeCanvas,
                size = androidx.compose.ui.geometry.Size(bmpW.toFloat(), bmpH.toFloat())
            ) {
                drawText(
                    textLayoutResult = layout,
                    color = NeonWhite,
                    shadow = Shadow(
                        color = NeonCyan.copy(alpha = 0.45f),
                        offset = Offset.Zero,
                        blurRadius = 6f
                    )
                )
            }
            bmp
        }.getOrNull()
    }

    val pixelPaint = remember {
        Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
        }
    }

    val p = progress.value.coerceIn(0f, 1f)
    val scale = (1f - 0.46f * p).coerceIn(0.45f, 1f)
    val alphaOut = (1f - p).coerceIn(0f, 1f).pow(1.1f)
    val shiftY = if (movingUpToPrevSlot) -slotStepPx * 0.72f * p else -slotStepPx * 0.25f * p
    val blockSize = (1f + 22f * p.pow(1.15f)).roundToInt().coerceIn(1, 24)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height((snapshot.fontSp * 2.2f).dp)
            .zIndex(5f)
            .graphicsLayer {
                translationY = shiftY
                scaleX = scale
                scaleY = scale
            }
            .testTag("modern_pixelate_outgoing_lyric")
    ) {
        val bmp = rasterizedBitmap ?: return@Canvas
        if (alphaOut <= 0.01f || size.width <= 1f || size.height <= 1f) return@Canvas

        val downW = (bmp.width / blockSize).coerceAtLeast(2)
        val downH = (bmp.height / blockSize).coerceAtLeast(2)
        val pixelated = if (blockSize <= 1) {
            bmp
        } else {
            runCatching { Bitmap.createScaledBitmap(bmp, downW, downH, false) }.getOrNull() ?: bmp
        }

        val left = ((size.width - bmp.width) * 0.5f).roundToInt()
        val top = ((size.height - bmp.height) * 0.5f).roundToInt()
        val dst = Rect(left, top, left + bmp.width, top + bmp.height)
        pixelPaint.alpha = (alphaOut * 255f).roundToInt().coerceIn(0, 255)
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawBitmap(pixelated, null, dst, pixelPaint)
        }
        if (pixelated !== bmp) {
            pixelated.recycle()
        }
    }
}
