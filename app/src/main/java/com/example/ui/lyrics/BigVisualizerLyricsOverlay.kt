package com.example.ui.lyrics

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.BigLyricAnimation
import com.example.model.BigLyricColorOption
import com.example.model.LyricFontFamily
import com.example.model.LyricFontSize
import com.example.model.LyricLine
import com.example.model.LyricVisualEffect
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.model.WordZoomLevel
import com.example.ui.theme.toComposeFontFamily
import com.example.ui.visualizer.resolveVisualizerPalette
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

@Immutable
data class BigLyricResolvedColors(
    val textColor: Color,
    val shadowColor: Color,
    val accentBurstColor: Color
)

private class StageTransitionState(
    initialLine: String
) {
    var lastInput: String = initialLine
    var targetLine: String = initialLine
    var outgoingLine: String? = null
    var animStartedForLine: String = initialLine
}

private fun sampleCenterBitmapColor(bmp: Bitmap?): Color? {
    if (bmp == null || bmp.width <= 0 || bmp.height <= 0) return null
    val startX = (bmp.width * 0.25f).toInt().coerceIn(0, bmp.width - 1)
    val endX = (bmp.width * 0.75f).toInt().coerceIn(startX + 1, bmp.width)
    val startY = (bmp.height * 0.25f).toInt().coerceIn(0, bmp.height - 1)
    val endY = (bmp.height * 0.75f).toInt().coerceIn(startY + 1, bmp.height)
    val stepX = ((endX - startX) / 5).coerceAtLeast(1)
    val stepY = ((endY - startY) / 5).coerceAtLeast(1)

    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var count = 0
    var y = startY
    while (y < endY) {
        var x = startX
        while (x < endX) {
            val px = bmp.getPixel(x, y)
            rSum += android.graphics.Color.red(px)
            gSum += android.graphics.Color.green(px)
            bSum += android.graphics.Color.blue(px)
            count++
            x += stepX
        }
        y += stepY
    }
    if (count == 0) return null
    return Color(
        red = (rSum / count).toInt().coerceIn(0, 255),
        green = (gSum / count).toInt().coerceIn(0, 255),
        blue = (bSum / count).toInt().coerceIn(0, 255)
    )
}

private fun contrastRatio(a: Color, b: Color): Float {
    val l1 = a.luminance()
    val l2 = b.luminance()
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05f) / (darker + 0.05f)
}

private fun colorDistance(a: Color, b: Color): Float {
    val dr = a.red - b.red
    val dg = a.green - b.green
    val db = a.blue - b.blue
    return kotlin.math.sqrt(dr * dr + dg * dg + db * db)
}

/**
 * Automatically selects a high-contrast, highly legible lyric color against both
 * the album artwork backdrop and the active visualizer foreground/style.
 */
fun resolveBigLyricColors(
    config: VisualizerConfig,
    albumBitmap: Bitmap?,
    albumPrimary: Color?,
    albumSecondary: Color?
): BigLyricResolvedColors {
    val palette = resolveVisualizerPalette(config, albumPrimary, albumSecondary)
    val baseBg = if (config.useOledBlackBg) Color.Black else Color(config.backgroundHex)

    val styleSurfaceColor = when (config.activeStyle) {
        VisualizerStyle.GOLD_WATTS_VU -> Color(0xFFE0B437)
        VisualizerStyle.VFD_STEREO_VU -> Color(0xFF0A1014)
        else -> baseBg
    }

    val sampledAlbumCenter = if (config.showAlbumArtBg && albumBitmap != null && !config.useOledBlackBg) {
        sampleCenterBitmapColor(albumBitmap)
    } else {
        null
    }

    val effectiveBackdrop = when {
        config.activeStyle == VisualizerStyle.GOLD_WATTS_VU -> styleSurfaceColor
        sampledAlbumCenter != null -> lerp(baseBg, sampledAlbumCenter, 0.35f)
        else -> styleSurfaceColor
    }

    if (config.bigLyricColor != BigLyricColorOption.AUTO) {
        val chosen = Color(config.bigLyricColor.argbHex ?: 0xFFFFFFFF)
        val shadow = if (chosen.luminance() > 0.38f) {
            Color.Black.copy(alpha = 0.78f)
        } else {
            Color.White.copy(alpha = 0.72f)
        }
        return BigLyricResolvedColors(
            textColor = chosen,
            shadowColor = shadow,
            accentBurstColor = chosen
        )
    }

    val candidates = listOf(
        Color(0xFFF8FAFF),
        Color(0xFF0B0E16),
        Color(0xFFFFF3B0),
        Color(0xFF80F5FF),
        Color(0xFFFF9EC4)
    )

    val best = candidates.maxByOrNull { candidate ->
        val bgContrast = contrastRatio(candidate, effectiveBackdrop)
        val artContrast = sampledAlbumCenter?.let { contrastRatio(candidate, it) } ?: bgContrast
        val minBackdropContrast = min(bgContrast, artContrast * 0.92f)
        val visSeparation = colorDistance(candidate, palette.primary.copy(alpha = 1f))
        val visContrast = contrastRatio(candidate, palette.primary.copy(alpha = 1f))
        minBackdropContrast * 1.4f + visSeparation * 2.2f + visContrast * 0.35f
    } ?: Color.White

    val shadow = if (best.luminance() > 0.42f) {
        Color.Black.copy(alpha = 0.82f)
    } else {
        Color(0xFFFFF7D6).copy(alpha = 0.72f)
    }

    return BigLyricResolvedColors(
        textColor = best,
        shadowColor = shadow,
        accentBurstColor = palette.highlight.copy(alpha = 1f)
    )
}

@Composable
fun BigVisualizerLyricsOverlay(
    lyricText: String,
    config: VisualizerConfig,
    albumBitmap: Bitmap?,
    albumPrimary: Color?,
    albumSecondary: Color?,
    modifier: Modifier = Modifier,
    previousLyric: String? = null,
    nextLyric: String? = null,
    activeLine: LyricLine? = null,
    allLines: List<LyricLine> = emptyList(),
    playback: PlaybackMetadata = PlaybackMetadata(),
    syncOffsetMs: Long = 0L,
    isSyncedLyrics: Boolean = true,
    onUpdatePosition: ((Float, Float) -> Unit)? = null,
    onDoubleTapLyric: (() -> Unit)? = null
) {
    val clockProvider = rememberSyncedLyricClockMs(playback, syncOffsetMs)

    val resolvedColors = remember(
        config.bigLyricColor,
        config.colorScheme,
        config.backgroundHex,
        config.useOledBlackBg,
        config.showAlbumArtBg,
        config.styleIndex,
        albumBitmap,
        albumPrimary,
        albumSecondary
    ) {
        resolveBigLyricColors(config, albumBitmap, albumPrimary, albumSecondary)
    }

    val appearance = remember(
        config.lyricVisualEffect,
        resolvedColors.textColor,
        resolvedColors.shadowColor,
        config.bigLyricColor
    ) {
        resolveLyricEffectAppearance(
            effect = config.lyricVisualEffect,
            baseTextColor = resolvedColors.textColor,
            baseShadowColor = resolvedColors.shadowColor,
            isAutoColor = config.bigLyricColor == BigLyricColorOption.AUTO
        )
    }

    val opacity = ((100 - config.bigLyricTransparencyPercent.coerceIn(0, 85)) / 100f)
        .coerceIn(0.15f, 1.0f)

    val state = remember { StageTransitionState(lyricText) }
    val progress = remember { Animatable(1f) }
    val visibilityAlpha = remember { Animatable(if (lyricText.isBlank()) 0f else 1f) }
    var stageClearedTick by remember { mutableStateOf(0) }

    if (lyricText != state.lastInput) {
        if (lyricText.isNotBlank()) {
            val hadVisibleLine = state.targetLine.isNotBlank() && visibilityAlpha.value > 0.05f
            state.outgoingLine = if (hadVisibleLine) state.targetLine else null
            state.targetLine = lyricText
        }
        state.lastInput = lyricText
    }

    var dragFracX by remember { mutableFloatStateOf(config.bigLyricOffsetX.coerceIn(-0.42f, 0.42f)) }
    var dragFracY by remember { mutableFloatStateOf(config.bigLyricOffsetY.coerceIn(-0.42f, 0.42f)) }
    LaunchedEffect(config.bigLyricOffsetX, config.bigLyricOffsetY) {
        dragFracX = config.bigLyricOffsetX.coerceIn(-0.42f, 0.42f)
        dragFracY = config.bigLyricOffsetY.coerceIn(-0.42f, 0.42f)
    }

    LaunchedEffect(lyricText, config.bigLyricAnimation) {
        if (lyricText.isBlank()) {
            visibilityAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 440, easing = FastOutSlowInEasing)
            )
            state.targetLine = ""
            state.outgoingLine = null
            stageClearedTick++
        } else {
            val durationMs = when (config.bigLyricAnimation) {
                BigLyricAnimation.SCROLL_UP -> 460
                BigLyricAnimation.TOP_ZOOM_SCROLL -> 540
                BigLyricAnimation.FLY_IN_OUT -> 460
                BigLyricAnimation.ROTATE -> 500
                BigLyricAnimation.DISTORTION -> 500
                BigLyricAnimation.BOUNCE -> 560
            }
            launch {
                if (visibilityAlpha.value < 0.99f) {
                    visibilityAlpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                    )
                }
            }
            progress.snapTo(0f)
            state.animStartedForLine = lyricText
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing)
            )
            // Once outgoing animation finishes, drop outgoingLine so only active line remains.
            state.outgoingLine = null
            stageClearedTick++
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer {
                alpha = opacity * visibilityAlpha.value.coerceIn(0f, 1f)
            }
            .testTag("big_visualizer_lyrics_overlay"),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        val stageMin = min(maxWidth.value, maxHeight.value)
        val sizeMult = when (config.lyricFontSize) {
            LyricFontSize.NORMAL -> 1.0f
            LyricFontSize.BIG -> 1.18f
            LyricFontSize.VERY_BIG -> 1.36f
        }
        val baseSp = (stageMin * 0.088f).coerceIn(18f, 34f)
        val targetFontSp = (baseSp * sizeMult).coerceIn(18f, 44f)

        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val availLineWidthPx = (widthPx - with(density) { 48.dp.toPx() }).coerceAtLeast(24f)
        val availLineHeightPx = (heightPx * 0.45f).coerceAtLeast(24f)

        val fittedFontSp = if (config.classicWordMode == ModernLyricWordMode.WORD_BY_WORD && isSyncedLyrics) {
            rememberFittedFourWordFontSp(
                allLines = allLines,
                fallbackText = lyricText,
                maxWidthPx = availLineWidthPx,
                maxHeightPx = availLineHeightPx,
                targetBaseSp = targetFontSp,
                fontFamily = config.lyricFontFamily.toComposeFontFamily(),
                wordZoomEnabled = true,
                wordZoomLevel = config.wordZoomLevel,
                wordGapScale = config.wordGapScale
            )
        } else {
            rememberFittedSingleLineFontSp(
                allLines = allLines,
                fallbackText = lyricText,
                maxWidthPx = availLineWidthPx,
                maxHeightPx = availLineHeightPx,
                targetBaseSp = targetFontSp,
                fontFamily = config.lyricFontFamily.toComposeFontFamily(),
                fontWeight = FontWeight.ExtraBold,
                zoomHeadroom = 1.04f
            )
        }

        val slotOffsetPx = (heightPx * 0.21f).coerceIn(
            with(density) { 54.dp.toPx() },
            with(density) { 108.dp.toPx() }
        )
        val topAnchorY = -slotOffsetPx * 0.42f

        @Suppress("UNUSED_EXPRESSION")
        stageClearedTick

        val activeText = state.targetLine
        val outgoingText = state.outgoingLine

        val progressProvider: () -> Float = {
            if (state.targetLine != state.animStartedForLine) 0f else progress.value.coerceIn(0f, 1f)
        }

        val activeAnchorY = if (config.bigLyricAnimation == BigLyricAnimation.TOP_ZOOM_SCROLL) topAnchorY else 0f

        val dragModifier = Modifier
            .pointerInput(widthPx, heightPx, onUpdatePosition) {
                detectDragGestures(
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragFracX = (dragFracX + dragAmount.x / widthPx).coerceIn(-0.42f, 0.42f)
                        dragFracY = (dragFracY + dragAmount.y / heightPx).coerceIn(-0.42f, 0.42f)
                    },
                    onDragEnd = { onUpdatePosition?.invoke(dragFracX, dragFracY) },
                    onDragCancel = { onUpdatePosition?.invoke(dragFracX, dragFracY) }
                )
            }
            .testTag("big_lyric_draggable_container")

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = dragFracX * widthPx
                    translationY = dragFracY * heightPx
                },
            contentAlignment = Alignment.Center
        ) {
            if (activeText.isNotBlank()) {
                if (config.lyricVisualEffect != LyricVisualEffect.NONE) {
                    Box(
                        modifier = Modifier
                            .wrapContentWidth()
                            .widthIn(min = 220.dp, max = (this@BoxWithConstraints.maxWidth * 0.92f).coerceAtLeast(220.dp))
                            .padding(horizontal = 24.dp, vertical = 32.dp)
                            .graphicsLayer {
                                translationY = activeAnchorY
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        LyricTextEffectAura(
                            effect = config.lyricVisualEffect,
                            lineKey = activeText,
                            textBaselineFractionY = 0.62f,
                            compact = false,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }

                val hasOutgoing = !outgoingText.isNullOrBlank() && progressProvider() < 0.99f
                // Active line only (no persistent previous or next context lines)
                if (hasOutgoing) {
                    val outgoingTag = if (config.bigLyricAnimation == BigLyricAnimation.TOP_ZOOM_SCROLL) {
                        "big_lyric_zoomed_out_previous"
                    } else null
                    AnimatedBigLyricTextInstance(
                        text = outgoingText,
                        isIncoming = false,
                        hasOutgoing = true,
                        progressProvider = progressProvider,
                        animation = config.bigLyricAnimation,
                        fontFamily = config.lyricFontFamily,
                        fontSp = fittedFontSp,
                        appearance = appearance,
                        visualEffect = LyricVisualEffect.NONE,
                        wordMode = ModernLyricWordMode.LINE_BY_LINE,
                        resolvedLine = null,
                        clockProvider = clockProvider,
                        isSyncedLyrics = isSyncedLyrics,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        slotOffsetPx = slotOffsetPx,
                        topAnchorY = topAnchorY,
                        isPrimaryTag = false,
                        customTag = outgoingTag
                    )
                }

                val resolvedActiveLine = remember(activeLine, activeText, allLines) {
                    activeLine?.takeIf { it.text == activeText }
                        ?: allLines.firstOrNull { it.text == activeText }
                        ?: LyricLine(timeMs = 0L, text = activeText, endTimeMs = 4000L)
                }

                AnimatedBigLyricTextInstance(
                    text = activeText,
                    isIncoming = true,
                    hasOutgoing = hasOutgoing,
                    progressProvider = progressProvider,
                    animation = config.bigLyricAnimation,
                    fontFamily = config.lyricFontFamily,
                    fontSp = fittedFontSp,
                    appearance = appearance,
                    visualEffect = config.lyricVisualEffect,
                    wordMode = config.classicWordMode,
                    wordZoomLevel = config.wordZoomLevel,
                    wordGapScale = config.wordGapScale,
                    resolvedLine = resolvedActiveLine,
                    clockProvider = clockProvider,
                    isSyncedLyrics = isSyncedLyrics,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    slotOffsetPx = slotOffsetPx,
                    topAnchorY = topAnchorY,
                    isPrimaryTag = true,
                    dragModifier = dragModifier,
                    onDoubleTapLyric = onDoubleTapLyric
                )
            }
        }
    }
}

@Composable
private fun AnimatedBigLyricTextInstance(
    text: String,
    isIncoming: Boolean,
    hasOutgoing: Boolean,
    progressProvider: () -> Float,
    animation: BigLyricAnimation,
    fontFamily: LyricFontFamily,
    fontSp: Float,
    appearance: LyricEffectAppearance,
    visualEffect: LyricVisualEffect,
    wordMode: ModernLyricWordMode,
    resolvedLine: LyricLine?,
    clockProvider: () -> Long,
    isSyncedLyrics: Boolean,
    widthPx: Float,
    heightPx: Float,
    slotOffsetPx: Float,
    topAnchorY: Float,
    isPrimaryTag: Boolean,
    wordZoomLevel: WordZoomLevel = WordZoomLevel.ZOOM_2X,
    wordGapScale: Float = 1.0f,
    customTag: String? = null,
    dragModifier: Modifier = Modifier,
    onDoubleTapLyric: (() -> Unit)? = null
) {
    val isRtl = remember(text) { containsRtlScript(text) }
    val composeFont = fontFamily.toComposeFontFamily()

    val textStyle = MaterialTheme.typography.headlineMedium.copy(
        fontFamily = composeFont,
        fontSize = fontSp.sp,
        lineHeight = (fontSp * 1.20f).sp,
        fontWeight = FontWeight.ExtraBold,
        textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
        shadow = Shadow(
            color = appearance.shadowColor,
            offset = Offset(0f, 3f),
            blurRadius = appearance.shadowBlur
        )
    )

    val applyLayerTransform: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
        val rawP = progressProvider().coerceIn(0f, 1f)
        val exitCutoff = 0.46f
        val localP = when {
            !hasOutgoing -> rawP
            !isIncoming -> (rawP / exitCutoff).coerceIn(0f, 1f)
            else -> ((rawP - exitCutoff) / (1f - exitCutoff)).coerceIn(0f, 1f)
        }
        val ease = FastOutSlowInEasing.transform(localP)
        val easeOut = 1f - (1f - localP).pow(3)

        var alphaVal = 1f
        var scaleXVal = 1f
        var scaleYVal = 1f
        var transX = 0f
        var transY = 0f
        var rotZ = 0f
        var rotX = 0f

        if (hasOutgoing && isIncoming && rawP < exitCutoff) {
            alphaVal = 0f
            transY = slotOffsetPx * 0.35f
        } else if (hasOutgoing && !isIncoming && rawP >= exitCutoff) {
            alphaVal = 0f
            transY = -slotOffsetPx * 1.25f
        } else {
            when (animation) {
                BigLyricAnimation.SCROLL_UP -> {
                    if (isIncoming) {
                        transY = slotOffsetPx * 0.36f * (1f - ease)
                        val s = 0.92f + 0.08f * ease
                        scaleXVal = s
                        scaleYVal = s
                        alphaVal = (localP * 1.45f).coerceIn(0f, 1f)
                    } else {
                        transY = -slotOffsetPx * 1.25f * ease
                        val s = 1f - 0.32f * ease
                        scaleXVal = s
                        scaleYVal = s
                        alphaVal = (1f - ease).coerceIn(0f, 1f)
                    }
                }
                BigLyricAnimation.TOP_ZOOM_SCROLL -> {
                    if (isIncoming) {
                        transY = topAnchorY
                        val s = 0.94f + 0.06f * ease
                        scaleXVal = s
                        scaleYVal = s
                        alphaVal = (ease * 1.45f).coerceIn(0f, 1f)
                    } else {
                        val zoomOut = (1f - 0.56f * ease).coerceAtLeast(0.42f)
                        transY = topAnchorY - slotOffsetPx * 1.05f * ease
                        scaleXVal = zoomOut
                        scaleYVal = zoomOut
                        alphaVal = (1f - ease).coerceIn(0f, 1f).pow(1.1f)
                    }
                }
                BigLyricAnimation.FLY_IN_OUT -> {
                    val dir = if (isRtl) -1f else 1f
                    if (isIncoming) {
                        val inv = 1f - easeOut
                        transX = dir * widthPx * 0.28f * inv
                        transY = heightPx * 0.12f * inv
                        rotZ = dir * 7f * inv
                        alphaVal = (localP * 1.6f).coerceIn(0f, 1f)
                    } else {
                        val eIn = localP.pow(2)
                        transX = -dir * widthPx * 0.42f * eIn
                        transY = -slotOffsetPx * 1.05f * ease
                        rotZ = -dir * 7f * eIn
                        alphaVal = (1f - ease).coerceIn(0f, 1f)
                    }
                }
                BigLyricAnimation.ROTATE -> {
                    if (isIncoming) {
                        val inv = 1f - easeOut
                        rotZ = -26f * inv
                        rotX = -38f * inv
                        val s = 0.72f + 0.28f * easeOut
                        scaleXVal = s
                        scaleYVal = s
                        alphaVal = (localP * 1.6f).coerceIn(0f, 1f)
                    } else {
                        rotZ = 24f * localP
                        rotX = 38f * localP
                        transY = -slotOffsetPx * 0.95f * ease
                        val s = 1f - 0.28f * localP
                        scaleXVal = s
                        scaleYVal = s
                        alphaVal = (1f - ease).coerceIn(0f, 1f)
                    }
                }
                BigLyricAnimation.DISTORTION -> {
                    val decay = (1f - localP).coerceIn(0f, 1f)
                    val wave = sin(localP * 5f * PI.toFloat()) * decay
                    if (isIncoming) {
                        scaleXVal = 1f + 0.22f * wave
                        scaleYVal = 1f - 0.12f * wave
                        transX = 18f * sin(localP * 16f) * decay
                        rotZ = 4.5f * sin(localP * 12f) * decay
                        alphaVal = (localP * 1.5f).coerceIn(0f, 1f)
                    } else {
                        scaleXVal = 1f + 0.28f * localP
                        scaleYVal = (1f - 0.35f * localP).coerceAtLeast(0.4f)
                        transX = -22f * sin(localP * 16f) * decay
                        transY = -slotOffsetPx * 0.95f * ease
                        alphaVal = (1f - ease).coerceIn(0f, 1f)
                    }
                }
                BigLyricAnimation.BOUNCE -> {
                    if (isIncoming) {
                        val damp = exp(-localP * 4.2f)
                        val bounceOsc = abs(cos(localP * 2.5f * PI.toFloat())) * damp
                        transY = -heightPx * 0.20f * bounceOsc
                        val squash = sin(localP * 3.0f * PI.toFloat()) * 0.14f * damp
                        scaleXVal = 1f + squash
                        scaleYVal = 1f - squash
                        alphaVal = (localP * 2.2f).coerceIn(0f, 1f)
                    } else {
                        transY = -slotOffsetPx * 1.05f * ease
                        val s = (1f - 0.25f * localP).coerceAtLeast(0.6f)
                        scaleXVal = s
                        scaleYVal = s
                        alphaVal = (1f - ease).coerceIn(0f, 1f)
                    }
                }
            }
        }

        alpha = alphaVal
        scaleX = scaleXVal
        scaleY = scaleYVal
        translationX = transX
        translationY = transY
        rotationZ = rotZ
        rotationX = rotX
        cameraDistance = 12f * density
        transformOrigin = TransformOrigin(0.5f, 0.5f)
    }

    val wordTokens = remember(resolvedLine, isSyncedLyrics, wordMode) {
        if (resolvedLine != null && wordMode == ModernLyricWordMode.WORD_BY_WORD) {
            buildTimedWordsForLine(resolvedLine, isSynced = isSyncedLyrics)
        } else {
            emptyList()
        }
    }
    val useWordFocus = isIncoming && wordMode == ModernLyricWordMode.WORD_BY_WORD && wordTokens.isNotEmpty()

    val currentDoubleTap by rememberUpdatedState(onDoubleTapLyric)
    val textTapMod = if (isIncoming && onDoubleTapLyric != null) {
        Modifier.pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { currentDoubleTap?.invoke() })
        }
    } else Modifier

    val tagMod = when {
        customTag != null -> Modifier.testTag(customTag)
        isPrimaryTag -> Modifier.testTag("big_visualizer_lyric_text")
        else -> Modifier
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer(applyLayerTransform)
                .wrapContentSize()
                .then(if (isIncoming) dragModifier else Modifier)
                .padding(horizontal = 24.dp, vertical = 14.dp)
                .then(textTapMod),
            contentAlignment = Alignment.Center
        ) {
            if (!useWordFocus && animation == BigLyricAnimation.DISTORTION && isIncoming) {
                Text(
                    text = text,
                    style = textStyle,
                    textAlign = TextAlign.Center,
                    color = Color(0xFF00E5FF),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .wrapContentWidth()
                        .graphicsLayer {
                            val p = progressProvider().coerceIn(0f, 1f)
                            if (p >= 0.94f) {
                                alpha = 0f
                            } else {
                                val split = (1f - p) * 14f
                                alpha = 0.55f * (1f - p)
                                translationX = split
                                translationY = -split * 0.35f
                            }
                        }
                )
                Text(
                    text = text,
                    style = textStyle,
                    textAlign = TextAlign.Center,
                    color = Color(0xFFFF2A85),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .wrapContentWidth()
                        .graphicsLayer {
                            val p = progressProvider().coerceIn(0f, 1f)
                            if (p >= 0.94f) {
                                alpha = 0f
                            } else {
                                val split = (1f - p) * 14f
                                alpha = 0.55f * (1f - p)
                                translationX = -split
                                translationY = split * 0.35f
                            }
                        }
                )
            }

            if (!useWordFocus && visualEffect != LyricVisualEffect.NONE && isIncoming) {
                LyricCastShadowText(
                    text = text,
                    style = textStyle,
                    effect = visualEffect,
                    appearance = appearance,
                    maxLines = 1,
                    modifier = Modifier.wrapContentWidth()
                )
            }

            if (useWordFocus) {
                FourWordZoomLine(
                    words = wordTokens,
                    fullText = text,
                    clockProvider = clockProvider,
                    wordZoomEnabled = true,
                    neonStyle = ModernLyricNeonStyle.SMOOTH,
                    intensity = 1.0f,
                    speed = 1.0f,
                    animationsEnabled = true,
                    fontSp = fontSp,
                    fontFamily = composeFont,
                    activeColor = appearance.textColor,
                    inactiveColor = appearance.textColor.copy(alpha = 0.60f),
                    useNeonGradientBrush = false,
                    shadowColor = appearance.shadowColor,
                    wordZoomLevel = wordZoomLevel,
                    wordGapScale = wordGapScale,
                    onDoubleTapText = null,
                    modifier = Modifier
                        .wrapContentWidth()
                        .then(tagMod)
                )
            } else {
                Text(
                    text = text,
                    style = textStyle,
                    textAlign = TextAlign.Center,
                    color = appearance.textColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .wrapContentWidth()
                        .then(tagMod)
                )
            }
        }
    }
}
