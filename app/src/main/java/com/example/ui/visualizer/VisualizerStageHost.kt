package com.example.ui.visualizer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.example.model.AudioAnalysisFrame
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.RenderEngineMode
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Unified visualizer stage router shared across:
 * - Visualizer stage card
 * - Fullscreen visualizer stage
 * - Car Dashboard
 * - Live Settings previews
 *
 * Depth Stage ALWAYS keeps OpenGL. Other styles use OpenGL when active & ported,
 * falling back cleanly to Standard Canvas if unported (Phase 3) or if EGL/OpenGL fails to start.
 */
@Composable
fun VisualizerStageHost(
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    phaseProvider: () -> Float,
    peaks: FloatArray,
    albumBitmap: Bitmap?,
    albumColors: Pair<Color?, Color?>,
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    compactLyrics: Boolean = false,
    trackVideoMotion: Boolean = false,
    isFullscreenStage: Boolean = true,
    paused: Boolean = false,
    glStartupFailed: Boolean = false,
    onGlStartupFailed: (String) -> Unit = {},
    stageFallbackContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var localGlFailure by remember { mutableStateOf(false) }

    // Probe OpenGL ES 2.0 upfront when OPENGL is configured so hardware lacking ES 2.0
    // falls back immediately to Standard Canvas with a clear user notice.
    LaunchedEffect(config.renderEngineMode, glStartupFailed) {
        if (config.renderEngineMode == RenderEngineMode.OPENGL && !glStartupFailed && !localGlFailure) {
            val probe = withContext(Dispatchers.Default) {
                GlCapabilityProbe.probeOpenGlEs2()
            }
            probe.onFailure { err ->
                localGlFailure = true
                onGlStartupFailed(err.message ?: "OpenGL ES 2.0 is unavailable on this device. Using Standard Canvas.")
            }
        }
    }

    val effectiveEngine = GlEngineRouting.resolveEffectiveEngine(
        config = config,
        glStartupFailed = glStartupFailed || localGlFailure
    )

    Box(modifier = modifier.fillMaxSize()) {
        when {
            config.activeStyle.isDepthStage -> {
                DepthVisualizerSurface(
                    frameProvider = frameProvider,
                    config = config,
                    albumBitmap = albumBitmap,
                    albumColors = albumColors,
                    paused = paused,
                    onGlStartupFailed = { msg ->
                        localGlFailure = true
                        onGlStartupFailed(msg)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            effectiveEngine == RenderEngineMode.OPENGL -> {
                UnifiedGlVisualizerSurface(
                    frameProvider = frameProvider,
                    config = config,
                    phaseProvider = phaseProvider,
                    peaks = peaks,
                    albumBitmap = albumBitmap,
                    albumColors = albumColors,
                    playback = playback,
                    lyricsState = lyricsState,
                    compactLyrics = compactLyrics,
                    paused = paused,
                    onGlStartupFailed = { msg ->
                        localGlFailure = true
                        onGlStartupFailed(msg)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            config.activeStyle.isVideoBackground -> {
                if (stageFallbackContent != null && !isFullscreenStage) {
                    stageFallbackContent()
                } else {
                    LoopedVideoBackgroundSurface(
                        video = config.activeVideo(),
                        trackMotion = trackVideoMotion,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            else -> {
                if (config.showAlbumArtBg &&
                    albumBitmap != null &&
                    !config.useOledBlackBg &&
                    config.activeStyle != VisualizerStyle.VFD_STEREO_VU &&
                    config.activeStyle != VisualizerStyle.GOLD_WATTS_VU
                ) {
                    Image(
                        bitmap = albumBitmap.asImageBitmap(),
                        contentDescription = "Album artwork backdrop",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(if (isFullscreenStage) 0.20f else 0.20f)
                    )
                }

                VisualizerCanvas(
                    frameProvider = frameProvider,
                    config = config,
                    phaseProvider = phaseProvider,
                    peaks = peaks,
                    albumPrimary = albumColors.first,
                    albumSecondary = albumColors.second,
                    albumBitmap = albumBitmap,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
