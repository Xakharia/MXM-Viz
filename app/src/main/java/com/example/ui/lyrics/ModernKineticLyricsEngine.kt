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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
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
import java.text.BreakIterator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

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

/**
 * Finds the active word index at [nowMs], clamping to `0` before the first word starts.
 */
fun findActiveWordIndex(words: List<LyricWord>, nowMs: Long): Int {
    if (words.isEmpty()) return -1
    var activeIdx = 0
    for (i in words.indices) {
        if (nowMs >= words[i].timeMs) {
            activeIdx = i
        } else {
            break
        }
    }
    return activeIdx
}

/**
 * Computes inclusive `[startIdx, endIdx]` bounds for a 4-word sliding window:
 * - Words 1 & 2 (index 0, 1): shows words 0..3 (1..4)
 * - Reaches 3rd word (index 2): shifts to 1..4 (scrolls 1st out, shows 5th)
 * - Reaches 4th word (index 3): shifts to 2..5 (scrolls 2nd out, shows 6th), and so on.
 */
fun computeSlidingFourWordWindowBounds(wordCount: Int, activeWordIdx: Int): Pair<Int, Int> {
    if (wordCount <= 0) return 0 to -1
    if (wordCount <= FOUR_WORD_GROUP_SIZE) return 0 to (wordCount - 1)
    val clampedActive = activeWordIdx.coerceIn(0, wordCount - 1)
    val start = (clampedActive - 1).coerceIn(0, (wordCount - FOUR_WORD_GROUP_SIZE).coerceAtLeast(0))
    val end = min(start + FOUR_WORD_GROUP_SIZE - 1, wordCount - 1)
    return start to end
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
 * Calculates the average duration per word in milliseconds across [words], clamped to a natural
 * lead-in window `[220ms .. 900ms]` so letter-by-letter pre-zoom completes cleanly on the word's beat.
 */
fun computeAverageWordDurationMs(words: List<LyricWord>): Long {
    if (words.isEmpty()) return 420L
    var sum = 0L
    var count = 0
    for (i in 0 until words.lastIndex) {
        val gap = words[i + 1].timeMs - words[i].timeMs
        if (gap > 0L) {
            sum += gap.coerceAtMost(1400L)
            count++
        }
    }
    val lastDur = words.last().endTimeMs - words.last().timeMs
    if (lastDur > 0L) {
        sum += lastDur.coerceIn(180L, 1400L)
        count++
    }
    if (count == 0) return 420L
    return (sum / count).coerceIn(220L, 900L)
}

/**
 * Computes staggered 0..1 pre-zoom weights for each character of an upcoming word during the
 * average-word-duration lead window `[wordStartMs - avgWordDurMs, wordStartMs]`.
 * At `nowMs >= wordStartMs`, every character reaches 1f so the word arrives already zoomed in letter by letter.
 */
fun computeCharPreZoomWeights(
    wordStartMs: Long,
    avgWordDurMs: Long,
    charCount: Int,
    nowMs: Long
): FloatArray {
    if (charCount <= 0) return FloatArray(0)
    val leadMs = avgWordDurMs.coerceIn(180L, 1200L)
    val leadStartMs = wordStartMs - leadMs
    if (nowMs >= wordStartMs) return FloatArray(charCount) { 1f }
    if (nowMs <= leadStartMs) return FloatArray(charCount) { 0f }

    val progress = ((nowMs - leadStartMs).toFloat() / leadMs.toFloat()).coerceIn(0f, 1f)
    if (charCount == 1) {
        val s = progress * progress * (3f - 2f * progress)
        return floatArrayOf(s)
    }
    val rampWidth = 0.45f
    val maxStart = 1f - rampWidth
    return FloatArray(charCount) { idx ->
        val startFrac = (idx.toFloat() / (charCount - 1).toFloat()) * maxStart
        val localT = ((progress - startFrac) / rampWidth).coerceIn(0f, 1f)
        localT * localT * (3f - 2f * localT)
    }
}

private fun splitGraphemesForPreZoom(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val iterator = BreakIterator.getCharacterInstance()
    iterator.setText(text)
    val result = ArrayList<String>(text.length)
    var start = iterator.first()
    var end = iterator.next()
    while (end != BreakIterator.DONE) {
        result.add(text.substring(start, end))
        start = end
        end = iterator.next()
    }
    return result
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
            val tokens = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.size <= FOUR_WORD_GROUP_SIZE) {
                sequenceOf(tokens)
            } else {
                tokens.windowed(size = FOUR_WORD_GROUP_SIZE, step = 1, partialWindows = false).asSequence()
            }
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

@Immutable
data class WrappedWordPlacement(
    val wordIndex: Int,
    val rowIndex: Int,
    val offsetFromCenterXPx: Float,
    val centerYPx: Float
)

@Immutable
data class WrappedWordGridPlan(
    val scales: FloatArray,
    val gapsPx: FloatArray,
    val placements: List<WrappedWordPlacement>,
    val rowTopsPx: FloatArray,
    val rowHeightsPx: FloatArray,
    val wordRowIndices: IntArray,
    val maxRowWidthPx: Float,
    val totalContentHeightPx: Float
)

/**
 * Packs ALL words of a lyric line across as many centered wrapped rows as needed without any
 * 4-word cutoff, keeping previously sung words zoomed in alongside the active word.
 * Line breaks are stabilized using each word's peak scale so words never jump rows mid-zoom.
 */
fun computeWrappedWordGridPlan(
    wordWidthsPx: FloatArray,
    wordHeightsPx: FloatArray,
    focusWeights: FloatArray,
    pastWeights: FloatArray,
    maxWidthPx: Float,
    maxSingleRowHeightPx: Float,
    fontSp: Float,
    density: Float,
    wordZoomEnabled: Boolean,
    wordZoomLevel: WordZoomLevel,
    wordGapScale: Float,
    isRtl: Boolean,
    animationsEnabled: Boolean = true
): WrappedWordGridPlan {
    val n = wordWidthsPx.size
    if (n == 0) {
        return WrappedWordGridPlan(
            scales = FloatArray(0),
            gapsPx = FloatArray(0),
            placements = emptyList(),
            rowTopsPx = FloatArray(0),
            rowHeightsPx = FloatArray(0),
            wordRowIndices = IntArray(0),
            maxRowWidthPx = 0f,
            totalContentHeightPx = 0f
        )
    }

    val safeDensity = density.coerceAtLeast(0.5f)
    val safeWidth = if (maxWidthPx > 0f) (maxWidthPx * 0.95f).coerceAtLeast(16f) else Float.POSITIVE_INFINITY
    val restingDesired = if (!animationsEnabled) 1.0f else if (wordZoomEnabled) wordZoomLevel.inactiveScale else 0.94f
    val activeDesired = if (!animationsEnabled) 1.0f else if (wordZoomEnabled) wordZoomLevel.activeScale else 1.10f

    val maxRawH = (wordHeightsPx.maxOrNull() ?: (fontSp * safeDensity * 1.2f)).coerceAtLeast(1f)
    val heightScaleCap = if (maxSingleRowHeightPx > 0f) {
        ((maxSingleRowHeightPx * 0.92f) / maxRawH).coerceAtLeast(0.25f)
    } else {
        Float.POSITIVE_INFINITY
    }
    val effectiveActiveScale = min(activeDesired, heightScaleCap)
    val heightRatio = if (activeDesired > 0f && effectiveActiveScale < activeDesired) {
        (effectiveActiveScale / activeDesired).coerceIn(0.22f, 1f)
    } else {
        1f
    }

    val zoomWeights = FloatArray(n) { i ->
        if (!animationsEnabled) {
            1f
        } else {
            val f = focusWeights.getOrElse(i) { 0f }.coerceIn(0f, 1f)
            val p = pastWeights.getOrElse(i) { 0f }.coerceIn(0f, 1f)
            (f + p).coerceIn(0f, 1f)
        }
    }

    val peakScales = FloatArray(n) { i ->
        val wordMaxWCap = if (safeWidth.isFinite() && wordWidthsPx[i] > 0f) {
            (safeWidth / wordWidthsPx[i]).coerceAtLeast(0.15f)
        } else {
            Float.POSITIVE_INFINITY
        }
        min(effectiveActiveScale, wordMaxWCap)
    }

    val scales = FloatArray(n) { i ->
        val raw = (restingDesired + (activeDesired - restingDesired) * zoomWeights[i]) * heightRatio
        min(raw, peakScales[i])
    }

    val gapsPx = FloatArray((n - 1).coerceAtLeast(0)) { i ->
        val pairPeak = max(zoomWeights[i], zoomWeights[i + 1]).coerceIn(0f, 1f)
        val g = fontSp * safeDensity * computeFourWordGapSpFactor(
            pairPeakFocus = pairPeak,
            wordZoomEnabled = wordZoomEnabled && animationsEnabled,
            zoomLevel = wordZoomLevel,
            wordGapScale = wordGapScale
        )
        if (safeWidth.isFinite()) min(g, safeWidth * 0.28f) else g
    }
    val peakGapsPx = FloatArray((n - 1).coerceAtLeast(0)) { i ->
        val g = fontSp * safeDensity * computeFourWordGapSpFactor(
            pairPeakFocus = if (!animationsEnabled || wordZoomEnabled) 1f else 0.5f,
            wordZoomEnabled = wordZoomEnabled && animationsEnabled,
            zoomLevel = wordZoomLevel,
            wordGapScale = wordGapScale
        )
        if (safeWidth.isFinite()) min(g, safeWidth * 0.28f) else g
    }

    // Greedy wrapping using peak scales so words remain cleanly anchored to their row once zoomed
    val rows = ArrayList<MutableList<Int>>()
    var curRow = mutableListOf(0)
    var curPeakW = wordWidthsPx[0] * peakScales[0]
    for (i in 1 until n) {
        val nextW = wordWidthsPx[i] * peakScales[i]
        val gap = peakGapsPx[i - 1]
        if (!safeWidth.isFinite() || curPeakW + gap + nextW <= safeWidth) {
            curRow.add(i)
            curPeakW += gap + nextW
        } else {
            rows.add(curRow)
            curRow = mutableListOf(i)
            curPeakW = nextW
        }
    }
    rows.add(curRow)

    // Guarantee actual rendered row width never overflows safeWidth
    if (safeWidth.isFinite()) {
        for (row in rows) {
            var wSum = 0f
            for (pos in row.indices) {
                val idx = row[pos]
                wSum += wordWidthsPx[idx] * scales[idx]
                if (pos > 0) wSum += gapsPx[idx - 1]
            }
            if (wSum > safeWidth && wSum > 0f) {
                val clamp = (safeWidth / wSum).coerceIn(0.1f, 1f)
                for (pos in row.indices) {
                    val idx = row[pos]
                    scales[idx] *= clamp
                    if (pos > 0) gapsPx[idx - 1] *= clamp
                }
            }
        }
    }

    val rowCount = rows.size
    val rowHeightsPx = FloatArray(rowCount)
    val rowTopsPx = FloatArray(rowCount)
    val wordRowIndices = IntArray(n)
    val placements = ArrayList<WrappedWordPlacement>(n)
    val rowSpacingPx = if (rowCount > 1) (fontSp * safeDensity * 0.20f).coerceAtLeast(3f * safeDensity) else 0f

    var cursorY = 0f
    var maxRowWidthPx = 0f
    val minBalancedRowScale = (restingDesired * 0.35f + min(1.08f, activeDesired) * 0.65f) * heightRatio

    for (r in 0 until rowCount) {
        val row = rows[r]
        var rowActualW = 0f
        var rowActualMaxH = 0f
        var rowMaxRawH = 0f
        for (pos in row.indices) {
            val idx = row[pos]
            wordRowIndices[idx] = r
            val w = wordWidthsPx[idx] * scales[idx]
            val rawH = wordHeightsPx.getOrElse(idx) { maxRawH }.coerceAtLeast(1f)
            val scaledH = rawH * scales[idx]
            rowActualW += w
            if (pos > 0) rowActualW += gapsPx[idx - 1]
            if (scaledH > rowActualMaxH) rowActualMaxH = scaledH
            if (rawH > rowMaxRawH) rowMaxRawH = rawH
        }
        if (rowActualW > maxRowWidthPx) maxRowWidthPx = rowActualW

        val rowH = if (rowCount == 1) {
            rowActualMaxH.coerceAtLeast(1f)
        } else {
            max(rowActualMaxH, rowMaxRawH * minBalancedRowScale).coerceAtLeast(1f)
        }
        rowTopsPx[r] = cursorY
        rowHeightsPx[r] = rowH
        val rowCenterY = cursorY + rowH * 0.5f

        var cursorX = -rowActualW * 0.5f
        for (pos in row.indices) {
            val idx = row[pos]
            val w = wordWidthsPx[idx] * scales[idx]
            val centerLtr = cursorX + w * 0.5f
            val offsetFromCenter = if (isRtl) -centerLtr else centerLtr
            placements.add(
                WrappedWordPlacement(
                    wordIndex = idx,
                    rowIndex = r,
                    offsetFromCenterXPx = offsetFromCenter,
                    centerYPx = rowCenterY
                )
            )
            cursorX += w + if (pos < row.lastIndex) gapsPx[idx] else 0f
        }

        cursorY += rowH + if (r < rowCount - 1) rowSpacingPx else 0f
    }

    return WrappedWordGridPlan(
        scales = scales,
        gapsPx = gapsPx,
        placements = placements,
        rowTopsPx = rowTopsPx,
        rowHeightsPx = rowHeightsPx,
        wordRowIndices = wordRowIndices,
        maxRowWidthPx = maxRowWidthPx,
        totalContentHeightPx = cursorY.coerceAtLeast(1f)
    )
}

/**
 * Computes the smooth vertical scroll offset (px) when wrapped zoomed lyric rows exceed [viewportHeightPx],
 * keeping the active row comfortably framed while smoothly scrolling earlier rows out of screen.
 */
fun computeWrappedLyricsTargetScrollY(
    rowTopsPx: FloatArray,
    rowHeightsPx: FloatArray,
    totalContentHeightPx: Float,
    viewportHeightPx: Float,
    activeRowIndex: Int
): Float {
    if (rowTopsPx.isEmpty() || viewportHeightPx <= 0f || totalContentHeightPx <= viewportHeightPx) {
        return 0f
    }
    val safeRow = activeRowIndex.coerceIn(0, rowTopsPx.lastIndex)
    val activeTop = rowTopsPx[safeRow]
    val activeBottom = activeTop + rowHeightsPx[safeRow]
    val lookAheadExtra = if (safeRow < rowTopsPx.lastIndex) {
        min(rowHeightsPx[safeRow + 1] * 0.45f, viewportHeightPx * 0.20f)
    } else {
        0f
    }
    val neededBottom = min(totalContentHeightPx, activeBottom + lookAheadExtra)
    val maxScroll = (totalContentHeightPx - viewportHeightPx).coerceAtLeast(0f)
    val scrollForBottom = (neededBottom - viewportHeightPx).coerceIn(0f, maxScroll)
    return min(scrollForBottom, activeTop).coerceIn(0f, maxScroll)
}

/**
 * Finds the largest font size (<= [targetBaseSp]) for wrapped multi-line Word-by-Word lyrics so that:
 * - Every individual word at peak zoom fits horizontally & vertically inside a single row
 * - Typical lyric lines wrap cleanly onto readable multi-line blocks without shrinking down to tiny single-line sizes
 *   (any extra-long lines beyond [maxHeightPx] smoothly scroll vertically).
 */
fun computeFittedMultiLineWordFontSp(
    allTexts: List<String>,
    maxWidthPx: Float,
    maxHeightPx: Float,
    targetBaseSp: Float,
    wordZoomEnabled: Boolean,
    wordZoomLevel: WordZoomLevel,
    wordGapScale: Float,
    density: Float = 1f,
    minSp: Float = 12f,
    measureWord: (word: String, fontSizeSp: Float) -> Pair<Float, Float>
): Float {
    val linesTokens = allTexts.asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .map { it.split(Regex("\\s+")).filter { tok -> tok.isNotEmpty() } }
        .filter { it.isNotEmpty() }
        .toList()

    if (linesTokens.isEmpty() || maxWidthPx <= 12f || maxHeightPx <= 12f) {
        return targetBaseSp.coerceAtLeast(minSp)
    }

    val safeDensity = density.coerceAtLeast(0.5f)
    val safeWidth = (maxWidthPx * 0.95f).coerceAtLeast(8f)
    val safeHeight = (maxHeightPx * 0.94f).coerceAtLeast(8f)
    val activeScale = if (wordZoomEnabled) wordZoomLevel.activeScale else 1.10f
    val upper = targetBaseSp.coerceAtLeast(minSp)
    val absoluteMin = min(minSp, 8f).coerceAtMost(upper)
    val comfortableFloor = max(minSp.coerceAtMost(upper), upper * 0.64f).coerceAtMost(upper)

    // Evaluate multi-line comfort against typical lines (up to 75th percentile token count) so one extreme chorus never shrinks the whole song
    val sortedCounts = linesTokens.map { it.size }.sorted()
    val targetLineCap = sortedCounts[((sortedCounts.size - 1) * 0.75f).toInt()].coerceAtLeast(4)
    val comfortLines = linesTokens.filter { it.size <= targetLineCap }.ifEmpty { linesTokens }

    fun singleWordsFitAt(sp: Float): Boolean {
        val seen = HashSet<String>()
        for (tokens in linesTokens) {
            for (tok in tokens) {
                if (!seen.add(tok)) continue
                val (w, h) = measureWord(tok, sp)
                if (w * activeScale > safeWidth || h * activeScale > safeHeight * 0.92f) {
                    return false
                }
            }
        }
        return true
    }

    fun comfortLinesFitAt(sp: Float): Boolean {
        if (!singleWordsFitAt(sp)) return false
        val cache = HashMap<String, Pair<Float, Float>>(64)
        val gapW = sp * safeDensity * computeFourWordGapSpFactor(
            pairPeakFocus = 1f,
            wordZoomEnabled = wordZoomEnabled,
            zoomLevel = wordZoomLevel,
            wordGapScale = wordGapScale
        )
        val rowSpacing = (sp * safeDensity * 0.20f).coerceAtLeast(3f * safeDensity)
        for (tokens in comfortLines) {
            var rows = 1
            var curRowW = 0f
            var maxH = 0f
            for (i in tokens.indices) {
                val (w, h) = cache.getOrPut(tokens[i]) { measureWord(tokens[i], sp) }
                val scaledW = w * activeScale
                if (h > maxH) maxH = h
                curRowW = if (curRowW == 0f) {
                    scaledW
                } else if (curRowW + gapW + scaledW <= safeWidth) {
                    curRowW + gapW + scaledW
                } else {
                    rows++
                    scaledW
                }
            }
            val totalH = rows * (maxH * activeScale) + (rows - 1).coerceAtLeast(0) * rowSpacing
            if (totalH > safeHeight) return false
        }
        return true
    }

    if (comfortLinesFitAt(upper)) return upper

    var lo = comfortableFloor
    var hi = upper
    if (comfortLinesFitAt(comfortableFloor)) {
        repeat(12) {
            val mid = (lo + hi) * 0.5f
            if (comfortLinesFitAt(mid)) lo = mid else hi = mid
        }
        return lo.coerceIn(comfortableFloor, upper)
    }

    // Even at comfortableFloor some typical lines exceed safeHeight; drop only if needed for single-word bounds
    if (singleWordsFitAt(comfortableFloor)) return comfortableFloor

    var wLo = absoluteMin
    var wHi = comfortableFloor
    repeat(12) {
        val mid = (wLo + wHi) * 0.5f
        if (singleWordsFitAt(mid)) wLo = mid else wHi = mid
    }
    return wLo.coerceIn(absoluteMin, comfortableFloor)
}

@Composable
fun rememberFittedMultiLineWordFontSp(
    allLines: List<LyricLine>,
    fallbackText: String = "",
    maxWidthPx: Float,
    maxHeightPx: Float,
    targetBaseSp: Float,
    fontFamily: FontFamily,
    wordZoomEnabled: Boolean,
    wordZoomLevel: WordZoomLevel,
    wordGapScale: Float,
    minSp: Float = 13f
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
        computeFittedMultiLineWordFontSp(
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

/**
 * Determines the largest font size (<= [targetBaseSp]) so that multi-line wrapped lines
 * fit cleanly inside [maxWidthPx] and [maxHeightPx] without single-line cramping or mid-word wrapping.
 */
fun computeFittedMultiLineTextFontSp(
    allTexts: List<String>,
    maxWidthPx: Float,
    maxHeightPx: Float,
    targetBaseSp: Float,
    minSp: Float = 12f,
    measureWrappedLine: (text: String, fontSizeSp: Float, maxWidthPx: Int) -> Pair<Int, Float>,
    measureWordWidth: (word: String, fontSizeSp: Float) -> Float
): Float {
    val nonBlank = allTexts.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
    if (nonBlank.isEmpty() || maxWidthPx <= 12f || maxHeightPx <= 12f) {
        return targetBaseSp.coerceAtLeast(minSp)
    }

    val safeWidthInt = maxWidthPx.roundToInt().coerceAtLeast(8)
    val safeHeight = (maxHeightPx * 0.94f).coerceAtLeast(8f)
    val uniqueWords = nonBlank.asSequence()
        .flatMap { it.split(Regex("\\s+")).asSequence() }
        .filter { it.isNotEmpty() }
        .distinct()
        .toList()

    fun fitsAt(sp: Float): Boolean {
        for (word in uniqueWords) {
            if (measureWordWidth(word, sp) > maxWidthPx * 0.96f) return false
        }
        for (line in nonBlank) {
            val (_, h) = measureWrappedLine(line, sp, safeWidthInt)
            if (h > safeHeight) return false
        }
        return true
    }

    val upper = targetBaseSp.coerceAtLeast(minSp)
    if (fitsAt(upper)) return upper

    var lo = minSp.coerceAtMost(upper)
    var hi = upper
    repeat(12) {
        val mid = (lo + hi) * 0.5f
        if (fitsAt(mid)) lo = mid else hi = mid
    }
    return lo.coerceIn(minSp.coerceAtMost(upper), upper)
}

@Composable
fun rememberFittedMultiLineFontSp(
    allLines: List<LyricLine>,
    fallbackText: String = "",
    maxWidthPx: Float,
    maxHeightPx: Float,
    targetBaseSp: Float,
    fontFamily: FontFamily,
    fontWeight: FontWeight = FontWeight.ExtraBold,
    minSp: Float = 12f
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

    return remember(candidateTexts, widthBucket, heightBucket, targetBaseSp, fontFamily, fontWeight, minSp) {
        computeFittedMultiLineTextFontSp(
            allTexts = candidateTexts,
            maxWidthPx = maxWidthPx,
            maxHeightPx = maxHeightPx,
            targetBaseSp = targetBaseSp,
            minSp = minSp,
            measureWrappedLine = { sampleText, candidateSp, maxW ->
                val result = textMeasurer.measure(
                    text = AnnotatedString(sampleText),
                    style = TextStyle(
                        fontFamily = fontFamily,
                        fontSize = candidateSp.sp,
                        lineHeight = (candidateSp * 1.24f).sp,
                        fontWeight = fontWeight
                    ),
                    constraints = Constraints(maxWidth = maxW),
                    softWrap = true,
                    maxLines = Int.MAX_VALUE
                )
                result.lineCount to result.size.height.toFloat()
            },
            measureWordWidth = { word, candidateSp ->
                val result = textMeasurer.measure(
                    text = AnnotatedString(word),
                    style = TextStyle(
                        fontFamily = fontFamily,
                        fontSize = candidateSp.sp,
                        lineHeight = (candidateSp * 1.24f).sp,
                        fontWeight = fontWeight
                    ),
                    softWrap = false,
                    maxLines = 1
                )
                result.size.width.toFloat()
            }
        )
    }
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
    charPreZoomEnabled: Boolean = true,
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
        val availMultiLineHeightPx = (heightPx * 0.62f).coerceAtLeast(48f)

        val fittedFontSp = if (wordMode == ModernLyricWordMode.WORD_BY_WORD && isSynced) {
            rememberFittedMultiLineWordFontSp(
                allLines = lines,
                maxWidthPx = availLineWidthPx,
                maxHeightPx = availMultiLineHeightPx,
                targetBaseSp = targetBaseSp,
                fontFamily = OutfitFontFamily,
                wordZoomEnabled = wordZoomEnabled && animationsEnabled,
                wordZoomLevel = wordZoomLevel,
                wordGapScale = wordGapScale,
                minSp = 14f
            )
        } else {
            rememberFittedMultiLineFontSp(
                allLines = lines,
                maxWidthPx = availLineWidthPx,
                maxHeightPx = availMultiLineHeightPx,
                targetBaseSp = targetBaseSp,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.ExtraBold,
                minSp = 13f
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
                        charPreZoomEnabled = charPreZoomEnabled,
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
    charPreZoomEnabled: Boolean = true,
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
        val availMultiLineHeightPx = (heightPx * (if (compact) 0.58f else 0.56f)).coerceAtLeast(40f)

        val fittedFontSp = if (wordMode == ModernLyricWordMode.WORD_BY_WORD && isSynced) {
            rememberFittedMultiLineWordFontSp(
                allLines = lines,
                maxWidthPx = availLineWidthPx,
                maxHeightPx = availMultiLineHeightPx,
                targetBaseSp = targetBaseSp,
                fontFamily = OutfitFontFamily,
                wordZoomEnabled = wordZoomEnabled && animationsEnabled,
                wordZoomLevel = wordZoomLevel,
                wordGapScale = wordGapScale,
                minSp = if (compact) 12f else 14f
            )
        } else {
            rememberFittedMultiLineFontSp(
                allLines = lines,
                maxWidthPx = availLineWidthPx,
                maxHeightPx = availMultiLineHeightPx,
                targetBaseSp = targetBaseSp,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.ExtraBold,
                minSp = if (compact) 11f else 13f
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
                    charPreZoomEnabled = charPreZoomEnabled,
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
    charPreZoomEnabled: Boolean,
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
                val seqDurMs = (240f / effectiveSpeed).toInt().coerceIn(130, 380)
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

    // Fast in-place fade-out (no upward previous-sentence slot or color change) before next line enters
    val phase = transitionAnim.value.coerceIn(0f, 1f)
    val exitCutoff = 0.36f

    Box(
        modifier = Modifier.wrapContentSize(),
        contentAlignment = Alignment.Center
    ) {
        // Outgoing sentence: fast fade out in place with no movement or color change
        if (outgoingLineIdx in lines.indices && outgoingLineIdx != displayLineIdx && phase < exitCutoff) {
            val outLine = lines[outgoingLineIdx]
            val pOut = (phase / exitCutoff).coerceIn(0f, 1f)
            val easeOut = FastOutSlowInEasing.transform(pOut)
            val outAlpha = ((1f - easeOut) * stageAlpha).coerceIn(0f, 1f)

            Box(
                modifier = Modifier
                    .wrapContentWidth()
                    .zIndex(2f)
                    .graphicsLayer {
                        alpha = outAlpha
                    },
                contentAlignment = Alignment.Center
            ) {
                KineticSingleLineText(
                    text = outLine.text,
                    animationStyle = animationStyle,
                    intensity = effectiveIntensity,
                    animationsEnabled = animationsEnabled,
                    fontSp = fontSp,
                    isPrimary = true
                )
            }
        }

        // Incoming / active sentence: fades/enters cleanly once previous sentence finishes fast fade out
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
                slotStepPx * 0.16f * invIn
            } else 0f
            val activeHorizontalX = if (animationsEnabled && outgoingLineIdx >= 0 && animationStyle == ModernLyricAnimationStyle.FLOW) {
                invIn * containerWidthPx * 0.06f * effectiveIntensity
            } else 0f
            val activeTiltX = if (animationsEnabled && outgoingLineIdx >= 0 && animationStyle == ModernLyricAnimationStyle.CINEMATIC) {
                (-12f * invIn * effectiveIntensity).coerceIn(-20f, 20f)
            } else 0f
            val activeScale = if (animationsEnabled && outgoingLineIdx >= 0) {
                (0.92f + 0.08f * easeIn).coerceIn(0.88f, 1f)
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
                val maxStageViewportHeightPx = (containerHeightPx * 0.66f).coerceAtLeast(48f)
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
                        charPreZoomEnabled = charPreZoomEnabled,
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
                        maxViewportWidthPx = containerWidthPx,
                        maxViewportHeightPx = maxStageViewportHeightPx,
                        modifier = Modifier.wrapContentWidth()
                    )
                } else if (charPreZoomEnabled && animationsEnabled && isSynced && timedWords.isNotEmpty()) {
                    val lineStyle = remember(line.text, animationStyle, effectiveIntensity, animationsEnabled, fontSp) {
                        resolveKineticSingleLineStyle(
                            text = line.text,
                            animationStyle = animationStyle,
                            intensity = effectiveIntensity,
                            animationsEnabled = animationsEnabled,
                            fontSp = fontSp,
                            isPrimary = true
                        )
                    }
                    val currentTap by rememberUpdatedState(onDoubleTapText)
                    val tapMod = if (onDoubleTapText != null) {
                        Modifier.pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = { currentTap?.invoke() })
                        }
                    } else Modifier
                    LineByLinePreZoomText(
                        line = line,
                        timedWords = timedWords,
                        clockProvider = clockProvider,
                        style = lineStyle,
                        isSynced = true,
                        charPreZoomEnabled = true,
                        animationsEnabled = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(tapMod)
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
 * Shared multi-line Word-by-Word focus renderer for BOTH Modern Kinetic & Classic modes:
 * - Wraps all words cleanly across multiple centered lines without a 4-word cap.
 * - Words that have already zoomed in stay zoomed AND at full active highlight/brightness alongside the active word
 *   until the whole sentence finishes (respecting RTL direction automatically).
 * - If a very long sentence overflows [maxViewportHeightPx] (or bounded height), earlier zoomed rows
 *   smoothly scroll upward out of the viewport so active and upcoming words stay comfortably visible.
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
    charPreZoomEnabled: Boolean = true,
    onDoubleTapText: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    maxViewportWidthPx: Float = 0f,
    maxViewportHeightPx: Float = 0f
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
    if (resolvedWords.isEmpty()) return

    val wordCount = resolvedWords.size
    val fullSentenceGroup = remember(resolvedWords) {
        FourWordGroup(groupIndex = 0, startWordIndex = 0, endWordIndexInclusive = wordCount - 1)
    }

    val effectiveSpeed = speed.coerceIn(0.5f, 1.8f)
    var frameNowMs by remember(resolvedWords) { mutableLongStateOf(clockProvider()) }
    var activeWordIdx by remember(resolvedWords) {
        mutableIntStateOf(
            if (animationsEnabled) findActiveWordIndex(resolvedWords, clockProvider()) else wordCount - 1
        )
    }

    LaunchedEffect(resolvedWords, animationsEnabled) {
        if (!animationsEnabled) {
            activeWordIdx = wordCount - 1
            return@LaunchedEffect
        }
        val initialNow = clockProvider()
        frameNowMs = initialNow
        activeWordIdx = findActiveWordIndex(resolvedWords, initialNow)
        while (isActive) {
            withFrameNanos {
                val now = clockProvider()
                val nextWordIdx = findActiveWordIndex(resolvedWords, now)
                if (now != frameNowMs) {
                    frameNowMs = now
                }
                if (nextWordIdx != activeWordIdx) {
                    activeWordIdx = nextWordIdx
                }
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
        val widths = FloatArray(wordCount)
        val heights = FloatArray(wordCount)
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
            heights[idx] = res.size.height.toFloat()
        }
        widths to heights
    }

    val rawWeights = if (!animationsEnabled) {
        FloatArray(wordCount) { 1f }
    } else {
        computeFourWordFocusWeightsForGroup(
            words = resolvedWords,
            group = fullSentenceGroup,
            nowMs = frameNowMs,
            speed = effectiveSpeed
        )
    }
    val rawPastWeights = if (!animationsEnabled) {
        FloatArray(wordCount) { 1f }
    } else {
        computeFourWordPastWeightsForGroup(
            words = resolvedWords,
            group = fullSentenceGroup,
            nowMs = frameNowMs,
            speed = effectiveSpeed
        )
    }

    // Smooth jitter absorption without adding noticeable vocal lag
    val smoothedWeights = remember(resolvedWords, animationsEnabled) {
        FloatArray(wordCount) { rawWeights.getOrElse(it) { 0f } }
    }
    val smoothedPastWeights = remember(resolvedWords, animationsEnabled) {
        FloatArray(wordCount) { rawPastWeights.getOrElse(it) { 0f } }
    }
    var weightRevision by remember(resolvedWords) { mutableIntStateOf(0) }
    LaunchedEffect(resolvedWords, animationsEnabled) {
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
                val target = computeFourWordFocusWeightsForGroup(resolvedWords, fullSentenceGroup, curNow, effectiveSpeed)
                val targetPast = computeFourWordPastWeightsForGroup(resolvedWords, fullSentenceGroup, curNow, effectiveSpeed)
                val blend = if (jumped) 1f else (1f - exp(-dtSec * 42f)).coerceIn(0.15f, 1f)
                var changed = false
                for (i in 0 until wordCount) {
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

    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        BoxWithConstraints(modifier = modifier.clipToBounds()) {
            val boundedWidthPx = when {
                maxViewportWidthPx > 0f && constraints.hasBoundedWidth -> min(constraints.maxWidth.toFloat(), maxViewportWidthPx)
                maxViewportWidthPx > 0f -> maxViewportWidthPx
                constraints.hasBoundedWidth -> constraints.maxWidth.toFloat()
                else -> 0f
            }
            val boundedHeightPx = when {
                maxViewportHeightPx > 0f && constraints.hasBoundedHeight -> min(constraints.maxHeight.toFloat(), maxViewportHeightPx)
                maxViewportHeightPx > 0f -> maxViewportHeightPx
                constraints.hasBoundedHeight -> constraints.maxHeight.toFloat()
                else -> 0f
            }

            val avgWordDurMs = remember(resolvedWords) { computeAverageWordDurationMs(resolvedWords) }
            val preZoomWordWeights = if (charPreZoomEnabled && animationsEnabled) {
                FloatArray(wordCount) { idx ->
                    val w = resolvedWords[idx]
                    if (frameNowMs >= w.timeMs) {
                        0f
                    } else {
                        val chars = computeCharPreZoomWeights(
                            wordStartMs = w.timeMs,
                            avgWordDurMs = avgWordDurMs,
                            charCount = w.text.length.coerceAtLeast(1),
                            nowMs = frameNowMs
                        )
                        var sum = 0f
                        for (c in chars) sum += c
                        (sum / chars.size.coerceAtLeast(1)).coerceIn(0f, 1f)
                    }
                }
            } else {
                FloatArray(wordCount)
            }

            val blendedFocus = FloatArray(wordCount) { idx ->
                max(
                    activeWeights.getOrElse(idx) { 0f },
                    preZoomWordWeights.getOrElse(idx) { 0f } * 0.85f
                ).coerceIn(0f, 1f)
            }

            val gridPlan = computeWrappedWordGridPlan(
                wordWidthsPx = measuredTokens.first,
                wordHeightsPx = measuredTokens.second,
                focusWeights = blendedFocus,
                pastWeights = pastWeights,
                maxWidthPx = boundedWidthPx,
                maxSingleRowHeightPx = boundedHeightPx,
                fontSp = fontSp,
                density = density,
                wordZoomEnabled = wordZoomEnabled && animationsEnabled,
                wordZoomLevel = wordZoomLevel,
                wordGapScale = wordGapScale,
                isRtl = isRtl,
                animationsEnabled = animationsEnabled
            )

            val effectiveViewportH = if (boundedHeightPx > 0f) {
                min(gridPlan.totalContentHeightPx, boundedHeightPx)
            } else {
                gridPlan.totalContentHeightPx
            }
            val activeRowIdx = if (!animationsEnabled) {
                gridPlan.rowTopsPx.lastIndex.coerceAtLeast(0)
            } else {
                gridPlan.wordRowIndices.getOrElse(activeWordIdx.coerceIn(0, wordCount - 1)) { 0 }
            }
            val targetScrollY = computeWrappedLyricsTargetScrollY(
                rowTopsPx = gridPlan.rowTopsPx,
                rowHeightsPx = gridPlan.rowHeightsPx,
                totalContentHeightPx = gridPlan.totalContentHeightPx,
                viewportHeightPx = effectiveViewportH,
                activeRowIndex = activeRowIdx
            )

            val scrollYAnim = remember(resolvedWords) { Animatable(targetScrollY) }
            LaunchedEffect(targetScrollY, animationsEnabled, effectiveSpeed) {
                if (!animationsEnabled) {
                    scrollYAnim.snapTo(targetScrollY)
                } else {
                    val durMs = (320f / effectiveSpeed).toInt().coerceIn(160, 480)
                    scrollYAnim.animateTo(
                        targetValue = targetScrollY,
                        animationSpec = tween(durationMillis = durMs, easing = FastOutSlowInEasing)
                    )
                }
            }

            val currentDoubleTapWordText by rememberUpdatedState(onDoubleTapText)
            val rowTapMod = if (onDoubleTapText != null) {
                Modifier.pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { currentDoubleTapWordText?.invoke() })
                }
            } else Modifier

            androidx.compose.ui.layout.Layout(
                modifier = Modifier
                    .wrapContentWidth()
                    .clipToBounds()
                    .then(rowTapMod),
                content = {
                    for (globalIdx in 0 until wordCount) {
                        androidx.compose.runtime.key(globalIdx) {
                            val tokenText = resolvedWords[globalIdx].text
                            val focusW = activeWeights.getOrElse(globalIdx) { 0f }.coerceIn(0f, 1f)
                            val pastW = pastWeights.getOrElse(globalIdx) { 0f }.coerceIn(0f, 1f)
                            // Zoomed & focused words stay zoomed AND at full active highlight until whole sentence finishes
                            val combinedActiveW = (focusW + pastW).coerceIn(0f, 1f)
                            val wordZoomScale = gridPlan.scales.getOrElse(globalIdx) { 1f }
                            val wordRow = gridPlan.wordRowIndices.getOrElse(globalIdx) { 0 }

                            val isGlowingWord = animationsEnabled && useNeonGradientBrush && combinedActiveW > 0.22f

                            val wordShadow = if (isGlowingWord) {
                                val glowTint = if (neonStyle == ModernLyricNeonStyle.FLICKER) NeonMagenta else neonGlowColor
                                Shadow(
                                    color = glowTint.copy(alpha = (0.76f * intensity * combinedActiveW).coerceIn(0.18f, 0.92f)),
                                    offset = Offset.Zero,
                                    blurRadius = ((if (neonStyle == ModernLyricNeonStyle.FLICKER) 24f else 18f) * intensity * combinedActiveW).coerceAtLeast(2f)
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
                                    color = if (combinedActiveW > 0.25f || !animationsEnabled) activeColor else inactiveColor,
                                    fontFamily = fontFamily,
                                    fontSize = fontSp.sp,
                                    lineHeight = (fontSp * 1.20f).sp,
                                    fontWeight = FontWeight.Black,
                                    textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
                                    shadow = wordShadow
                                )
                            }

                            val preW = preZoomWordWeights.getOrElse(globalIdx) { 0f }
                            val wordTiming = resolvedWords[globalIdx]
                            val graphemes = remember(tokenText) { splitGraphemesForPreZoom(tokenText) }
                            val charWeights = if (charPreZoomEnabled && animationsEnabled && graphemes.isNotEmpty() && frameNowMs < wordTiming.timeMs + 160L) {
                                computeCharPreZoomWeights(
                                    wordStartMs = wordTiming.timeMs,
                                    avgWordDurMs = avgWordDurMs,
                                    charCount = graphemes.size,
                                    nowMs = frameNowMs
                                )
                            } else {
                                null
                            }
                            val inCharLead = charWeights != null && charWeights.any { it in 0.004f..0.996f }
                            val inPostSettle = charWeights != null &&
                                frameNowMs >= wordTiming.timeMs &&
                                frameNowMs < wordTiming.timeMs + 160L &&
                                !isRtl
                            val postSettle = if (frameNowMs >= wordTiming.timeMs) {
                                ((frameNowMs - wordTiming.timeMs).toFloat() / 160f).coerceIn(0f, 1f)
                            } else 0f
                            val effectiveWordProminence = max(combinedActiveW, preW).coerceIn(0f, 1f)

                            Box(
                                modifier = Modifier
                                    .zIndex(1f + effectiveWordProminence * 3f)
                                    .testTag("kinetic_word_$globalIdx")
                                    .clearAndSetSemantics {
                                        this.text = AnnotatedString(tokenText)
                                    }
                                    .graphicsLayer {
                                        val scrollTop = scrollYAnim.value
                                        val rTop = (gridPlan.rowTopsPx.getOrElse(wordRow) { 0f }) - scrollTop
                                        val rH = gridPlan.rowHeightsPx.getOrElse(wordRow) { 1f }.coerceAtLeast(1f)
                                        val rBot = rTop + rH
                                        val scrollEdgeFade = if (gridPlan.totalContentHeightPx <= effectiveViewportH) {
                                            1f
                                        } else {
                                            val fadeBand = (rH * 0.55f).coerceAtLeast(8f)
                                            val topFade = if (rTop < 0f) ((rBot) / fadeBand).coerceIn(0f, 1f) else 1f
                                            val botFade = if (rBot > effectiveViewportH) ((effectiveViewportH - rTop) / fadeBand).coerceIn(0f, 1f) else 1f
                                            min(topFade, botFade)
                                        }
                                        val baseAlpha = if (!animationsEnabled) {
                                            1.0f
                                        } else {
                                            (0.58f + 0.42f * effectiveWordProminence).coerceIn(0.55f, 1.0f)
                                        }
                                        alpha = (baseAlpha * scrollEdgeFade).coerceIn(0f, 1f)
                                        scaleX = wordZoomScale
                                        scaleY = wordZoomScale
                                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if ((inCharLead || inPostSettle) && !isRtl && graphemes.size > 1) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        graphemes.forEachIndexed { cIdx, glyph ->
                                            val cw = charWeights.getOrElse(cIdx) { 1f }.coerceIn(0f, 1f)
                                            val charProm = max(combinedActiveW, cw).coerceIn(0f, 1f)
                                            val floatArcY = -sin(cw * PI).toFloat() * (fontSp * 0.22f * density) * (1f - postSettle)
                                            val charScale = 1f + cw * 0.16f * (1f - postSettle)
                                            val charAlpha = (0.62f + 0.38f * charProm).coerceIn(0f, 1f)
                                            Box(
                                                modifier = Modifier.graphicsLayer {
                                                    alpha = charAlpha
                                                    translationY = floatArcY
                                                    scaleX = charScale
                                                    scaleY = charScale
                                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                                                },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = glyph,
                                                    style = normalStyle,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.graphicsLayer {
                                                        alpha = (1f - charProm * 0.85f).coerceIn(0f, 1f)
                                                    }
                                                )
                                                Text(
                                                    text = glyph,
                                                    style = boldStyle,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.graphicsLayer {
                                                        alpha = charProm.coerceIn(0f, 1f)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    val rtlFloatY = if (isRtl && preW > 0f && frameNowMs < wordTiming.timeMs + 160L) {
                                        -sin(preW * PI).toFloat() * (fontSp * 0.18f * density) * (1f - postSettle)
                                    } else 0f
                                    val renderMorph = if (!animationsEnabled) 0.90f else effectiveWordProminence
                                    Box(
                                        modifier = Modifier.graphicsLayer {
                                            translationY = rtlFloatY
                                        },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = tokenText,
                                            style = normalStyle,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.graphicsLayer {
                                                alpha = (1f - renderMorph * 0.85f).coerceIn(0f, 1f)
                                            }
                                        )
                                        Text(
                                            text = tokenText,
                                            style = boldStyle,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.graphicsLayer {
                                                alpha = renderMorph.coerceIn(0f, 1f)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            ) { measurables, layoutConstraints ->
                val unboundedChild = layoutConstraints.copy(minWidth = 0, minHeight = 0, maxWidth = Constraints.Infinity, maxHeight = Constraints.Infinity)
                val placeables = measurables.map { it.measure(unboundedChild) }

                val desiredW = ceil(gridPlan.maxRowWidthPx).toInt().coerceAtLeast(1)
                val layoutW = if (layoutConstraints.hasBoundedWidth) {
                    desiredW.coerceIn(layoutConstraints.minWidth, layoutConstraints.maxWidth)
                } else {
                    desiredW.coerceAtLeast(layoutConstraints.minWidth)
                }

                val desiredH = ceil(effectiveViewportH).toInt().coerceAtLeast(1)
                val layoutH = if (layoutConstraints.hasBoundedHeight) {
                    desiredH.coerceIn(layoutConstraints.minHeight, layoutConstraints.maxHeight)
                } else {
                    desiredH.coerceAtLeast(layoutConstraints.minHeight)
                }

                layout(layoutW, layoutH) {
                    val centerX = layoutW * 0.5f
                    val curScrollY = scrollYAnim.value
                    val verticalPad = ((layoutH - gridPlan.totalContentHeightPx).coerceAtLeast(0f)) * 0.5f
                    for (placement in gridPlan.placements) {
                        val placeable = placeables.getOrNull(placement.wordIndex) ?: continue
                        val x = (centerX + placement.offsetFromCenterXPx - placeable.width * 0.5f).roundToInt()
                        val y = (verticalPad + placement.centerYPx - curScrollY - placeable.height * 0.5f).roundToInt()
                        placeable.placeWithLayer(x, y)
                    }
                }
            }
        }
    }
}

private fun resolveKineticSingleLineStyle(
    text: String,
    animationStyle: ModernLyricAnimationStyle,
    intensity: Float,
    animationsEnabled: Boolean,
    fontSp: Float,
    isPrimary: Boolean
): TextStyle {
    val isRtl = containsRtlScript(text)
    val brush = when (animationStyle) {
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

    return if (isPrimary && animationsEnabled && animationStyle != ModernLyricAnimationStyle.MINIMAL) {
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
}

/**
 * Floating letter-by-letter pre-zoom renderer for LINE_BY_LINE mode across Modern Kinetic and Classic styles.
 * Wraps words naturally across multiple lines without any 4-word cutoff while preserving cursive RTL ligatures.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LineByLinePreZoomText(
    line: LyricLine,
    clockProvider: () -> Long,
    style: TextStyle,
    modifier: Modifier = Modifier,
    timedWords: List<LyricWord> = remember(line) { buildTimedWordsForLine(line, isSynced = true) },
    isSynced: Boolean = true,
    charPreZoomEnabled: Boolean = true,
    animationsEnabled: Boolean = true,
    textColorOverride: Color? = null
) {
    val isRtl = remember(line.text) { containsRtlScript(line.text) }
    val resolvedStyle = remember(style, textColorOverride, isRtl) {
        val base = if (textColorOverride != null) style.copy(color = textColorOverride) else style
        base.copy(textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content)
    }

    if (!charPreZoomEnabled || !animationsEnabled || !isSynced || timedWords.isEmpty() || line.text.isBlank()) {
        CompositionLocalProvider(
            LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
        ) {
            Text(
                text = line.text,
                style = resolvedStyle,
                textAlign = TextAlign.Center,
                maxLines = 8,
                softWrap = true,
                overflow = TextOverflow.Ellipsis,
                modifier = modifier
            )
        }
        return
    }

    val avgWordDurMs = remember(timedWords) { computeAverageWordDurationMs(timedWords) }
    val density = LocalDensity.current.density
    val fontSp = resolvedStyle.fontSize.value.takeIf { it > 0f } ?: 22f
    var frameNowMs by remember(line, timedWords) { mutableLongStateOf(clockProvider()) }

    LaunchedEffect(line, timedWords) {
        frameNowMs = clockProvider()
        while (isActive) {
            withFrameNanos {
                val nextNow = clockProvider()
                if (nextNow != frameNowMs) frameNowMs = nextNow
            }
        }
    }

    val wordGraphemes = remember(timedWords) {
        timedWords.map { splitGraphemesForPreZoom(it.text) }
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        FlowRow(
            modifier = modifier.clearAndSetSemantics {
                this.text = AnnotatedString(line.text)
            },
            horizontalArrangement = Arrangement.spacedBy((fontSp * 0.28f).dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy((fontSp * 0.14f).dp, Alignment.CenterVertically)
        ) {
            timedWords.forEachIndexed { wIdx, word ->
                val glyphs = wordGraphemes[wIdx]
                val postSettle = if (frameNowMs >= word.timeMs) {
                    ((frameNowMs - word.timeMs).toFloat() / 180f).coerceIn(0f, 1f)
                } else 0f

                if (isRtl || glyphs.size <= 1) {
                    val w = computeCharPreZoomWeights(
                        wordStartMs = word.timeMs,
                        avgWordDurMs = avgWordDurMs,
                        charCount = 1,
                        nowMs = frameNowMs
                    ).firstOrNull() ?: 1f
                    val charScale = 0.90f + 0.16f * w - 0.06f * w * postSettle
                    val floatY = -sin(w * PI).toFloat() * (fontSp * 0.20f * density) * (1f - postSettle)
                    val charAlpha = (0.64f + 0.36f * w).coerceIn(0f, 1f)
                    Text(
                        text = word.text,
                        style = resolvedStyle,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.graphicsLayer {
                            alpha = charAlpha
                            translationY = floatY
                            scaleX = charScale
                            scaleY = charScale
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                        }
                    )
                } else {
                    val charWeights = computeCharPreZoomWeights(
                        wordStartMs = word.timeMs,
                        avgWordDurMs = avgWordDurMs,
                        charCount = glyphs.size,
                        nowMs = frameNowMs
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        glyphs.forEachIndexed { cIdx, glyph ->
                            val cw = charWeights.getOrElse(cIdx) { 1f }.coerceIn(0f, 1f)
                            val charScale = 0.90f + 0.16f * cw - 0.06f * cw * postSettle
                            val floatY = -sin(cw * PI).toFloat() * (fontSp * 0.20f * density) * (1f - postSettle)
                            val charAlpha = (0.64f + 0.36f * cw).coerceIn(0f, 1f)
                            Text(
                                text = glyph,
                                style = resolvedStyle,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.graphicsLayer {
                                    alpha = charAlpha
                                    translationY = floatY
                                    scaleX = charScale
                                    scaleY = charScale
                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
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
    val style = remember(text, animationStyle, intensity, animationsEnabled, fontSp, isPrimary) {
        resolveKineticSingleLineStyle(
            text = text,
            animationStyle = animationStyle,
            intensity = intensity,
            animationsEnabled = animationsEnabled,
            fontSp = fontSp,
            isPrimary = isPrimary
        )
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        Text(
            text = text,
            style = style,
            textAlign = TextAlign.Center,
            maxLines = 8,
            softWrap = true,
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
        val durationMs = (145f / speed.coerceIn(0.5f, 1.8f)).toInt().coerceIn(85, 220)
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
            constraints = Constraints(maxWidth = w),
            maxLines = 6,
            softWrap = true
        )
        val bmpW = layout.size.width.coerceIn(2, w)
        val bmpH = layout.size.height.coerceIn(2, (snapshot.fontSp * density * 8.0f).roundToInt().coerceAtLeast(48))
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
    val alphaOut = (1f - p).coerceIn(0f, 1f).pow(1.25f)
    val blockSize = (1f + 20f * p.pow(1.15f)).roundToInt().coerceIn(1, 22)

    val canvasHeightDp = with(LocalDensity.current) {
        (rasterizedBitmap?.height?.toFloat() ?: (snapshot.fontSp * density * 2.2f))
            .coerceAtLeast(snapshot.fontSp * density * 2.2f)
            .toDp()
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(canvasHeightDp)
            .zIndex(5f)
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
