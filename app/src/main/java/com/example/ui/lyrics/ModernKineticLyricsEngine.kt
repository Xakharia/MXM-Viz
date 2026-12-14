package com.example.ui.lyrics

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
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
import androidx.compose.ui.layout.layout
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
import androidx.compose.ui.unit.Constraints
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
import com.example.model.WordZoomLevel
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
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

const val FOUR_WORD_GROUP_SIZE = 4

@Immutable
data class FourWordGroup(
    val groupIndex: Int,
    val startWordIndex: Int,
    val endWordIndexInclusive: Int
) {
    val wordCount: Int get() = (endWordIndexInclusive - startWordIndex + 1).coerceAtLeast(0)
}

@Immutable
data class FourWordFocusSnapshot(
    val activeWordIndex: Int,
    val activeGroupIndex: Int,
    val groupWeights: FloatArray
)

fun easeInOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) {
        4f * x * x * x
    } else {
        val f = -2f * x + 2f
        1f - (f * f * f) * 0.5f
    }
}

/**
 * Splits a timed lyric line into consecutive groups of up to [FOUR_WORD_GROUP_SIZE] words.
 * A shorter final group is preserved cleanly when word count is not divisible by 4.
 */
fun buildFourWordGroups(words: List<LyricWord>): List<FourWordGroup> {
    if (words.isEmpty()) return emptyList()
    val groups = ArrayList<FourWordGroup>((words.size + FOUR_WORD_GROUP_SIZE - 1) / FOUR_WORD_GROUP_SIZE)
    var start = 0
    var groupIdx = 0
    while (start < words.size) {
        val end = min(start + FOUR_WORD_GROUP_SIZE - 1, words.lastIndex)
        groups.add(
            FourWordGroup(
                groupIndex = groupIdx,
                startWordIndex = start,
                endWordIndexInclusive = end
            )
        )
        start += FOUR_WORD_GROUP_SIZE
        groupIdx++
    }
    return groups
}

private fun resolvedWordSlotEndMs(words: List<LyricWord>, index: Int): Long {
    val start = words[index].timeMs
    return if (index < words.lastIndex) {
        max(start + 60L, words[index + 1].timeMs)
    } else {
        max(start + 140L, words[index].endTimeMs)
    }
}

/**
 * Computes continuous 0..1 focus weights for every word in [group] at [nowMs].
 * Adjacent transitions use symmetric [easeInOutCubic] overlap windows around word boundaries
 * so the outgoing word zooms out in lockstep as the incoming word zooms in (zero jumps).
 */
fun computeFourWordFocusWeightsForGroup(
    words: List<LyricWord>,
    group: FourWordGroup,
    nowMs: Long,
    speed: Float = 1.0f
): FloatArray {
    val count = group.wordCount
    if (count <= 0 || words.isEmpty()) return FloatArray(0)
    val safeSpeed = speed.coerceIn(0.5f, 1.8f)

    return FloatArray(count) { localIdx ->
        val globalIdx = group.startWordIndex + localIdx
        if (globalIdx !in words.indices) return@FloatArray 0f

        val wStart = words[globalIdx].timeMs
        val wEnd = resolvedWordSlotEndMs(words, globalIdx)
        val slotDur = (wEnd - wStart).coerceAtLeast(60L)

        // Entry overlap window
        val entryStart: Long
        val entryEnd: Long
        if (globalIdx == 0) {
            val leadIn = min((slotDur * 0.16f).toLong(), 45L).coerceAtLeast(12L)
            val riseDur = min((slotDur * 0.42f).toLong(), (120f / safeSpeed).toLong()).coerceAtLeast(24L)
            entryStart = wStart - leadIn
            entryEnd = min(wEnd - 20L, wStart + riseDur).coerceAtLeast(entryStart + 16L)
        } else {
            val prevStart = words[globalIdx - 1].timeMs
            val prevDur = (wStart - prevStart).coerceAtLeast(60L)
            val maxSafeHalf = min(prevDur, slotDur) * 0.46f
            val targetHalf = (min(prevDur, slotDur) * 0.38f / safeSpeed).coerceAtLeast(16f)
            val half = min(maxSafeHalf, min(targetHalf, 165f)).toLong().coerceAtLeast(8L)
            entryStart = wStart - half
            entryEnd = wStart + half
        }

        // Exit overlap window
        val exitStart: Long
        val exitEnd: Long
        if (globalIdx == words.lastIndex) {
            val tailDur = min((slotDur * 0.36f).toLong(), (150f / safeSpeed).toLong()).coerceAtLeast(24L)
            exitStart = max(entryEnd, wEnd - tailDur)
            exitEnd = max(exitStart + 16L, wEnd)
        } else {
            val nextEnd = resolvedWordSlotEndMs(words, globalIdx + 1)
            val nextDur = (nextEnd - wEnd).coerceAtLeast(60L)
            val maxSafeHalf = min(slotDur, nextDur) * 0.46f
            val targetHalf = (min(slotDur, nextDur) * 0.38f / safeSpeed).coerceAtLeast(16f)
            val half = min(maxSafeHalf, min(targetHalf, 165f)).toLong().coerceAtLeast(8L)
            exitStart = max(entryEnd, wEnd - half)
            exitEnd = wEnd + half
        }

        when {
            nowMs <= entryStart -> 0f
            nowMs < entryEnd -> {
                val p = (nowMs - entryStart).toFloat() / (entryEnd - entryStart).coerceAtLeast(1L).toFloat()
                easeInOutCubic(p)
            }
            nowMs <= exitStart -> 1f
            nowMs < exitEnd -> {
                val p = (nowMs - exitStart).toFloat() / (exitEnd - exitStart).coerceAtLeast(1L).toFloat()
                1f - easeInOutCubic(p)
            }
            else -> 0f
        }.coerceIn(0f, 1f)
    }
}

/**
 * Computes continuous 0..1 "already sung in active group" weights so previous words remain zoomed
 * while their visual prominence fades seamlessly after their exit overlap window.
 */
fun computeFourWordPastWeightsForGroup(
    words: List<LyricWord>,
    group: FourWordGroup,
    nowMs: Long,
    speed: Float = 1.0f
): FloatArray {
    val count = group.wordCount
    if (count <= 0 || words.isEmpty()) return FloatArray(0)
    val safeSpeed = speed.coerceIn(0.5f, 1.8f)

    return FloatArray(count) { localIdx ->
        val globalIdx = group.startWordIndex + localIdx
        if (globalIdx !in words.indices) return@FloatArray 0f

        val wStart = words[globalIdx].timeMs
        val wEnd = resolvedWordSlotEndMs(words, globalIdx)
        val slotDur = (wEnd - wStart).coerceAtLeast(60L)

        val entryEnd = if (globalIdx == 0) {
            val leadIn = min((slotDur * 0.16f).toLong(), 45L).coerceAtLeast(12L)
            val riseDur = min((slotDur * 0.42f).toLong(), (120f / safeSpeed).toLong()).coerceAtLeast(24L)
            min(wEnd - 20L, wStart + riseDur).coerceAtLeast((wStart - leadIn) + 16L)
        } else {
            val prevStart = words[globalIdx - 1].timeMs
            val prevDur = (wStart - prevStart).coerceAtLeast(60L)
            val maxSafeHalf = min(prevDur, slotDur) * 0.46f
            val targetHalf = (min(prevDur, slotDur) * 0.38f / safeSpeed).coerceAtLeast(16f)
            val half = min(maxSafeHalf, min(targetHalf, 165f)).toLong().coerceAtLeast(8L)
            wStart + half
        }

        val exitStart: Long
        val exitEnd: Long
        if (globalIdx == words.lastIndex) {
            val tailDur = min((slotDur * 0.36f).toLong(), (150f / safeSpeed).toLong()).coerceAtLeast(24L)
            exitStart = max(entryEnd, wEnd - tailDur)
            exitEnd = max(exitStart + 16L, wEnd)
        } else {
            val nextEnd = resolvedWordSlotEndMs(words, globalIdx + 1)
            val nextDur = (nextEnd - wEnd).coerceAtLeast(60L)
            val maxSafeHalf = min(slotDur, nextDur) * 0.46f
            val targetHalf = (min(slotDur, nextDur) * 0.38f / safeSpeed).coerceAtLeast(16f)
            val half = min(maxSafeHalf, min(targetHalf, 165f)).toLong().coerceAtLeast(8L)
            exitStart = max(entryEnd, wEnd - half)
            exitEnd = wEnd + half
        }

        when {
            nowMs <= exitStart -> 0f
            nowMs < exitEnd -> {
                val p = (nowMs - exitStart).toFloat() / (exitEnd - exitStart).coerceAtLeast(1L).toFloat()
                easeInOutCubic(p)
            }
            else -> 1f
        }.coerceIn(0f, 1f)
    }
}

fun computeFourWordFocusState(
    words: List<LyricWord>,
    groups: List<FourWordGroup>,
    nowMs: Long,
    speed: Float = 1.0f
): FourWordFocusSnapshot {
    if (words.isEmpty() || groups.isEmpty()) {
        return FourWordFocusSnapshot(
            activeWordIndex = -1,
            activeGroupIndex = 0,
            groupWeights = FloatArray(0)
        )
    }
    var activeWordIdx = 0
    for (i in words.indices) {
        if (nowMs >= words[i].timeMs) {
            activeWordIdx = i
        } else {
            break
        }
    }
    val activeGroupIdx = (activeWordIdx / FOUR_WORD_GROUP_SIZE).coerceIn(0, groups.lastIndex)
    val weights = computeFourWordFocusWeightsForGroup(
        words = words,
        group = groups[activeGroupIdx],
        nowMs = nowMs,
        speed = speed
    )
    return FourWordFocusSnapshot(
        activeWordIndex = activeWordIdx,
        activeGroupIndex = activeGroupIdx,
        groupWeights = weights
    )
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

/**
 * Smoothly interpolated gap multiplier in `fontSp` units between two adjacent words in a 4-word group.
 */
fun computeFourWordGapSpFactor(
    pairPeakFocus: Float,
    wordZoomEnabled: Boolean,
    zoomLevel: WordZoomLevel,
    wordGapScale: Float
): Float {
    val safeGapScale = wordGapScale.coerceIn(0.5f, 2.5f)
    val focus = pairPeakFocus.coerceIn(0f, 1f)
    if (!wordZoomEnabled) {
        val base = 0.34f + (0.44f - 0.34f) * focus
        return base * safeGapScale
    }
    val restingFactor = 0.36f
    val activeFactor = 0.64f + 0.14f * (zoomLevel.activeScale - 1.4f).coerceAtLeast(0f)
    return (restingFactor + (activeFactor - restingFactor) * focus) * safeGapScale
}

@Immutable
data class WordWindowLayoutPlan(
    val scales: FloatArray,
    val gapsPx: FloatArray
)

/**
 * Computes per-word scales and inter-word gap widths for a 4-word group using continuous [focusWeights].
 * - Active sung word eases smoothly toward [wordZoomLevel.activeScale] (`2x`/`3x`/`4x`)
 * - While transitioning between words, outgoing and incoming scales/gaps crossfade continuously
 * - Non-focused words smoothly zoom out first if needed so no word ever overlaps or clips off-screen
 */
fun computeFourWordGroupScalesAndGaps(
    wordWidthsPx: FloatArray,
    maxWordHeightPx: Float,
    focusWeights: FloatArray,
    maxWidthPx: Float,
    maxHeightPx: Float,
    fontSp: Float,
    density: Float,
    wordZoomEnabled: Boolean,
    wordZoomLevel: WordZoomLevel,
    wordGapScale: Float,
    pastWeights: FloatArray = FloatArray(0)
): WordWindowLayoutPlan {
    val n = wordWidthsPx.size
    if (n == 0) return WordWindowLayoutPlan(FloatArray(0), FloatArray(0))

    val restingDesired = if (wordZoomEnabled) wordZoomLevel.inactiveScale else 0.94f
    val activeDesired = if (wordZoomEnabled) wordZoomLevel.activeScale else 1.10f

    // Past + active sung words retain zoomed scale; future resting words stay at restingDesired.
    val zoomWeights = FloatArray(n) { i ->
        val f = focusWeights.getOrElse(i) { 0f }.coerceIn(0f, 1f)
        val p = pastWeights.getOrElse(i) { 0f }.coerceIn(0f, 1f)
        (f + p).coerceIn(0f, 1f)
    }

    val scales = FloatArray(n) { i ->
        restingDesired + (activeDesired - restingDesired) * zoomWeights[i]
    }

    // Respect vertical height bounds cleanly while preserving zoom ratio across words
    if (maxHeightPx > 0f && maxWordHeightPx > 0f) {
        val maxAllowedScaleH = ((maxHeightPx * 0.94f) / maxWordHeightPx).coerceAtLeast(0.25f)
        if (activeDesired > maxAllowedScaleH) {
            val heightRatio = (maxAllowedScaleH / activeDesired).coerceIn(0.22f, 1f)
            for (i in 0 until n) scales[i] *= heightRatio
        }
        for (i in 0 until n) {
            scales[i] = min(scales[i], maxAllowedScaleH)
        }
    }

    val gapsPx = FloatArray((n - 1).coerceAtLeast(0)) { i ->
        val pairPeak = max(zoomWeights[i], zoomWeights[i + 1]).coerceIn(0f, 1f)
        fontSp * density * computeFourWordGapSpFactor(
            pairPeakFocus = pairPeak,
            wordZoomEnabled = wordZoomEnabled,
            zoomLevel = wordZoomLevel,
            wordGapScale = wordGapScale
        )
    }

    if (maxWidthPx <= 0f) {
        return WordWindowLayoutPlan(scales, gapsPx)
    }

    val safeWidth = (maxWidthPx * 0.95f).coerceAtLeast(16f)
    var totalGaps = 0f
    for (g in gapsPx) totalGaps += g

    var currentWordsW = 0f
    for (i in 0 until n) currentWordsW += wordWidthsPx[i] * scales[i]
    if (currentWordsW + totalGaps <= safeWidth) {
        return WordWindowLayoutPlan(scales, gapsPx)
    }

    // Step 1: Smoothly zoom out un-sung resting words first so zoomed sung/past words keep prominence
    var focusedPartW = 0f
    var otherPartW = 0f
    for (i in 0 until n) {
        val wordScaledW = wordWidthsPx[i] * scales[i]
        val w = zoomWeights[i]
        focusedPartW += wordScaledW * w
        otherPartW += wordScaledW * (1f - w)
    }
    if (otherPartW > 0.001f) {
        val availForOthers = safeWidth - focusedPartW - totalGaps
        val otherShrink = (availForOthers / otherPartW).coerceIn(0.28f, 1f)
        for (i in 0 until n) {
            val w = zoomWeights[i]
            val mul = w + (1f - w) * otherShrink
            scales[i] *= mul
        }
    }

    // Step 2: Recompute after zooming out others; trim excess gap first if needed, then uniform scale
    var postWordsW = 0f
    for (i in 0 until n) postWordsW += wordWidthsPx[i] * scales[i]
    if (postWordsW + totalGaps > safeWidth) {
        if (totalGaps > safeWidth * 0.28f) {
            val gapCap = (safeWidth * 0.28f / totalGaps).coerceIn(0.40f, 1f)
            for (i in gapsPx.indices) gapsPx[i] *= gapCap
            totalGaps = 0f
            for (g in gapsPx) totalGaps += g
        }
        val wordsBudget = (safeWidth - totalGaps).coerceAtLeast(safeWidth * 0.40f)
        if (postWordsW > wordsBudget && postWordsW > 0f) {
            val finalFit = (wordsBudget / postWordsW).coerceIn(0.20f, 1f)
            for (i in 0 until n) scales[i] *= finalFit
        }
    }

    // Step 3: Ironclad final check so row width <= safeWidth even in ultra-narrow viewports
    var finalTotalW = totalGaps
    for (i in 0 until n) finalTotalW += wordWidthsPx[i] * scales[i]
    if (finalTotalW > safeWidth && finalTotalW > 0f) {
        val clampFactor = (safeWidth / finalTotalW).coerceIn(0.05f, 1f)
        for (i in 0 until n) scales[i] *= clampFactor
        for (i in gapsPx.indices) gapsPx[i] *= clampFactor
    }

    return WordWindowLayoutPlan(scales, gapsPx)
}

/**
 * Determines the largest font size (<= [targetBaseSp]) so that EVERY 4-word group across all lines,
 * at any zoom level ([wordZoomLevel]) and gap ([wordGapScale]), fits within [maxWidthPx] and [maxHeightPx]
 * even when previously sung words in the active group stay zoomed in.
 */
fun computeFittedFourWordFontSp(
    allTexts: List<String>,
    maxWidthPx: Float,
    maxHeightPx: Float,
    targetBaseSp: Float,
    wordZoomEnabled: Boolean,
    wordZoomLevel: WordZoomLevel,
    wordGapScale: Float,
    density: Float = 1f,
    minSp: Float = 7f,
    measureWord: (word: String, fontSizeSp: Float) -> Pair<Float, Float>
): Float {
    val groupChunks = allTexts.asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .flatMap { line ->
            line.split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .chunked(FOUR_WORD_GROUP_SIZE)
                .asSequence()
        }
        .filter { it.isNotEmpty() }
        .toList()

    if (groupChunks.isEmpty() || maxWidthPx <= 12f || maxHeightPx <= 12f) {
        return targetBaseSp.coerceAtLeast(minSp)
    }

    val safeWidth = (maxWidthPx * 0.95f).coerceAtLeast(8f)
    val safeHeight = (maxHeightPx * 0.94f).coerceAtLeast(8f)
    val activeScale = if (wordZoomEnabled) wordZoomLevel.activeScale else 1.10f
    val inactiveScale = if (wordZoomEnabled) wordZoomLevel.inactiveScale else 0.94f
    val allowedOtherScale = min(inactiveScale, 0.72f)

    fun allGroupsFitAt(sp: Float): Boolean {
        val cache = HashMap<String, Pair<Float, Float>>(64)
        for (chunk in groupChunks) {
            var maxWordH = 0f
            val wordWidths = FloatArray(chunk.size)
            for (i in chunk.indices) {
                val measured = cache.getOrPut(chunk[i]) { measureWord(chunk[i], sp) }
                wordWidths[i] = measured.first
                if (measured.second > maxWordH) maxWordH = measured.second
            }
            if (maxWordH * activeScale > safeHeight) return false

            for (activePos in chunk.indices) {
                var rowWidth = 0f
                for (i in chunk.indices) {
                    val s = if (i <= activePos) activeScale else allowedOtherScale
                    rowWidth += wordWidths[i] * s
                    if (i > 0) {
                        val isZoomedNeighbor = (i - 1 <= activePos) || (i <= activePos)
                        val gapSpFactor = computeFourWordGapSpFactor(
                            pairPeakFocus = if (isZoomedNeighbor) 1f else 0f,
                            wordZoomEnabled = wordZoomEnabled,
                            zoomLevel = wordZoomLevel,
                            wordGapScale = wordGapScale
                        )
                        rowWidth += sp * density * gapSpFactor
                    }
                }
                if (rowWidth > safeWidth) return false
            }
        }
        return true
    }

    val upper = targetBaseSp.coerceAtLeast(minSp)
    if (allGroupsFitAt(upper)) return upper

    var lo = minSp.coerceAtMost(upper)
    var hi = upper
    repeat(14) {
        val mid = (lo + hi) * 0.5f
        if (allGroupsFitAt(mid)) lo = mid else hi = mid
    }
    return lo.coerceIn(minSp.coerceAtMost(upper), upper)
}

@Composable
fun rememberFittedFourWordFontSp(
    allLines: List<LyricLine>,
    fallbackText: String = "",
    maxWidthPx: Float,
    maxHeightPx: Float,
    targetBaseSp: Float,
    fontFamily: FontFamily,
    wordZoomEnabled: Boolean,
    wordZoomLevel: WordZoomLevel,
    wordGapScale: Float,
    minSp: Float = 7f
): Float {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current.density
    val widthBucket = (maxWidthPx / 4f).roundToInt()
    val heightBucket = (maxHeightPx / 4f).roundToInt()

    val candidateTexts = remember(allLines, fallbackText) {
        val list = ArrayList<String>(allLines.size + 1)
        allLines.forEach { if (it.text.isNotBlank()) list.add(it.text.trim()) }
        if (fallbackText.isNotBlank()) list.add(fallbackText.trim())
        list
    }

    return remember(
        candidateTexts,
        widthBucket,
        heightBucket,
        targetBaseSp,
        fontFamily,
        wordZoomEnabled,
        wordZoomLevel,
        wordGapScale,
        density,
        minSp
    ) {
        computeFittedFourWordFontSp(
            allTexts = candidateTexts,
            maxWidthPx = maxWidthPx,
            maxHeightPx = maxHeightPx,
            targetBaseSp = targetBaseSp,
            wordZoomEnabled = wordZoomEnabled,
            wordZoomLevel = wordZoomLevel,
            wordGapScale = wordGapScale,
            density = density,
            minSp = minSp
        ) { word, candidateSp ->
            val result = textMeasurer.measure(
                text = AnnotatedString(word),
                style = TextStyle(
                    fontFamily = fontFamily,
                    fontSize = candidateSp.sp,
                    lineHeight = (candidateSp * 1.20f).sp,
                    fontWeight = FontWeight.Black
                ),
                softWrap = false,
                maxLines = 1
            )
            result.size.width.toFloat() to result.size.height.toFloat()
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
    wordZoomLevel: WordZoomLevel = WordZoomLevel.ZOOM_2X,
    wordGapScale: Float = 1.0f,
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
        val availSingleLineHeightPx = (heightPx * 0.34f).coerceAtLeast(24f)

        val fittedFontSp = if (wordMode == ModernLyricWordMode.WORD_BY_WORD && isSynced) {
            rememberFittedFourWordFontSp(
                allLines = lines,
                maxWidthPx = availLineWidthPx,
                maxHeightPx = availSingleLineHeightPx,
                targetBaseSp = targetBaseSp,
                fontFamily = OutfitFontFamily,
                wordZoomEnabled = wordZoomEnabled && animationsEnabled,
                wordZoomLevel = wordZoomLevel,
                wordGapScale = wordGapScale
            )
        } else {
            rememberFittedSingleLineFontSp(
                allLines = lines,
                maxWidthPx = availLineWidthPx,
                maxHeightPx = availSingleLineHeightPx,
                targetBaseSp = targetBaseSp,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.ExtraBold,
                zoomHeadroom = 1.05f
            )
        }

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

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = lineHorizontalPadDp, vertical = 12.dp)
                        .graphicsLayer {
                            translationX = dragFracX * widthPx
                            translationY = dragFracY * heightPx
                        }
                        .then(dragModifier)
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
                        wordZoomLevel = wordZoomLevel,
                        wordGapScale = wordGapScale,
                        neonStyle = neonStyle,
                        intensity = intensity,
                        speed = speed,
                        animationsEnabled = animationsEnabled,
                        fontSp = fittedFontSp,
                        containerWidthPx = availLineWidthPx,
                        containerHeightPx = heightPx,
                        activeTagName = "modern_kinetic_active_line",
                        onSeekToLine = onSeekToLine,
                        onDoubleTapText = if (doubleTapStyleEnabled && onDoubleTapLyric != null) ({ currentOnDoubleTap?.invoke() }) else null
                    )
                }
            }
        }
    }
}

/**
 * Background-free Modern Kinetic overlay for Visualizer & Car Dashboard screens.
 * Supports smooth scrolling across lines, 4-word group fit & overlap zoom, drag & drop, and double-tap style switching.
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
    wordZoomLevel: WordZoomLevel = WordZoomLevel.ZOOM_2X,
    wordGapScale: Float = 1.0f,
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
        val availSingleLineHeightPx = (heightPx * 0.32f).coerceAtLeast(22f)

        val fittedFontSp = if (wordMode == ModernLyricWordMode.WORD_BY_WORD && isSynced) {
            rememberFittedFourWordFontSp(
                allLines = lines,
                maxWidthPx = availLineWidthPx,
                maxHeightPx = availSingleLineHeightPx,
                targetBaseSp = targetBaseSp,
                fontFamily = OutfitFontFamily,
                wordZoomEnabled = wordZoomEnabled && animationsEnabled,
                wordZoomLevel = wordZoomLevel,
                wordGapScale = wordGapScale
            )
        } else {
            rememberFittedSingleLineFontSp(
                allLines = lines,
                maxWidthPx = availLineWidthPx,
                maxHeightPx = availSingleLineHeightPx,
                targetBaseSp = targetBaseSp,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.ExtraBold,
                zoomHeadroom = 1.05f
            )
        }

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

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = dragFracX * widthPx
                    translationY = dragFracY * heightPx
                }
                .padding(horizontal = horizontalPadDp, vertical = if (compact) 6.dp else 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .wrapContentSize()
                    .then(dragModifier)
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
                    wordZoomLevel = wordZoomLevel,
                    wordGapScale = wordGapScale,
                    neonStyle = neonStyle,
                    intensity = intensity,
                    speed = speed,
                    animationsEnabled = animationsEnabled,
                    fontSp = fittedFontSp,
                    containerWidthPx = availLineWidthPx,
                    containerHeightPx = heightPx,
                    activeTagName = "modern_kinetic_overlay_active_line",
                    onSeekToLine = null,
                    onDoubleTapText = if (doubleTapStyleEnabled && onDoubleTapLyric != null) ({ currentOnDoubleTap?.invoke() }) else null
                )
            }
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
    wordZoomLevel: WordZoomLevel,
    wordGapScale: Float,
    neonStyle: ModernLyricNeonStyle,
    intensity: Float,
    speed: Float,
    animationsEnabled: Boolean,
    fontSp: Float,
    containerWidthPx: Float,
    containerHeightPx: Float,
    activeTagName: String,
    onSeekToLine: ((Long) -> Unit)?,
    onDoubleTapText: (() -> Unit)? = null
) {
    if (lines.isEmpty()) return

    val effectiveSpeed = speed.coerceIn(0.5f, 1.8f)
    val effectiveIntensity = intensity.coerceIn(0.2f, 1.5f)
    val scrollDurMs = (540f / effectiveSpeed).toInt().coerceIn(240, 920)
    val density = LocalDensity.current.density

    val resolvedTargetIndex = activeIndex.coerceIn(-1, lines.lastIndex)
    val transitionAnim = remember { Animatable(1f) }

    var displayLineIdx by remember(lines) { mutableIntStateOf(resolvedTargetIndex) }
    var outgoingLineIdx by remember(lines) { mutableIntStateOf(-1) }
    var lastObservedActiveIdx by remember(lines) { mutableIntStateOf(resolvedTargetIndex) }
    var pixelExitSnapshot by remember(lines) { mutableStateOf<PixelExitSnapshot?>(null) }
    var pixelExitTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(resolvedTargetIndex, animationStyle, animationsEnabled, effectiveSpeed) {
        val prevIdx = lastObservedActiveIdx
        lastObservedActiveIdx = resolvedTargetIndex

        if (resolvedTargetIndex < 0) {
            displayLineIdx = -1
            outgoingLineIdx = -1
            pixelExitSnapshot = null
            transitionAnim.snapTo(1f)
            return@LaunchedEffect
        }

        if (prevIdx >= 0 && prevIdx != resolvedTargetIndex) {
            if (animationsEnabled && animationStyle == ModernLyricAnimationStyle.PIXELATE) {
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
                outgoingLineIdx = -1
            } else {
                pixelExitSnapshot = null
                outgoingLineIdx = if (animationsEnabled) prevIdx else -1
            }
            displayLineIdx = resolvedTargetIndex

            if (!animationsEnabled) {
                outgoingLineIdx = -1
                transitionAnim.snapTo(1f)
            } else {
                val seqDurMs = (360f / effectiveSpeed).toInt().coerceIn(200, 620)
                transitionAnim.snapTo(0f)
                transitionAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = seqDurMs, easing = LinearEasing)
                )
                outgoingLineIdx = -1
            }
        } else {
            displayLineIdx = resolvedTargetIndex
            outgoingLineIdx = -1
            if (animationStyle != ModernLyricAnimationStyle.PIXELATE) {
                pixelExitSnapshot = null
            }
            transitionAnim.snapTo(1f)
        }
    }

    val stageAlpha by animateFloatAsState(
        targetValue = if (resolvedTargetIndex >= 0) 1f else 0f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "kineticStageVisibilityAlpha"
    )

    val zoomHeightFactor = if (wordMode == ModernLyricWordMode.WORD_BY_WORD && wordZoomEnabled && animationsEnabled) {
        1.30f + wordZoomLevel.activeScale * 0.58f
    } else {
        2.15f
    }
    val slotStepPx = min(
        containerHeightPx * 0.34f,
        max(fontSp * density * zoomHeightFactor, 48f * density)
    )

    // Sequential gate: outgoing sentence finishes moving up and fading out by 0.45f before next appears.
    val phase = transitionAnim.value.coerceIn(0f, 1f)
    val exitCutoff = 0.45f

    Box(
        modifier = Modifier.wrapContentSize(),
        contentAlignment = Alignment.Center
    ) {
        // Outgoing previous sentence: moves upward and fades out completely before next sentence shows
        if (outgoingLineIdx in lines.indices && outgoingLineIdx != displayLineIdx && phase < exitCutoff) {
            val outLine = lines[outgoingLineIdx]
            val pOut = (phase / exitCutoff).coerceIn(0f, 1f)
            val easeOut = FastOutSlowInEasing.transform(pOut)
            val outAlpha = ((1f - easeOut) * stageAlpha).coerceIn(0f, 1f)
            val outVerticalY = -slotStepPx * 0.95f * easeOut
            val outHorizontalX = if (animationsEnabled && animationStyle == ModernLyricAnimationStyle.FLOW) {
                -easeOut * containerWidthPx * 0.11f * effectiveIntensity
            } else 0f
            val outTiltX = if (animationsEnabled && animationStyle == ModernLyricAnimationStyle.CINEMATIC) {
                (22f * easeOut * effectiveIntensity).coerceIn(-34f, 34f)
            } else 0f
            val outScale = (1f - 0.16f * easeOut).coerceIn(0.75f, 1f)
            val outBlurPx = if (animationsEnabled &&
                animationStyle == ModernLyricAnimationStyle.CINEMATIC &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ) {
                (3.2f * easeOut * effectiveIntensity).coerceIn(0f, 6f)
            } else 0f

            Box(
                modifier = Modifier
                    .wrapContentWidth()
                    .zIndex(2f)
                    .graphicsLayer {
                        alpha = outAlpha
                        translationY = outVerticalY
                        translationX = outHorizontalX
                        scaleX = outScale
                        scaleY = outScale
                        rotationX = outTiltX
                        cameraDistance = 16f * density
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                        renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && outBlurPx > 0.6f) {
                            BlurEffect(outBlurPx, outBlurPx, TileMode.Decal)
                        } else {
                            null
                        }
                    }
                    .testTag("${activeTagName}_outgoing"),
                contentAlignment = Alignment.Center
            ) {
                KineticSingleLineText(
                    text = outLine.text,
                    animationStyle = animationStyle,
                    intensity = effectiveIntensity,
                    animationsEnabled = animationsEnabled,
                    fontSp = fontSp,
                    isPrimary = false
                )
            }
        }

        // Incoming / active sentence: stays invisible until previous finishes exiting, then rises into center
        if (displayLineIdx in lines.indices && resolvedTargetIndex >= 0) {
            val line = lines[displayLineIdx]
            val waitingForExit = (outgoingLineIdx >= 0 && phase < exitCutoff) ||
                (animationStyle == ModernLyricAnimationStyle.PIXELATE && pixelExitSnapshot != null)
            val pIn = if (waitingForExit) {
                0f
            } else if (outgoingLineIdx >= 0) {
                ((phase - exitCutoff) / (1f - exitCutoff)).coerceIn(0f, 1f)
            } else {
                1f
            }
            val easeIn = FastOutSlowInEasing.transform(pIn)
            val activeAlpha = if (waitingForExit) 0f else (easeIn * stageAlpha).coerceIn(0f, 1f)
            val invIn = 1f - easeIn
            val activeVerticalY = if (animationsEnabled && outgoingLineIdx >= 0 && animationStyle != ModernLyricAnimationStyle.MINIMAL) {
                slotStepPx * 0.24f * invIn
            } else 0f
            val activeHorizontalX = if (animationsEnabled && outgoingLineIdx >= 0 && animationStyle == ModernLyricAnimationStyle.FLOW) {
                invIn * containerWidthPx * 0.08f * effectiveIntensity
            } else 0f
            val activeTiltX = if (animationsEnabled && outgoingLineIdx >= 0 && animationStyle == ModernLyricAnimationStyle.CINEMATIC) {
                (-16f * invIn * effectiveIntensity).coerceIn(-24f, 24f)
            } else 0f
            val activeScale = if (animationsEnabled && outgoingLineIdx >= 0) {
                (0.88f + 0.12f * easeIn).coerceIn(0.85f, 1f)
            } else 1f

            val timedWords = remember(displayLineIdx, line, isSynced) {
                buildTimedWordsForLine(line, isSynced)
            }
            val useWordWindow = wordMode == ModernLyricWordMode.WORD_BY_WORD &&
                isSynced &&
                timedWords.isNotEmpty()

            Box(
                modifier = Modifier
                    .wrapContentWidth()
                    .zIndex(4f)
                    .graphicsLayer {
                        alpha = activeAlpha
                        translationY = activeVerticalY
                        translationX = activeHorizontalX
                        scaleX = activeScale
                        scaleY = activeScale
                        rotationX = activeTiltX
                        cameraDistance = 16f * density
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                    }
                    .testTag(activeTagName),
                contentAlignment = Alignment.Center
            ) {
                if (useWordWindow) {
                    val activeAccentGlow = when (animationStyle) {
                        ModernLyricAnimationStyle.FLOW -> NeonMagenta
                        ModernLyricAnimationStyle.CINEMATIC -> NeonCyan
                        ModernLyricAnimationStyle.PIXELATE -> NeonCyan
                        ModernLyricAnimationStyle.MINIMAL -> Color.White.copy(alpha = 0.7f)
                    }
                    FourWordZoomLine(
                        words = timedWords,
                        fullText = line.text,
                        clockProvider = clockProvider,
                        wordZoomEnabled = wordZoomEnabled,
                        wordZoomLevel = wordZoomLevel,
                        wordGapScale = wordGapScale,
                        neonStyle = neonStyle,
                        intensity = effectiveIntensity,
                        speed = effectiveSpeed,
                        animationsEnabled = animationsEnabled,
                        fontSp = fontSp,
                        fontFamily = OutfitFontFamily,
                        activeColor = NeonWhite,
                        inactiveColor = TurnedOffNeonTubeColor,
                        useNeonGradientBrush = animationStyle != ModernLyricAnimationStyle.MINIMAL,
                        neonGlowColor = activeAccentGlow,
                        onDoubleTapText = onDoubleTapText,
                        modifier = Modifier.wrapContentWidth()
                    )
                } else {
                    KineticSingleLineText(
                        text = line.text,
                        animationStyle = animationStyle,
                        intensity = effectiveIntensity,
                        animationsEnabled = animationsEnabled,
                        fontSp = fontSp,
                        isPrimary = true,
                        onDoubleTapText = onDoubleTapText
                    )
                }
            }
        }

        // Pixelate exit animation: outgoing or last lyric shrinks, pixelates, and moves up/fades out first.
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
 * Shared 4-word group focus renderer for BOTH Modern Kinetic & Classic modes:
 * - Splits each line into consecutive 4-word groups (shorter final group preserved)
 * - Keeps all words of the active 4-word group visible while singing through them word by word
 * - Uses overlapping [easeInOutCubic] curves so as one word zooms out, the next zooms in with zero jumps
 * - Fades & glides smoothly into the next 4-word group after the 4th word (respecting RTL order)
 * - Guarantees zero overlap and zero off-screen clipping at any zoom level (2x / 3x / 4x), portrait or landscape
 */
@Composable
fun FourWordZoomLine(
    words: List<LyricWord>,
    fullText: String,
    clockProvider: () -> Long,
    wordZoomEnabled: Boolean,
    neonStyle: ModernLyricNeonStyle,
    intensity: Float,
    speed: Float,
    animationsEnabled: Boolean,
    fontSp: Float,
    fontFamily: FontFamily = OutfitFontFamily,
    activeColor: Color = NeonWhite,
    inactiveColor: Color = TurnedOffNeonTubeColor,
    useNeonGradientBrush: Boolean = true,
    shadowColor: Color = Color(0xFF05070E).copy(alpha = 0.65f),
    neonGlowColor: Color = NeonCyan,
    wordZoomLevel: WordZoomLevel = WordZoomLevel.ZOOM_2X,
    wordGapScale: Float = 1.0f,
    onDoubleTapText: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isRtl = remember(fullText) { containsRtlScript(fullText) }
    val resolvedWords = remember(words, fullText) {
        if (words.isNotEmpty()) {
            words
        } else {
            val tokens = fullText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            tokens.map { LyricWord(timeMs = 0L, endTimeMs = 1000L, text = it, isEmphasized = false) }
        }
    }
    val groups = remember(resolvedWords) { buildFourWordGroups(resolvedWords) }
    if (resolvedWords.isEmpty() || groups.isEmpty()) return

    val effectiveSpeed = speed.coerceIn(0.5f, 1.8f)
    var frameNowMs by remember(resolvedWords) { mutableLongStateOf(clockProvider()) }
    var activeGroupIndex by remember(groups) { mutableIntStateOf(0) }

    LaunchedEffect(resolvedWords, groups, animationsEnabled) {
        if (!animationsEnabled) {
            activeGroupIndex = groups.lastIndex
            return@LaunchedEffect
        }
        var lastRawMs = clockProvider()
        frameNowMs = lastRawMs
        activeGroupIndex = computeFourWordFocusState(resolvedWords, groups, lastRawMs, effectiveSpeed).activeGroupIndex
        while (isActive) {
            withFrameNanos {
                val now = clockProvider()
                val nextGroup = computeFourWordFocusState(resolvedWords, groups, now, effectiveSpeed).activeGroupIndex
                if (now != frameNowMs) {
                    frameNowMs = now
                }
                if (nextGroup != activeGroupIndex) {
                    activeGroupIndex = nextGroup
                }
                lastRawMs = now
            }
        }
    }

    val neonGradientBrush = remember(activeColor, neonGlowColor) {
        Brush.linearGradient(
            colors = listOf(Color.White, neonGlowColor, Color(0xFFD0A8FF), activeColor)
        )
    }

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current.density

    val measuredTokens = remember(resolvedWords, fontSp, fontFamily) {
        val widths = FloatArray(resolvedWords.size)
        var maxH = 0f
        resolvedWords.forEachIndexed { idx, w ->
            val res = textMeasurer.measure(
                text = AnnotatedString(w.text),
                style = TextStyle(
                    fontFamily = fontFamily,
                    fontSize = fontSp.sp,
                    lineHeight = (fontSp * 1.20f).sp,
                    fontWeight = FontWeight.Black
                ),
                softWrap = false,
                maxLines = 1
            )
            widths[idx] = res.size.width.toFloat()
            if (res.size.height.toFloat() > maxH) maxH = res.size.height.toFloat()
        }
        widths to maxH
    }

    val groupGlideDurationMs = (280f / effectiveSpeed).toInt().coerceIn(140, 420)
    val dirSign = if (isRtl) -1 else 1

    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        BoxWithConstraints(modifier = modifier) {
            val boundedWidthPx = if (constraints.hasBoundedWidth) constraints.maxWidth.toFloat() else 0f
            val boundedHeightPx = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else 0f

            val targetGroupIdx = if (animationsEnabled) {
                activeGroupIndex.coerceIn(0, groups.lastIndex)
            } else {
                groups.lastIndex
            }

            AnimatedContent(
                targetState = targetGroupIdx,
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    if (!animationsEnabled) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        val forward = targetState >= initialState
                        val enterSign = if (forward) dirSign else -dirSign
                        val exitSign = -enterSign
                        val spec = tween<androidx.compose.ui.unit.IntOffset>(
                            durationMillis = groupGlideDurationMs,
                            easing = FastOutSlowInEasing
                        )
                        val alphaSpec = tween<Float>(
                            durationMillis = groupGlideDurationMs,
                            easing = FastOutSlowInEasing
                        )
                        (slideInHorizontally(animationSpec = spec) { fullW -> (enterSign * fullW * 0.16f).roundToInt() } +
                            fadeIn(animationSpec = alphaSpec)) togetherWith
                            (slideOutHorizontally(animationSpec = spec) { fullW -> (exitSign * fullW * 0.16f).roundToInt() } +
                                fadeOut(animationSpec = alphaSpec)) using
                            SizeTransform(clip = false)
                    }
                },
                label = "fourWordGroupGlide",
                modifier = Modifier.wrapContentWidth()
            ) { renderedGroupIdx ->
                val group = groups.getOrElse(renderedGroupIdx) { groups.last() }
                val groupCount = group.wordCount
                val startIdx = group.startWordIndex

                val rawWeights = if (!animationsEnabled) {
                    FloatArray(groupCount) { 0f }
                } else {
                    computeFourWordFocusWeightsForGroup(
                        words = resolvedWords,
                        group = group,
                        nowMs = frameNowMs,
                        speed = effectiveSpeed
                    )
                }
                val rawPastWeights = if (!animationsEnabled) {
                    FloatArray(groupCount) { 0f }
                } else {
                    computeFourWordPastWeightsForGroup(
                        words = resolvedWords,
                        group = group,
                        nowMs = frameNowMs,
                        speed = effectiveSpeed
                    )
                }

                // Smooth jitter absorption without adding noticeable vocal lag (~22ms time constant)
                val smoothedWeights = remember(group, animationsEnabled) { FloatArray(groupCount) { rawWeights.getOrElse(it) { 0f } } }
                val smoothedPastWeights = remember(group, animationsEnabled) { FloatArray(groupCount) { rawPastWeights.getOrElse(it) { 0f } } }
                var weightRevision by remember(group) { mutableIntStateOf(0) }
                LaunchedEffect(group, animationsEnabled) {
                    if (!animationsEnabled) return@LaunchedEffect
                    var prevNanos = 0L
                    var lastNowSeen = frameNowMs
                    while (isActive) {
                        withFrameNanos { nanos ->
                            val dtSec = if (prevNanos == 0L) 0.016f else ((nanos - prevNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                            prevNanos = nanos
                            val curNow = frameNowMs
                            val jumped = abs(curNow - lastNowSeen) > 450L
                            lastNowSeen = curNow
                            val target = computeFourWordFocusWeightsForGroup(resolvedWords, group, curNow, effectiveSpeed)
                            val targetPast = computeFourWordPastWeightsForGroup(resolvedWords, group, curNow, effectiveSpeed)
                            val blend = if (jumped) 1f else (1f - exp(-dtSec * 42f)).coerceIn(0.15f, 1f)
                            var changed = false
                            for (i in 0 until groupCount) {
                                val nextVal = smoothedWeights[i] + (target.getOrElse(i) { 0f } - smoothedWeights[i]) * blend
                                if (abs(nextVal - smoothedWeights[i]) > 0.0004f) {
                                    smoothedWeights[i] = nextVal
                                    changed = true
                                } else if (smoothedWeights[i] != target.getOrElse(i) { 0f }) {
                                    smoothedWeights[i] = target.getOrElse(i) { 0f }
                                    changed = true
                                }
                                val nextPast = smoothedPastWeights[i] + (targetPast.getOrElse(i) { 0f } - smoothedPastWeights[i]) * blend
                                if (abs(nextPast - smoothedPastWeights[i]) > 0.0004f) {
                                    smoothedPastWeights[i] = nextPast
                                    changed = true
                                } else if (smoothedPastWeights[i] != targetPast.getOrElse(i) { 0f }) {
                                    smoothedPastWeights[i] = targetPast.getOrElse(i) { 0f }
                                    changed = true
                                }
                            }
                            if (changed) weightRevision++
                        }
                    }
                }
                @Suppress("UNUSED_EXPRESSION")
                weightRevision

                val activeWeights = if (animationsEnabled) smoothedWeights else rawWeights
                val pastWeights = if (animationsEnabled) smoothedPastWeights else rawPastWeights
                val groupWordWidths = remember(measuredTokens, startIdx, groupCount) {
                    FloatArray(groupCount) { localIdx ->
                        measuredTokens.first.getOrElse(startIdx + localIdx) { 0f }
                    }
                }

                val layoutPlan = computeFourWordGroupScalesAndGaps(
                    wordWidthsPx = groupWordWidths,
                    maxWordHeightPx = measuredTokens.second,
                    focusWeights = activeWeights,
                    pastWeights = pastWeights,
                    maxWidthPx = boundedWidthPx,
                    maxHeightPx = boundedHeightPx,
                    fontSp = fontSp,
                    density = density,
                    wordZoomEnabled = wordZoomEnabled && animationsEnabled,
                    wordZoomLevel = wordZoomLevel,
                    wordGapScale = wordGapScale
                )

                val desiredPeakScale = if (wordZoomEnabled && animationsEnabled) wordZoomLevel.activeScale else 1.10f
                val planMaxScale = layoutPlan.scales.maxOrNull() ?: 1.0f
                val maxHeightScaleReserve = if (boundedHeightPx > 0f && measuredTokens.second > 0f) {
                    min(
                        max(planMaxScale, desiredPeakScale),
                        ((boundedHeightPx * 0.94f) / measuredTokens.second).coerceAtLeast(0.25f)
                    )
                } else {
                    max(planMaxScale, desiredPeakScale)
                }

                val currentDoubleTapWordText by rememberUpdatedState(onDoubleTapText)
                val rowTapMod = if (onDoubleTapText != null) {
                    Modifier.pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { currentDoubleTapWordText?.invoke() })
                    }
                } else Modifier
                Row(
                    modifier = Modifier
                        .wrapContentWidth()
                        .then(rowTapMod),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (localIdx in 0 until groupCount) {
                        val globalIdx = startIdx + localIdx
                        val tokenText = resolvedWords[globalIdx].text

                        if (localIdx > 0) {
                            val gapDp = (layoutPlan.gapsPx.getOrElse(localIdx - 1) {
                                fontSp * density * 0.36f * wordGapScale.coerceIn(0.5f, 2.5f)
                            } / density).dp
                            Spacer(Modifier.width(gapDp))
                        }

                        val focusW = activeWeights.getOrElse(localIdx) { 0f }.coerceIn(0f, 1f)
                        val pastW = pastWeights.getOrElse(localIdx) { 0f }.coerceIn(0f, 1f)
                        val purelyPastW = (pastW * (1f - focusW)).coerceIn(0f, 1f)
                        val wordZoomScale = if (!animationsEnabled) {
                            1.0f
                        } else {
                            layoutPlan.scales.getOrElse(localIdx) { wordZoomLevel.inactiveScale }
                        }

                        // Sung word: bright full alpha; previous words: stay zoomed in but fade cleanly; upcoming words: medium resting alpha
                        val wordAlpha = if (!animationsEnabled) {
                            1.0f
                        } else {
                            (0.64f + 0.36f * focusW - 0.30f * purelyPastW).coerceIn(0.32f, 1.0f)
                        }
                        val boldMorph = if (!animationsEnabled) 0.90f else focusW
                        val isGlowingWord = animationsEnabled && useNeonGradientBrush && focusW > 0.22f

                        val wordShadow = if (isGlowingWord) {
                            val glowTint = if (neonStyle == ModernLyricNeonStyle.FLICKER) NeonMagenta else neonGlowColor
                            Shadow(
                                color = glowTint.copy(alpha = (0.76f * intensity * focusW).coerceIn(0.18f, 0.92f)),
                                offset = Offset.Zero,
                                blurRadius = ((if (neonStyle == ModernLyricNeonStyle.FLICKER) 24f else 18f) * intensity * focusW).coerceAtLeast(2f)
                            )
                        } else {
                            Shadow(
                                color = shadowColor,
                                offset = Offset(0f, 2f),
                                blurRadius = 6f
                            )
                        }

                        val normalStyle = TextStyle(
                            color = inactiveColor,
                            fontFamily = fontFamily,
                            fontSize = fontSp.sp,
                            lineHeight = (fontSp * 1.20f).sp,
                            fontWeight = FontWeight.Normal,
                            textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
                            shadow = Shadow(color = shadowColor, offset = Offset(0f, 2f), blurRadius = 5f)
                        )

                        val boldStyle = if (isGlowingWord) {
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
                                color = if (focusW > 0.25f || !animationsEnabled) activeColor else inactiveColor,
                                fontFamily = fontFamily,
                                fontSize = fontSp.sp,
                                lineHeight = (fontSp * 1.20f).sp,
                                fontWeight = FontWeight.Black,
                                textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
                                shadow = wordShadow
                            )
                        }

                        Box(
                            modifier = Modifier
                                .zIndex(1f + focusW * 3f)
                                .testTag("kinetic_word_$globalIdx")
                                .layout { measurable, constraints ->
                                    val placeable = measurable.measure(
                                        constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
                                    )
                                    val scaledW = ceil(placeable.width * wordZoomScale).toInt().coerceAtLeast(1)
                                    val scaledH = ceil(placeable.height * maxHeightScaleReserve).toInt().coerceAtLeast(1)
                                    layout(scaledW, scaledH) {
                                        val x = ((scaledW - placeable.width) * 0.5f).roundToInt()
                                        val y = ((scaledH - placeable.height) * 0.5f).roundToInt()
                                        placeable.place(x, y)
                                    }
                                }
                                .graphicsLayer {
                                    alpha = wordAlpha
                                    scaleX = wordZoomScale
                                    scaleY = wordZoomScale
                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tokenText,
                                style = normalStyle,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.graphicsLayer {
                                    alpha = (1f - boldMorph * 0.85f).coerceIn(0f, 1f)
                                }
                            )
                            Text(
                                text = tokenText,
                                style = boldStyle,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.graphicsLayer {
                                    alpha = boldMorph.coerceIn(0f, 1f)
                                }
                            )
                        }
                    }
                }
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
    isPrimary: Boolean,
    onDoubleTapText: (() -> Unit)? = null
) {
    val currentDoubleTapText by rememberUpdatedState(onDoubleTapText)
    val textTapMod = if (isPrimary && onDoubleTapText != null) {
        Modifier.pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { currentDoubleTapText?.invoke() })
        }
    } else Modifier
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
            modifier = Modifier
                .wrapContentWidth()
                .then(textTapMod)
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
        val durationMs = (210f / speed.coerceIn(0.5f, 1.8f)).toInt().coerceIn(115, 340)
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
