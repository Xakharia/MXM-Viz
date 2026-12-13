package com.example.ui.dashboard

import android.graphics.Bitmap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AudioInputSource
import com.example.model.LyricEngineStyle
import com.example.model.OutputDeviceType
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerConfig
import com.example.ui.lyrics.TimedLyricBannerHost
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.visualizer.DepthTiltController
import com.example.ui.visualizer.depthLyricOverlayTilt
import kotlinx.coroutines.delay
import java.util.Locale

private fun appleGlassDeckBrush(glassStyleEnabled: Boolean): Brush {
    return if (glassStyleEnabled) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.24f),
                Color(0xFF141B29).copy(alpha = 0.44f),
                Color(0xFF0A0E17).copy(alpha = 0.56f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.Black.copy(alpha = 0.72f),
                Color.Black.copy(alpha = 0.72f)
            )
        )
    }
}

private fun appleGlassDeckBorder(glassStyleEnabled: Boolean): BorderStroke {
    return if (glassStyleEnabled) {
        BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.54f),
                    Color.White.copy(alpha = 0.14f),
                    Color(0xFF7BE8FF).copy(alpha = 0.28f)
                )
            )
        )
    } else {
        BorderStroke(1.dp, Color.White.copy(alpha = 0.15f))
    }
}

@Composable
internal fun CarAutoTopBar(
    config: VisualizerConfig,
    isFullscreen: Boolean,
    glassStyleEnabled: Boolean = config.playerMenuGlassEnabled,
    onToggleFavorite: (Int) -> Unit,
    onSetFavoritesOnly: (Boolean) -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isCurrentFav = config.styleIndex in config.favoriteStyleIndices
    val pillBg = if (glassStyleEnabled) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.55f)
    val pillBorder = if (glassStyleEnabled) Color.White.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.2f)

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = { onSetFavoritesOnly(!config.favoritesOnlyMode) },
                shape = CircleShape,
                color = if (config.favoritesOnlyMode) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                } else {
                    pillBg
                },
                border = BorderStroke(
                    width = if (config.favoritesOnlyMode) 1.5.dp else 1.dp,
                    color = if (config.favoritesOnlyMode) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        pillBorder
                    }
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("auto_favorites_only_chip")
            ) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "\uD83C\uDF1F",
                        fontSize = 20.sp
                    )
                }
            }

            IconButton(
                onClick = { onToggleFavorite(config.styleIndex) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .background(pillBg, CircleShape)
                    .border(1.dp, pillBorder, CircleShape)
                    .testTag("auto_favorite_toggle")
            ) {
                Icon(
                    imageVector = if (isCurrentFav) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = "Favorite current visualizer",
                    tint = if (isCurrentFav) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.90f)
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (config.activeStyle.isDepthFamily) {
                IconButton(
                    onClick = { DepthTiltController.requestRecalibrate() },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .background(pillBg, CircleShape)
                        .border(1.dp, pillBorder, CircleShape)
                        .testTag("auto_depth_recalibrate_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.CenterFocusStrong,
                        contentDescription = "Recalibrate tilt level",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .background(pillBg, CircleShape)
                    .border(1.dp, pillBorder, CircleShape)
                    .testTag("car_fullscreen_toggle")
            ) {
                Icon(
                    if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    contentDescription = "Toggle fullscreen navigation bar",
                    tint = Color.White
                )
            }
        }
    }
}

@Composable
internal fun CarAutoBottomDeck(
    isWide: Boolean,
    config: VisualizerConfig,
    playback: PlaybackMetadata,
    currentDevice: OutputDeviceType,
    activeSource: AudioInputSource,
    albumBitmap: Bitmap?,
    currentLyric: String?,
    previousLyric: String? = null,
    nextLyric: String? = null,
    activeLine: com.example.model.LyricLine? = null,
    allLines: List<com.example.model.LyricLine> = emptyList(),
    syncOffsetMs: Long = 0L,
    isSyncedLyrics: Boolean = true,
    glassStyleEnabled: Boolean = config.playerMenuGlassEnabled,
    playerMenuAlpha: Float = 1f,
    onPlayerMenuInteract: () -> Unit = {},
    onPrevTrack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNextTrack: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNavigateVisualizerStyles: () -> Unit,
    onNavigateLyrics: () -> Unit,
    onNavigateSettings: () -> Unit,
    onCycleLyricFontSize: () -> Unit = {},
    onCycleLyricTransitionEffect: () -> Unit = {},
    onPromoteToBigLyrics: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (config.showLyricsOverlay &&
            config.lyricEngineStyle == LyricEngineStyle.CLASSIC &&
            !config.showBigVisualizerLyrics
        ) {
            TimedLyricBannerHost(
                lyricText = currentLyric,
                fontSize = config.lyricFontSize,
                fontFamily = config.lyricFontFamily,
                transitionEffect = config.lyricTransitionEffect,
                visualEffect = config.lyricVisualEffect,
                wordMode = config.classicWordMode,
                wordZoomLevel = config.wordZoomLevel,
                wordGapScale = config.wordGapScale,
                activeLine = activeLine,
                allLines = allLines,
                playback = playback,
                syncOffsetMs = syncOffsetMs,
                isSyncedLyrics = isSyncedLyrics,
                onCycleFontSize = onCycleLyricFontSize,
                onCycleTransitionEffect = onCycleLyricTransitionEffect,
                onLongClickBanner = onPromoteToBigLyrics,
                modifier = Modifier.depthLyricOverlayTilt(
                    enabled = true,
                    depthStrength = config.depthStrength
                )
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = playerMenuAlpha }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.any { it.pressed }) {
                                onPlayerMenuInteract()
                            }
                        }
                    }
                }
                .testTag("car_bottom_player_menu"),
            shape = RoundedCornerShape(22.dp),
            color = Color.Transparent,
            border = appleGlassDeckBorder(glassStyleEnabled)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(appleGlassDeckBrush(glassStyleEnabled))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AlbumThumb(albumBitmap, sizeDp = if (isWide) 56 else 64)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${playback.appLabel} • ${playback.status.label} • ${currentDevice.shortLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = playback.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subLine = listOf(playback.artist, playback.album)
                            .filter { it.isNotBlank() }
                            .joinToString(" — ")
                            .ifEmpty { activeSource.label }
                        Text(
                            text = subLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isWide) {
                        CarTransportRow(
                            isPlaying = playback.isPlaying,
                            glassStyleEnabled = glassStyleEnabled,
                            onPrev = {
                                onPlayerMenuInteract()
                                onPrevTrack()
                            },
                            onPlayPause = {
                                onPlayerMenuInteract()
                                onTogglePlayPause()
                            },
                            onNext = {
                                onPlayerMenuInteract()
                                onNextTrack()
                            }
                        )
                    }
                }

                if (playback.durationMs > 0L) {
                    ExpandableSeekProgressBar(
                        positionMs = playback.positionMs,
                        durationMs = playback.durationMs,
                        onSeekTo = { target ->
                            onPlayerMenuInteract()
                            onSeekTo(target)
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isWide) Arrangement.End else Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!isWide) {
                        CarTransportRow(
                            isPlaying = playback.isPlaying,
                            glassStyleEnabled = glassStyleEnabled,
                            onPrev = {
                                onPlayerMenuInteract()
                                onPrevTrack()
                            },
                            onPlayPause = {
                                onPlayerMenuInteract()
                                onTogglePlayPause()
                            },
                            onNext = {
                                onPlayerMenuInteract()
                                onNextTrack()
                            }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                onPlayerMenuInteract()
                                onNavigateVisualizerStyles()
                            },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("auto_nav_visualizer")
                        ) {
                            Icon(Icons.Default.GraphicEq, contentDescription = "Visualizers & Favorites", tint = Color.White)
                        }
                        IconButton(
                            onClick = {
                                onPlayerMenuInteract()
                                onNavigateLyrics()
                            },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("auto_nav_lyrics")
                        ) {
                            Icon(Icons.Default.Lyrics, contentDescription = "Synced Lyrics", tint = Color.White)
                        }
                        IconButton(
                            onClick = {
                                onPlayerMenuInteract()
                                onNavigateSettings()
                            },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("auto_nav_settings")
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = "Engine & Settings", tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CarCompactLandscapeControlsBox(
    playback: PlaybackMetadata,
    activeSource: AudioInputSource,
    albumBitmap: Bitmap?,
    glassStyleEnabled: Boolean = true,
    playerMenuAlpha: Float = 1f,
    onPlayerMenuInteract: () -> Unit = {},
    onPrevTrack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNextTrack: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNavigateVisualizerStyles: () -> Unit,
    onNavigateLyrics: () -> Unit,
    onNavigateSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .graphicsLayer { alpha = playerMenuAlpha }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed }) {
                            onPlayerMenuInteract()
                        }
                    }
                }
            }
            .testTag("car_landscape_controls_box"),
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        border = appleGlassDeckBorder(glassStyleEnabled)
    ) {
        val btnBg = if (glassStyleEnabled) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.12f)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(appleGlassDeckBrush(glassStyleEnabled))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AlbumThumb(albumBitmap, sizeDp = 34)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playback.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subLine = listOf(playback.artist, playback.album)
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                        .ifEmpty { activeSource.label }
                    Text(
                        text = subLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.74f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (playback.durationMs > 0L) {
                ExpandableSeekProgressBar(
                    positionMs = playback.positionMs,
                    durationMs = playback.durationMs,
                    onSeekTo = { target ->
                        onPlayerMenuInteract()
                        onSeekTo(target)
                    },
                    compact = true
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            onPlayerMenuInteract()
                            onPrevTrack()
                        },
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(btnBg)
                            .testTag("prev_track_button")
                    ) {
                        Icon(
                            Icons.Default.SkipPrevious,
                            contentDescription = "Previous track",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            onPlayerMenuInteract()
                            onTogglePlayPause()
                        },
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (glassStyleEnabled) Color.White.copy(alpha = 0.24f) else Color.Black)
                            .border(
                                width = 1.5.dp,
                                color = if (glassStyleEnabled) Color.White.copy(alpha = 0.58f) else Color(0xFF2196F3),
                                shape = CircleShape
                            )
                            .testTag("play_pause_button")
                    ) {
                        Icon(
                            if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (playback.isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            onPlayerMenuInteract()
                            onNextTrack()
                        },
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(btnBg)
                            .testTag("next_track_button")
                    ) {
                        Icon(
                            Icons.Default.SkipNext,
                            contentDescription = "Next track",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            onPlayerMenuInteract()
                            onNavigateVisualizerStyles()
                        },
                        modifier = Modifier.size(34.dp).testTag("auto_nav_visualizer")
                    ) {
                        Icon(Icons.Default.GraphicEq, contentDescription = "Visualizers & Favorites", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            onPlayerMenuInteract()
                            onNavigateLyrics()
                        },
                        modifier = Modifier.size(34.dp).testTag("auto_nav_lyrics")
                    ) {
                        Icon(Icons.Default.Lyrics, contentDescription = "Synced Lyrics", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            onPlayerMenuInteract()
                            onNavigateSettings()
                        },
                        modifier = Modifier.size(34.dp).testTag("auto_nav_settings")
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = "Engine & Settings", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumThumb(bitmap: Bitmap?, sizeDp: Int) {
    Surface(
        modifier = Modifier.size(sizeDp.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "High-resolution album art",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun CarTransportRow(
    isPlaying: Boolean,
    glassStyleEnabled: Boolean = true,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit
) {
    val btnBg = if (glassStyleEnabled) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.12f)
    val playBg = if (glassStyleEnabled) Color.White.copy(alpha = 0.24f) else Color.Black
    val playBorder = if (glassStyleEnabled) Color.White.copy(alpha = 0.58f) else Color(0xFF2196F3)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = onPrev,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(btnBg)
                .then(if (glassStyleEnabled) Modifier.border(1.dp, Color.White.copy(alpha = 0.26f), CircleShape) else Modifier)
                .testTag("prev_track_button")
        ) {
            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous track", tint = Color.White)
        }
        IconButton(
            onClick = onPlayPause,
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(playBg)
                .border(1.5.dp, playBorder, CircleShape)
                .testTag("play_pause_button")
        ) {
            Icon(
                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
        IconButton(
            onClick = onNext,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(btnBg)
                .then(if (glassStyleEnabled) Modifier.border(1.dp, Color.White.copy(alpha = 0.26f), CircleShape) else Modifier)
                .testTag("next_track_button")
        ) {
            Icon(Icons.Default.SkipNext, contentDescription = "Next track", tint = Color.White)
        }
    }
}

@Composable
fun ExpandableSeekProgressBar(
    positionMs: Long,
    durationMs: Long,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color = Color.White,
    compact: Boolean = false
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    val baseFraction = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

    var isExpanded by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(baseFraction) }

    LaunchedEffect(interactionTick, isDragging) {
        if (interactionTick > 0 && !isDragging) {
            isExpanded = true
            delay(5000)
            isExpanded = false
        }
    }

    val displayedFraction = if (isDragging) dragFraction else baseFraction
    val displayedPosMs = (displayedFraction * safeDuration).toLong()

    val trackHeight by animateDpAsState(
        targetValue = if (isExpanded) 10.dp else 4.dp,
        label = "seekTrackHeight"
    )
    val thumbSize by animateDpAsState(
        targetValue = if (isExpanded) (if (compact) 16.dp else 20.dp) else 0.dp,
        label = "seekThumbSize"
    )
    val pillPaddingV by animateDpAsState(
        targetValue = if (isExpanded) (if (compact) 4.dp else 8.dp) else (if (compact) 0.dp else 2.dp),
        label = "seekPillPadding"
    )

    val accentBlue = Color(0xFF2196F3)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        color = if (isExpanded) accentBlue.copy(alpha = 0.14f) else Color.Transparent,
        border = if (isExpanded) BorderStroke(1.dp, accentBlue.copy(alpha = 0.45f)) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isExpanded) 8.dp else 0.dp, vertical = pillPaddingV),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = formatMs(displayedPosMs),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = if (isExpanded) (if (compact) 11.sp else 13.sp) else (if (compact) 10.sp else 11.sp),
                color = if (isExpanded) accentBlue else textColor.copy(alpha = 0.78f),
                modifier = Modifier.testTag("playback_progress_position")
            )

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(if (compact) 28.dp else 48.dp)
                    .testTag("playback_progress_bar")
                    .semantics {
                        progressBarRangeInfo = ProgressBarRangeInfo(displayedFraction, 0f..1f)
                        setProgress { target ->
                            val clamped = target.coerceIn(0f, 1f)
                            dragFraction = clamped
                            isExpanded = true
                            interactionTick++
                            onSeekTo((clamped * safeDuration).toLong())
                            true
                        }
                        onClick {
                            isExpanded = true
                            interactionTick++
                            true
                        }
                    }
                    .pointerInput(safeDuration) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            isExpanded = true
                            isDragging = true
                            interactionTick++
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            dragFraction = (down.position.x / w).coerceIn(0f, 1f)
                            down.consume()

                            var active = true
                            while (active) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    active = false
                                } else {
                                    dragFraction = (change.position.x / w).coerceIn(0f, 1f)
                                    change.consume()
                                }
                            }
                            onSeekTo((dragFraction * safeDuration).toLong())
                            isDragging = false
                            interactionTick++
                        }
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                val trackColor = textColor.copy(alpha = if (isExpanded) 0.28f else 0.2f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(trackHeight)
                        .clip(CircleShape)
                        .background(trackColor)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(displayedFraction.coerceIn(0.01f, 1f))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(accentBlue)
                    )
                }

                if (isExpanded && thumbSize > 2.dp) {
                    val thumbOffset = (maxWidth - thumbSize) * displayedFraction
                    Box(
                        modifier = Modifier
                            .offset(x = thumbOffset)
                            .size(thumbSize)
                            .clip(CircleShape)
                            .background(Color.Black)
                            .border(2.dp, accentBlue, CircleShape)
                            .testTag("playback_progress_thumb")
                    )
                }
            }

            Text(
                text = formatMs(safeDuration),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = if (isExpanded) (if (compact) 11.sp else 13.sp) else (if (compact) 10.sp else 11.sp),
                color = textColor.copy(alpha = if (isExpanded) 0.92f else 0.75f)
            )
        }
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
