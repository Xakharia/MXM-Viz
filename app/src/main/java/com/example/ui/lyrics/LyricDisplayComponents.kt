package com.example.ui.lyrics

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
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
import com.example.model.LyricFontFamily
import com.example.model.LyricFontSize
import com.example.model.LyricLine
import com.example.model.LyricTransitionEffect
import com.example.model.LyricVisualEffect
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.PlaybackMetadata
import com.example.model.WordZoomLevel
import com.example.ui.theme.toComposeFontFamily
import kotlinx.coroutines.delay

/**
 * Detects Persian/Farsi, Arabic, and general RTL script characters so lyrics
 * automatically render right-to-left with proper bidirectional ordering.
 */
fun containsRtlScript(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        val inRtlBlock = cp in 0x0600..0x06FF || // Arabic & Persian/Farsi
            cp in 0x0750..0x077F || // Arabic Supplement
            cp in 0x0870..0x08FF || // Arabic Extended-A / Extended-B
            cp in 0xFB50..0xFDFF || // Arabic Presentation Forms-A
            cp in 0xFE70..0xFEFF || // Arabic Presentation Forms-B
            cp in 0x0590..0x05FF    // Hebrew
        if (inRtlBlock) return true
        val dir = Character.getDirectionality(cp)
        if (dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
        ) {
            return true
        }
        i += Character.charCount(cp)
    }
    return false
}

/**
 * Wraps [AnimatedLyricLineBanner] with smooth fade-in / fade-out when a lyric's time
 * finishes so expired lyrics fade away cleanly instead of disappearing abruptly or staying stuck.
 */
@Composable
fun TimedLyricBannerHost(
    lyricText: String?,
    fontSize: LyricFontSize,
    transitionEffect: LyricTransitionEffect,
    onCycleFontSize: () -> Unit,
    onCycleTransitionEffect: () -> Unit,
    modifier: Modifier = Modifier,
    previousLyric: String? = null,
    nextLyric: String? = null,
    fontFamily: LyricFontFamily = LyricFontFamily.DEFAULT,
    visualEffect: LyricVisualEffect = LyricVisualEffect.NONE,
    wordMode: ModernLyricWordMode = ModernLyricWordMode.LINE_BY_LINE,
    wordZoomLevel: WordZoomLevel = WordZoomLevel.ZOOM_2X,
    wordGapScale: Float = 1.0f,
    charPreZoomEnabled: Boolean = true,
    activeLine: LyricLine? = null,
    allLines: List<LyricLine> = emptyList(),
    playback: PlaybackMetadata = PlaybackMetadata(),
    syncOffsetMs: Long = 0L,
    isSyncedLyrics: Boolean = true,
    onLongClickBanner: () -> Unit = onCycleTransitionEffect,
    longClickLabel: String = "Show big lyrics on visualizer",
    containerColor: Color = Color.Black.copy(alpha = 0.65f),
    borderColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
    textColor: Color = MaterialTheme.colorScheme.primary
) {
    var lastVisibleLine by remember { mutableStateOf(lyricText.orEmpty()) }
    var lastVisibleLineObj by remember { mutableStateOf(activeLine) }

    if (!lyricText.isNullOrBlank()) {
        lastVisibleLine = lyricText
        lastVisibleLineObj = activeLine
    }

    AnimatedVisibility(
        visible = !lyricText.isNullOrBlank(),
        enter = fadeIn(tween(durationMillis = 240, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(durationMillis = 420, easing = FastOutSlowInEasing)),
        modifier = modifier
    ) {
        AnimatedLyricLineBanner(
            lyricText = lastVisibleLine,
            fontSize = fontSize,
            fontFamily = fontFamily,
            transitionEffect = transitionEffect,
            visualEffect = visualEffect,
            wordMode = wordMode,
            wordZoomLevel = wordZoomLevel,
            wordGapScale = wordGapScale,
            charPreZoomEnabled = charPreZoomEnabled,
            activeLine = lastVisibleLineObj,
            allLines = allLines,
            playback = playback,
            syncOffsetMs = syncOffsetMs,
            isSyncedLyrics = isSyncedLyrics,
            onCycleFontSize = onCycleFontSize,
            onCycleTransitionEffect = onCycleTransitionEffect,
            onLongClickBanner = onLongClickBanner,
            longClickLabel = longClickLabel,
            containerColor = containerColor,
            borderColor = borderColor,
            textColor = textColor
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AnimatedLyricLineBanner(
    lyricText: String,
    fontSize: LyricFontSize,
    transitionEffect: LyricTransitionEffect,
    onCycleFontSize: () -> Unit,
    onCycleTransitionEffect: () -> Unit,
    modifier: Modifier = Modifier,
    previousLyric: String? = null,
    nextLyric: String? = null,
    fontFamily: LyricFontFamily = LyricFontFamily.DEFAULT,
    visualEffect: LyricVisualEffect = LyricVisualEffect.NONE,
    wordMode: ModernLyricWordMode = ModernLyricWordMode.LINE_BY_LINE,
    wordZoomLevel: WordZoomLevel = WordZoomLevel.ZOOM_2X,
    wordGapScale: Float = 1.0f,
    charPreZoomEnabled: Boolean = true,
    activeLine: LyricLine? = null,
    allLines: List<LyricLine> = emptyList(),
    playback: PlaybackMetadata = PlaybackMetadata(),
    syncOffsetMs: Long = 0L,
    isSyncedLyrics: Boolean = true,
    onLongClickBanner: () -> Unit = onCycleTransitionEffect,
    longClickLabel: String = "Show big lyrics on visualizer",
    containerColor: Color = Color.Black.copy(alpha = 0.65f),
    borderColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
    textColor: Color = MaterialTheme.colorScheme.primary
) {
    val clockProvider = rememberSyncedLyricClockMs(playback, syncOffsetMs)
    val isRtl = remember(lyricText) { containsRtlScript(lyricText) }
    var feedbackLabel by remember { mutableStateOf<String?>(null) }
    var firstFontRender by remember { mutableStateOf(true) }
    var firstEffectRender by remember { mutableStateOf(true) }

    LaunchedEffect(fontSize) {
        if (firstFontRender) {
            firstFontRender = false
        } else {
            feedbackLabel = "Font: ${fontSize.label}"
        }
    }
    LaunchedEffect(transitionEffect) {
        if (firstEffectRender) {
            firstEffectRender = false
        } else {
            feedbackLabel = "Effect: ${transitionEffect.label}"
        }
    }
    LaunchedEffect(feedbackLabel) {
        if (feedbackLabel != null) {
            delay(1800)
            feedbackLabel = null
        }
    }

    val appearance = remember(visualEffect, textColor) {
        resolveLyricEffectAppearance(
            effect = visualEffect,
            baseTextColor = textColor,
            baseShadowColor = Color.Black.copy(alpha = 0.65f),
            isAutoColor = true
        )
    }

    val composeFont = fontFamily.toComposeFontFamily()
    val shape = RoundedCornerShape(14.dp)
    Surface(
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .clip(shape)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = "Change lyric font size",
                onLongClickLabel = longClickLabel,
                onClick = onCycleFontSize,
                onLongClick = onLongClickBanner
            )
            .testTag("lyric_banner_interactive")
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp)
                .clipToBounds()
        ) {
            val density = LocalDensity.current
            val extraPadDp = if (visualEffect != LyricVisualEffect.NONE) 24.dp else 0.dp
            val availWidthPx = (with(density) { (maxWidth - extraPadDp).toPx() }).coerceAtLeast(24f)
            val availBannerHeightPx = with(density) { 108.dp.toPx() }
            val fittedOverlaySp = if (wordMode == ModernLyricWordMode.WORD_BY_WORD && isSyncedLyrics) {
                rememberFittedMultiLineWordFontSp(
                    allLines = allLines,
                    fallbackText = lyricText,
                    maxWidthPx = availWidthPx,
                    maxHeightPx = availBannerHeightPx,
                    targetBaseSp = fontSize.overlaySp,
                    fontFamily = composeFont,
                    wordZoomEnabled = true,
                    wordZoomLevel = wordZoomLevel,
                    wordGapScale = wordGapScale,
                    minSp = 11f
                )
            } else {
                rememberFittedMultiLineFontSp(
                    allLines = allLines,
                    fallbackText = lyricText,
                    maxWidthPx = availWidthPx,
                    maxHeightPx = availBannerHeightPx,
                    targetBaseSp = fontSize.overlaySp,
                    fontFamily = composeFont,
                    fontWeight = FontWeight.Bold,
                    minSp = 11f
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = (fittedOverlaySp * 1.42f).dp)
                        .padding(
                            horizontal = if (visualEffect != LyricVisualEffect.NONE) 12.dp else 0.dp,
                            vertical = if (visualEffect != LyricVisualEffect.NONE) 8.dp else 0.dp
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (visualEffect != LyricVisualEffect.NONE) {
                        LyricTextEffectAura(
                            effect = visualEffect,
                            lineKey = lyricText,
                            textBaselineFractionY = 0.62f,
                            compact = true,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                    AnimatedContent(
                        targetState = lyricText,
                        contentAlignment = Alignment.Center,
                        transitionSpec = {
                            val exitMs = 170
                            val enterDelay = 175
                            val enterMs = 200
                            val anim = when (transitionEffect) {
                                LyricTransitionEffect.NORMAL -> {
                                    EnterTransition.None togetherWith ExitTransition.None
                                }
                                LyricTransitionEffect.SCROLL_UP -> {
                                    (slideInVertically(
                                        tween(enterMs, delayMillis = enterDelay, easing = FastOutSlowInEasing)
                                    ) { h -> h / 2 } +
                                        fadeIn(tween(enterMs, delayMillis = enterDelay, easing = FastOutSlowInEasing))) togetherWith
                                        (slideOutVertically(tween(exitMs, easing = FastOutSlowInEasing)) { h -> -h } +
                                            fadeOut(tween(exitMs, easing = FastOutSlowInEasing)))
                                }
                                LyricTransitionEffect.SLIDE_RTL -> {
                                    (slideInHorizontally(
                                        tween(enterMs, delayMillis = enterDelay, easing = FastOutSlowInEasing)
                                    ) { width -> width } +
                                        fadeIn(tween(enterMs, delayMillis = enterDelay))) togetherWith
                                        (slideOutVertically(tween(exitMs, easing = FastOutSlowInEasing)) { h -> -h } +
                                            fadeOut(tween(exitMs)))
                                }
                                LyricTransitionEffect.FLOW -> {
                                    (slideInVertically(
                                        animationSpec = tween(enterMs, delayMillis = enterDelay, easing = FastOutSlowInEasing)
                                    ) { h -> h / 2 } +
                                        fadeIn(tween(enterMs, delayMillis = enterDelay)) +
                                        scaleIn(
                                            initialScale = 0.94f,
                                            animationSpec = tween(enterMs, delayMillis = enterDelay, easing = FastOutSlowInEasing)
                                        )) togetherWith
                                        (slideOutVertically(tween(exitMs, easing = FastOutSlowInEasing)) { h -> -h } +
                                            fadeOut(tween(exitMs)) +
                                            scaleOut(
                                                targetScale = 1.04f,
                                                animationSpec = tween(exitMs)
                                            ))
                                }
                            }
                            anim.using(SizeTransform(clip = true) { _, _ ->
                                tween(durationMillis = enterDelay + enterMs, easing = FastOutSlowInEasing)
                            })
                        },
                        label = "lyricBannerTransition"
                    ) { currentLine ->
                        val lineRtl = remember(currentLine) { containsRtlScript(currentLine) }
                        val lineStyle = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = composeFont,
                            fontSize = fittedOverlaySp.sp,
                            lineHeight = (fittedOverlaySp * 1.24f).sp,
                            fontWeight = FontWeight.Bold,
                            textDirection = if (lineRtl) TextDirection.Rtl else TextDirection.Content,
                            shadow = if (visualEffect != LyricVisualEffect.NONE) {
                                Shadow(
                                    color = appearance.shadowColor,
                                    offset = Offset(2f, 3f),
                                    blurRadius = appearance.shadowBlur
                                )
                            } else {
                                Shadow(
                                    color = Color.Black.copy(alpha = 0.82f),
                                    offset = Offset(2f, 3f),
                                    blurRadius = 6f
                                )
                            }
                        )
                        val resolvedLine = remember(activeLine, currentLine, allLines) {
                            activeLine?.takeIf { it.text == currentLine }
                                ?: allLines.firstOrNull { it.text == currentLine }
                                ?: LyricLine(timeMs = 0L, text = currentLine, endTimeMs = 4000L)
                        }
                        val wordTokens = remember(resolvedLine, wordMode, isSyncedLyrics) {
                            if (wordMode == ModernLyricWordMode.WORD_BY_WORD) {
                                buildTimedWordsForLine(resolvedLine, isSynced = isSyncedLyrics)
                            } else {
                                emptyList()
                            }
                        }

                        CompositionLocalProvider(
                            LocalLayoutDirection provides if (lineRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                        ) {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                if (wordTokens.isNotEmpty()) {
                                    FourWordZoomLine(
                                        words = wordTokens,
                                        fullText = currentLine,
                                        clockProvider = clockProvider,
                                        wordZoomEnabled = true,
                                        neonStyle = ModernLyricNeonStyle.SMOOTH,
                                        intensity = 1.0f,
                                        speed = 1.0f,
                                        animationsEnabled = true,
                                        fontSp = fittedOverlaySp,
                                        fontFamily = composeFont,
                                        activeColor = appearance.textColor,
                                        inactiveColor = appearance.textColor.copy(alpha = 0.60f),
                                        useNeonGradientBrush = false,
                                        shadowColor = appearance.shadowColor,
                                        wordZoomLevel = wordZoomLevel,
                                        wordGapScale = wordGapScale,
                                        charPreZoomEnabled = charPreZoomEnabled,
                                        maxViewportWidthPx = availWidthPx,
                                        maxViewportHeightPx = availBannerHeightPx,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    if (visualEffect != LyricVisualEffect.NONE) {
                                        LyricCastShadowText(
                                            text = currentLine,
                                            style = lineStyle,
                                            effect = visualEffect,
                                            appearance = appearance,
                                            maxLines = 4,
                                            modifier = Modifier.wrapContentWidth()
                                        )
                                    }
                                    if (charPreZoomEnabled && isSyncedLyrics && resolvedLine.text.isNotBlank()) {
                                        LineByLinePreZoomText(
                                            line = resolvedLine,
                                            clockProvider = clockProvider,
                                            style = lineStyle,
                                            isSynced = true,
                                            charPreZoomEnabled = true,
                                            animationsEnabled = true,
                                            textColorOverride = appearance.textColor,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        Text(
                                            text = currentLine,
                                            style = lineStyle,
                                            textAlign = TextAlign.Center,
                                            color = appearance.textColor,
                                            maxLines = 4,
                                            softWrap = true,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.wrapContentWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = feedbackLabel != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isRtl) Arrangement.Start else Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = feedbackLabel.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.testTag("lyric_banner_feedback")
                        )
                    }
                }
            }
        }
    }
}
