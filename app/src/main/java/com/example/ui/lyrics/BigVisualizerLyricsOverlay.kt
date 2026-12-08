package com.example.ui.lyrics

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import com.example.model.LyricVisualEffect
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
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
    initialLine: String,
    initialPrev: String?,
    initialNext: String?
) {
    var lastInput: String = initialLine
    var targetLine: String = initialLine
    var outgoingLine: String? = null
    var prevBefore: String? = initialPrev
    var nextBefore: String? = initialNext
    var currentPrev: String? = initialPrev
    var currentNext: String? = initialNext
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
        sampledAlbumCenter != null && config.activeStyle == VisualizerStyle.ANALOG_STEREO_VU ->
            lerp(baseBg, sampledAlbumCenter, 0.55f)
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
    onUpdatePosition: ((Float, Float) -> Unit)? = null
) {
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

    val state = remember { StageTransitionState(lyricText, previousLyric, nextLyric) }
    val progress = remember { Animatable(1f) }
    val visibilityAlpha = remember { Animatable(if (lyricText.isBlank()) 0f else 1f) }
    var stageClearedTick by remember { mutableStateOf(0) }

    if (lyricText != state.lastInput) {
        if (lyricText.isNotBlank()) {
            val hadVisibleLine = state.targetLine.isNotBlank() && visibilityAlpha.value > 0.05f
            state.outgoingLine = if (hadVisibleLine) state.targetLine else null
            state.prevBefore = if (hadVisibleLine) state.currentPrev else null
            state.nextBefore = if (hadVisibleLine) state.currentNext else null
            state.targetLine = lyricText
            state.currentPrev = previousLyric
            state.currentNext = nextLyric
        } else {
            // Lyric time expired: keep current lines steady while visibilityAlpha fades to 0f.
            state.currentPrev = null
            state.currentNext = null
        }
        state.lastInput = lyricText
    } else if (lyricText.isNotBlank()) {
        // Keep context slots synced if previous/next changed independently of active text
        state.currentPrev = previousLyric
        state.currentNext = nextLyric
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
            state.prevBefore = null
            state.nextBefore = null
            state.currentPrev = null
            state.currentNext = null
            stageClearedTick++
        } else {
            val durationMs = when (config.bigLyricAnimation) {
                BigLyricAnimation.SCROLL_UP -> 480
                BigLyricAnimation.TOP_ZOOM_SCROLL -> 580
                BigLyricAnimation.FLY_IN_OUT -> 480
                BigLyricAnimation.ROTATE -> 520
                BigLyricAnimation.DISTORTION -> 540
                BigLyricAnimation.BOUNCE -> 620
            }
            launch {
                if (visibilityAlpha.value < 0.99f) {
                    visibilityAlpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
                    )
                }
            }
            progress.snapTo(0f)
            state.animStartedForLine = lyricText
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing)
            )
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
        val fontSp = (baseSp * sizeMult).coerceIn(18f, 48f)

        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val slotOffsetPx = (heightPx * 0.21f).coerceIn(
            with(density) { 54.dp.toPx() },
            with(density) { 108.dp.toPx() }
        )
        val topAnchorY = -slotOffsetPx * 0.42f

        // Read tick so cleared blank-state removes stale texts after fade-out completes
        @Suppress("UNUSED_EXPRESSION")
        stageClearedTick

        val activeText = state.targetLine
        val outgoingText = state.outgoingLine
        val prevText = state.currentPrev
        val nextText = state.currentNext
        val prevBeforeText = state.prevBefore
        val nextBeforeText = state.nextBefore

        val progressProvider: () -> Float = {
            if (state.targetLine != state.animStartedForLine) 0f else progress.value.coerceIn(0f, 1f)
        }

        val activeAnchorY = if (config.bigLyricAnimation == BigLyricAnimation.TOP_ZOOM_SCROLL) topAnchorY else 0f

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = dragFracX * widthPx
                    translationY = dragFracY * heightPx
                }
                .pointerInput(widthPx, heightPx, onUpdatePosition) {
                    detectDragGestures(
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragFracX = (dragFracX + dragAmount.x / widthPx).coerceIn(-0.42f, 0.42f)
                            dragFracY = (dragFracY + dragAmount.y / heightPx).coerceIn(-0.42f, 0.42f)
                        },
                        onDragEnd = {
                            onUpdatePosition?.invoke(dragFracX, dragFracY)
                        },
                        onDragCancel = {
                            onUpdatePosition?.invoke(dragFracX, dragFracY)
                        }
                    )
                }
                .testTag("big_lyric_draggable_container"),
            contentAlignment = Alignment.Center
        ) {
            if (activeText.isNotBlank()) {
                // Localized atmospheric FX aura anchored strictly behind the active lyric slot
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

                when (config.bigLyricAnimation) {
                    BigLyricAnimation.SCROLL_UP -> {
                        // Departing previous line gliding upward off the top slot
                        if (!prevBeforeText.isNullOrBlank() && prevBeforeText != prevText) {
                            AnimatedSlotText(
                                text = prevBeforeText,
                                fontFamily = config.lyricFontFamily,
                                fontSp = fontSp,
                                appearance = appearance,
                                maxLines = 2,
                                transform = {
                                    val e = FastOutSlowInEasing.transform(progressProvider())
                                    translationY = -slotOffsetPx - slotOffsetPx * 0.68f * e
                                    val s = 0.66f - 0.10f * e
                                    scaleX = s
                                    scaleY = s
                                    alpha = (0.42f * (1f - e)).coerceIn(0f, 1f)
                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                                }
                            )
                        }

                        // Outgoing active line: if it matches current previous, glide seamlessly into top slot and stay there
                        if (!outgoingText.isNullOrBlank()) {
                            val isBecomingPrevious = outgoingText == prevText
                            AnimatedSlotText(
                                text = outgoingText,
                                fontFamily = config.lyricFontFamily,
                                fontSp = fontSp,
                                appearance = appearance,
                                maxLines = 4,
                                modifier = if (isBecomingPrevious) Modifier.testTag("big_lyric_previous_text") else Modifier,
                                transform = {
                                    val e = FastOutSlowInEasing.transform(progressProvider())
                                    if (isBecomingPrevious) {
                                        translationY = -slotOffsetPx * e
                                        val s = 1f - 0.34f * e
                                        scaleX = s
                                        scaleY = s
                                        alpha = (1f - 0.58f * e).coerceIn(0f, 1f)
                                    } else {
                                        translationY = -slotOffsetPx * 1.45f * e
                                        val s = 1f - 0.38f * e
                                        scaleX = s
                                        scaleY = s
                                        alpha = (1f - e * 1.25f).coerceIn(0f, 1f)
                                    }
                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                                }
                            )
                        }

                        // Previous line when it wasn't just the outgoing center line (e.g. jump/seek or initial render)
                        if (!prevText.isNullOrBlank() && prevText != outgoingText) {
                            AnimatedSlotText(
                                text = prevText,
                                fontFamily = config.lyricFontFamily,
                                fontSp = fontSp,
                                appearance = appearance,
                                maxLines = 2,
                                modifier = Modifier.testTag("big_lyric_previous_text"),
                                transform = {
                                    val e = FastOutSlowInEasing.transform(progressProvider())
                                    translationY = -slotOffsetPx
                                    scaleX = 0.66f
                                    scaleY = 0.66f
                                    alpha = (0.42f * e).coerceIn(0f, 1f)
                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                                }
                            )
                        }

                        // Incoming active lyric: if it was sitting in the bottom "next" slot, glide smoothly into center
                        val cameFromNextSlot = activeText == nextBeforeText
                        AnimatedBigLyricTextInstance(
                            text = activeText,
                            isIncoming = true,
                            progressProvider = progressProvider,
                            animation = config.bigLyricAnimation,
                            fontFamily = config.lyricFontFamily,
                            fontSp = fontSp,
                            appearance = appearance,
                            visualEffect = config.lyricVisualEffect,
                            widthPx = widthPx,
                            heightPx = heightPx,
                            slotOffsetPx = slotOffsetPx,
                            topAnchorY = topAnchorY,
                            cameFromNextSlot = cameFromNextSlot,
                            isPrimaryTag = true
                        )

                        // Next upcoming line gliding smoothly into bottom slot
                        if (!nextText.isNullOrBlank()) {
                            AnimatedSlotText(
                                text = nextText,
                                fontFamily = config.lyricFontFamily,
                                fontSp = fontSp,
                                appearance = appearance,
                                maxLines = 2,
                                modifier = Modifier.testTag("big_lyric_next_text"),
                                transform = {
                                    val e = FastOutSlowInEasing.transform(progressProvider())
                                    translationY = slotOffsetPx * (1.58f - 0.58f * e)
                                    val s = 0.56f + 0.10f * e
                                    scaleX = s
                                    scaleY = s
                                    alpha = (0.42f * e).coerceIn(0f, 1f)
                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                                }
                            )
                        }
                    }

                    BigLyricAnimation.TOP_ZOOM_SCROLL -> {
                        // Old lyric drops downward, zooms out smoothly, and fades away completely (never lingers)
                        if (!outgoingText.isNullOrBlank()) {
                            AnimatedBigLyricTextInstance(
                                text = outgoingText,
                                isIncoming = false,
                                progressProvider = progressProvider,
                                animation = BigLyricAnimation.TOP_ZOOM_SCROLL,
                                fontFamily = config.lyricFontFamily,
                                fontSp = fontSp,
                                appearance = appearance,
                                visualEffect = LyricVisualEffect.NONE,
                                widthPx = widthPx,
                                heightPx = heightPx,
                                slotOffsetPx = slotOffsetPx,
                                topAnchorY = topAnchorY,
                                cameFromNextSlot = false,
                                isPrimaryTag = false,
                                customTag = "big_lyric_zoomed_out_previous"
                            )
                        }

                        // New lyric renders cleanly at the fixed top anchor and stays there without jumping
                        AnimatedBigLyricTextInstance(
                            text = activeText,
                            isIncoming = true,
                            progressProvider = progressProvider,
                            animation = BigLyricAnimation.TOP_ZOOM_SCROLL,
                            fontFamily = config.lyricFontFamily,
                            fontSp = fontSp,
                            appearance = appearance,
                            visualEffect = config.lyricVisualEffect,
                            widthPx = widthPx,
                            heightPx = heightPx,
                            slotOffsetPx = slotOffsetPx,
                            topAnchorY = topAnchorY,
                            cameFromNextSlot = false,
                            isPrimaryTag = true
                        )
                    }

                    else -> {
                        if (!outgoingText.isNullOrBlank()) {
                            AnimatedBigLyricTextInstance(
                                text = outgoingText,
                                isIncoming = false,
                                progressProvider = progressProvider,
                                animation = config.bigLyricAnimation,
                                fontFamily = config.lyricFontFamily,
                                fontSp = fontSp,
                                appearance = appearance,
                                visualEffect = LyricVisualEffect.NONE,
                                widthPx = widthPx,
                                heightPx = heightPx,
                                slotOffsetPx = slotOffsetPx,
                                topAnchorY = topAnchorY,
                                cameFromNextSlot = false,
                                isPrimaryTag = false
                            )
                        }

                        AnimatedBigLyricTextInstance(
                            text = activeText,
                            isIncoming = true,
                            progressProvider = progressProvider,
                            animation = config.bigLyricAnimation,
                            fontFamily = config.lyricFontFamily,
                            fontSp = fontSp,
                            appearance = appearance,
                            visualEffect = config.lyricVisualEffect,
                            widthPx = widthPx,
                            heightPx = heightPx,
                            slotOffsetPx = slotOffsetPx,
                            topAnchorY = topAnchorY,
                            cameFromNextSlot = false,
                            isPrimaryTag = true
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimatedSlotText(
    text: String,
    fontFamily: LyricFontFamily,
    fontSp: Float,
    appearance: LyricEffectAppearance,
    maxLines: Int,
    modifier: Modifier = Modifier,
    transform: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit
) {
    val isRtl = remember(text) { containsRtlScript(text) }
    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontFamily = fontFamily.toComposeFontFamily(),
                fontSize = fontSp.sp,
                lineHeight = (fontSp * 1.24f).sp,
                fontWeight = FontWeight.ExtraBold,
                textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
                shadow = Shadow(
                    color = appearance.shadowColor.copy(alpha = 0.65f),
                    offset = Offset(0f, 2f),
                    blurRadius = 10f
                )
            ),
            textAlign = TextAlign.Center,
            color = appearance.textColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .graphicsLayer(transform)
        )
    }
}

@Composable
private fun AnimatedBigLyricTextInstance(
    text: String,
    isIncoming: Boolean,
    progressProvider: () -> Float,
    animation: BigLyricAnimation,
    fontFamily: LyricFontFamily,
    fontSp: Float,
    appearance: LyricEffectAppearance,
    visualEffect: LyricVisualEffect,
    widthPx: Float,
    heightPx: Float,
    slotOffsetPx: Float,
    topAnchorY: Float,
    cameFromNextSlot: Boolean,
    isPrimaryTag: Boolean,
    customTag: String? = null
) {
    val isRtl = remember(text) { containsRtlScript(text) }

    val textStyle = MaterialTheme.typography.headlineMedium.copy(
        fontFamily = fontFamily.toComposeFontFamily(),
        fontSize = fontSp.sp,
        lineHeight = (fontSp * 1.24f).sp,
        fontWeight = FontWeight.ExtraBold,
        textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Content,
        shadow = Shadow(
            color = appearance.shadowColor,
            offset = Offset(0f, 3f),
            blurRadius = appearance.shadowBlur
        )
    )

    val applyLayerTransform: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
        val p = progressProvider().coerceIn(0f, 1f)
        val ease = FastOutSlowInEasing.transform(p)
        val easeOut = 1f - (1f - p).pow(3)

        var alphaVal = 1f
        var scaleXVal = 1f
        var scaleYVal = 1f
        var transX = 0f
        var transY = 0f
        var rotZ = 0f
        var rotX = 0f

        when (animation) {
            BigLyricAnimation.SCROLL_UP -> {
                if (isIncoming) {
                    if (cameFromNextSlot) {
                        transY = slotOffsetPx * (1f - ease)
                        val s = 0.66f + 0.34f * ease
                        scaleXVal = s
                        scaleYVal = s
                        alphaVal = (0.42f + 0.58f * ease).coerceIn(0f, 1f)
                    } else {
                        transY = slotOffsetPx * 0.52f * (1f - ease)
                        val s = 0.90f + 0.10f * ease
                        scaleXVal = s
                        scaleYVal = s
                        alphaVal = (p * 1.65f).coerceIn(0f, 1f)
                    }
                } else {
                    transY = -slotOffsetPx * 1.35f * ease
                    val s = 1f - 0.34f * ease
                    scaleXVal = s
                    scaleYVal = s
                    alphaVal = (1f - p * 1.35f).coerceIn(0f, 1f)
                }
            }
            BigLyricAnimation.TOP_ZOOM_SCROLL -> {
                if (isIncoming) {
                    // Stay rock-solid at the top anchor without shifting/jumping
                    transY = topAnchorY
                    val s = 0.94f + 0.06f * ease
                    scaleXVal = s
                    scaleYVal = s
                    alphaVal = (ease * 1.45f).coerceIn(0f, 1f)
                } else {
                    // Old lyric starts from exact topAnchorY, glides down, zooms out, and fades away
                    val zoomOut = (1f - 0.56f * ease).coerceAtLeast(0.42f)
                    transY = topAnchorY + slotOffsetPx * 1.25f * ease
                    scaleXVal = zoomOut
                    scaleYVal = zoomOut
                    alphaVal = (1f - ease).coerceIn(0f, 1f).pow(1.15f)
                }
            }
            BigLyricAnimation.FLY_IN_OUT -> {
                val dir = if (isRtl) -1f else 1f
                if (isIncoming) {
                    val inv = 1f - easeOut
                    transX = dir * widthPx * 0.52f * inv
                    transY = heightPx * 0.14f * inv
                    rotZ = dir * 7f * inv
                    alphaVal = (p * 1.8f).coerceIn(0f, 1f)
                } else {
                    val eIn = p.pow(2)
                    transX = -dir * widthPx * 0.52f * eIn
                    transY = -heightPx * 0.14f * eIn
                    rotZ = -dir * 7f * eIn
                    alphaVal = (1f - p * 1.4f).coerceIn(0f, 1f)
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
                    alphaVal = (p * 1.7f).coerceIn(0f, 1f)
                } else {
                    rotZ = 24f * p
                    rotX = 38f * p
                    val s = 1f - 0.28f * p
                    scaleXVal = s
                    scaleYVal = s
                    alphaVal = (1f - p * 1.5f).coerceIn(0f, 1f)
                }
            }
            BigLyricAnimation.DISTORTION -> {
                val decay = (1f - p).coerceIn(0f, 1f)
                val wave = sin(p * 5f * PI.toFloat()) * decay
                if (isIncoming) {
                    scaleXVal = 1f + 0.22f * wave
                    scaleYVal = 1f - 0.12f * wave
                    transX = 18f * sin(p * 16f) * decay
                    rotZ = 4.5f * sin(p * 12f) * decay
                    alphaVal = (p * 1.6f).coerceIn(0f, 1f)
                } else {
                    scaleXVal = 1f + 0.28f * p
                    scaleYVal = (1f - 0.35f * p).coerceAtLeast(0.4f)
                    transX = -22f * sin(p * 16f) * decay
                    alphaVal = (1f - p * 1.7f).coerceIn(0f, 1f)
                }
            }
            BigLyricAnimation.BOUNCE -> {
                if (isIncoming) {
                    val damp = exp(-p * 4.2f)
                    val bounceOsc = abs(cos(p * 2.5f * PI.toFloat())) * damp
                    transY = -heightPx * 0.20f * bounceOsc
                    val squash = sin(p * 3.0f * PI.toFloat()) * 0.14f * damp
                    scaleXVal = 1f + squash
                    scaleYVal = 1f - squash
                    alphaVal = (p * 2.5f).coerceIn(0f, 1f)
                } else {
                    transY = heightPx * 0.18f * p
                    val s = (1f - 0.25f * p).coerceAtLeast(0.6f)
                    scaleXVal = s
                    scaleYVal = s
                    alphaVal = (1f - p * 1.8f).coerceIn(0f, 1f)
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

    CompositionLocalProvider(
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            if (animation == BigLyricAnimation.DISTORTION && isIncoming) {
                Text(
                    text = text,
                    style = textStyle,
                    textAlign = TextAlign.Center,
                    color = Color(0xFF00E5FF),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val p = progressProvider().coerceIn(0f, 1f)
                            if (p >= 0.94f) {
                                alpha = 0f
                            } else {
                                val split = (1f - p) * 14f
                                val decay = (1f - p).coerceIn(0f, 1f)
                                val wave = sin(p * 5f * PI.toFloat()) * decay
                                alpha = 0.55f * (1f - p)
                                translationX = 18f * sin(p * 16f) * decay + split
                                translationY = -split * 0.35f
                                scaleX = 1f + 0.22f * wave
                                scaleY = 1f - 0.12f * wave
                                rotationZ = 4.5f * sin(p * 12f) * decay
                            }
                        }
                )
                Text(
                    text = text,
                    style = textStyle,
                    textAlign = TextAlign.Center,
                    color = Color(0xFFFF2A85),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val p = progressProvider().coerceIn(0f, 1f)
                            if (p >= 0.94f) {
                                alpha = 0f
                            } else {
                                val split = (1f - p) * 14f
                                val decay = (1f - p).coerceIn(0f, 1f)
                                val wave = sin(p * 5f * PI.toFloat()) * decay
                                alpha = 0.55f * (1f - p)
                                translationX = 18f * sin(p * 16f) * decay - split
                                translationY = split * 0.35f
                                scaleX = 1f + 0.22f * wave
                                scaleY = 1f - 0.12f * wave
                                rotationZ = 4.5f * sin(p * 12f) * decay
                            }
                        }
                )
            }

            if (visualEffect != LyricVisualEffect.NONE && isIncoming) {
                LyricCastShadowText(
                    text = text,
                    style = textStyle,
                    effect = visualEffect,
                    appearance = appearance,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer(applyLayerTransform)
                )
            }

            val tagMod = when {
                customTag != null -> Modifier.testTag(customTag)
                isPrimaryTag -> Modifier.testTag("big_visualizer_lyric_text")
                else -> Modifier
            }

            Text(
                text = text,
                style = textStyle,
                textAlign = TextAlign.Center,
                color = appearance.textColor,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer(applyLayerTransform)
                    .then(tagMod)
            )
        }
    }
}
