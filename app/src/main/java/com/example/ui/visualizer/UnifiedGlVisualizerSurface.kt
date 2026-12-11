package com.example.ui.visualizer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES20
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.AudioAnalysisFrame
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal data class UnifiedGlRenderSnapshot(
    val config: VisualizerConfig = VisualizerConfig(),
    val primaryRed: Float = 0f,
    val primaryGreen: Float = 0.90f,
    val primaryBlue: Float = 1.0f,
    val secondaryRed: Float = 0.49f,
    val secondaryGreen: Float = 0.30f,
    val secondaryBlue: Float = 1.0f,
    val tertiaryRed: Float = 0f,
    val tertiaryGreen: Float = 0.90f,
    val tertiaryBlue: Float = 0.46f,
    val bgRed: Float = 0.03f,
    val bgGreen: Float = 0.04f,
    val bgBlue: Float = 0.07f,
    val phase: Float = 0f,
    val compactLyrics: Boolean = false
)

/**
 * Shared OpenGL ES 2.0 TextureView surface that renders:
 * 1) Shaded VisualizerStyle (including Bloom FBO pass + OES Video Background)
 * 2) Modern & Classic Lyric overlays directly in GL (Phase 5)
 *
 * Compose controls, HUD badges, and Cinema Kinetic lyrics stay cleanly layered above it.
 */
@Composable
fun UnifiedGlVisualizerSurface(
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    phaseProvider: () -> Float,
    peaks: FloatArray,
    albumBitmap: Bitmap?,
    albumColors: Pair<Color?, Color?>,
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    compactLyrics: Boolean = false,
    paused: Boolean = false,
    onGlStartupFailed: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentFrameProvider by rememberUpdatedState(frameProvider)
    val currentPhaseProvider by rememberUpdatedState(phaseProvider)
    val currentPlayback by rememberUpdatedState(playback)
    val currentLyricsState by rememberUpdatedState(lyricsState)
    val currentAlbumColors by rememberUpdatedState(albumColors)
    val currentAlbumBitmap by rememberUpdatedState(albumBitmap)
    val currentOnGlFailed by rememberUpdatedState(onGlStartupFailed)

    val controller = remember { UnifiedGlSurfaceController() }
    val bgColor = if (config.useOledBlackBg || config.activeStyle.isVideoBackground) {
        Color.Black
    } else {
        Color(config.backgroundHex)
    }
    val palette = resolveVisualizerPalette(config, albumColors.first, albumColors.second)

    controller.updateSnapshot(
        UnifiedGlRenderSnapshot(
            config = config,
            primaryRed = palette.primary.red,
            primaryGreen = palette.primary.green,
            primaryBlue = palette.primary.blue,
            secondaryRed = palette.secondary.red,
            secondaryGreen = palette.secondary.green,
            secondaryBlue = palette.secondary.blue,
            tertiaryRed = palette.tertiary.red,
            tertiaryGreen = palette.tertiary.green,
            tertiaryBlue = palette.tertiary.blue,
            bgRed = bgColor.red,
            bgGreen = bgColor.green,
            bgBlue = bgColor.blue,
            phase = phaseProvider(),
            compactLyrics = compactLyrics
        )
    )
    controller.frameProvider = { currentFrameProvider() }
    controller.phaseProvider = { currentPhaseProvider() }
    controller.peaks = peaks
    controller.playbackProvider = { currentPlayback }
    controller.lyricsProvider = { currentLyricsState }
    controller.albumColorProvider = { currentAlbumColors }
    controller.updateAlbumBitmap(currentAlbumBitmap)
    controller.onGlFailed = { msg -> currentOnGlFailed(msg) }
    controller.setExternalPaused(paused)

    DisposableEffect(lifecycleOwner) {
        val started = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        controller.setLifecycleActive(started)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START,
                Lifecycle.Event.ON_RESUME -> controller.setLifecycleActive(true)
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> controller.setLifecycleActive(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.shutdown()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("unified_gl_visualizer_surface")
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GlStageTextureView(ctx) { visible ->
                    controller.setViewVisible(visible)
                }.apply {
                    isOpaque = true
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            st: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            controller.attachSurface(ctx, st, width, height)
                            controller.setViewVisible(visibility == View.VISIBLE && windowVisibility == View.VISIBLE)
                        }

                        override fun onSurfaceTextureSizeChanged(
                            st: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            controller.resizeSurface(width, height)
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            controller.detachSurface()
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                    }
                }
            },
            update = { view ->
                controller.setViewVisible(view.visibility == View.VISIBLE && view.windowVisibility == View.VISIBLE)
            }
        )
    }
}

private class GlStageTextureView(
    context: Context,
    private val onVisibilityCallback: (Boolean) -> Unit
) : TextureView(context) {
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        onVisibilityCallback(visibility == View.VISIBLE && windowVisibility == View.VISIBLE)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        onVisibilityCallback(visibility == View.VISIBLE && this.visibility == View.VISIBLE)
    }
}

private class UnifiedGlSurfaceController {
    @Volatile
    var snapshot = UnifiedGlRenderSnapshot()

    @Volatile
    var frameProvider: () -> AudioAnalysisFrame = { AudioAnalysisFrame() }

    @Volatile
    var phaseProvider: () -> Float = { 0f }

    @Volatile
    var peaks: FloatArray = FloatArray(68)

    @Volatile
    var playbackProvider: () -> PlaybackMetadata = { PlaybackMetadata() }

    @Volatile
    var lyricsProvider: () -> LyricsUiState = { LyricsUiState() }

    @Volatile
    var albumColorProvider: () -> Pair<Color?, Color?> = { null to null }

    @Volatile
    var onGlFailed: (String) -> Unit = {}

    @Volatile
    private var albumBitmapRef: Bitmap? = null

    @Volatile
    private var albumVersion = 0L

    private var lifecycleActive = true
    private var viewVisible = true
    private var externalPaused = false
    private var renderThread: UnifiedGlRenderThread? = null

    fun updateSnapshot(next: UnifiedGlRenderSnapshot) {
        snapshot = next
        renderThread?.notifyStateChanged()
    }

    fun updateAlbumBitmap(bmp: Bitmap?) {
        if (albumBitmapRef !== bmp) {
            albumBitmapRef = bmp
            albumVersion++
            renderThread?.submitAlbumBitmap(bmp, albumVersion)
        }
    }

    @Synchronized
    fun attachSurface(context: Context, surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        detachSurface()
        val thread = UnifiedGlRenderThread(
            appContext = context.applicationContext,
            surfaceTexture = surfaceTexture,
            surfaceWidth = width,
            surfaceHeight = height,
            snapshotProvider = { snapshot.copy(phase = phaseProvider()) },
            frameProvider = { frameProvider() },
            peaksProvider = { peaks },
            playbackProvider = { playbackProvider() },
            lyricsProvider = { lyricsProvider() },
            albumColorProvider = { albumColorProvider() },
            onGlFailed = onGlFailed
        )
        thread.submitAlbumBitmap(albumBitmapRef, albumVersion)
        thread.setPaused(!shouldRenderLocked())
        thread.start()
        renderThread = thread
    }

    @Synchronized
    fun resizeSurface(width: Int, height: Int) {
        renderThread?.onResize(width, height)
    }

    @Synchronized
    fun detachSurface() {
        renderThread?.requestStop()
        renderThread = null
    }

    @Synchronized
    fun setLifecycleActive(active: Boolean) {
        lifecycleActive = active
        renderThread?.setPaused(!shouldRenderLocked())
    }

    @Synchronized
    fun setViewVisible(visible: Boolean) {
        viewVisible = visible
        renderThread?.setPaused(!shouldRenderLocked())
    }

    @Synchronized
    fun setExternalPaused(paused: Boolean) {
        externalPaused = paused
        renderThread?.setPaused(!shouldRenderLocked())
    }

    @Synchronized
    fun shutdown() {
        detachSurface()
    }

    private fun shouldRenderLocked(): Boolean = lifecycleActive && viewVisible && !externalPaused
}

private class UnifiedGlRenderThread(
    private val appContext: Context,
    private val surfaceTexture: SurfaceTexture,
    private var surfaceWidth: Int,
    private var surfaceHeight: Int,
    private val snapshotProvider: () -> UnifiedGlRenderSnapshot,
    private val frameProvider: () -> AudioAnalysisFrame,
    private val peaksProvider: () -> FloatArray,
    private val playbackProvider: () -> PlaybackMetadata,
    private val lyricsProvider: () -> LyricsUiState,
    private val albumColorProvider: () -> Pair<Color?, Color?>,
    private val onGlFailed: (String) -> Unit
) : Thread("UnifiedGlRenderThread") {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pauseLock = ReentrantLock()
    private val pauseCondition = pauseLock.newCondition()
    private val eglSession = GlEglWindowSession()
    private val bloomPipeline = GlBloomPipeline()
    private val adaptiveQuality = DepthAdaptiveQuality()

    @Volatile
    private var running = true

    @Volatile
    private var paused = false

    @Volatile
    private var sizeDirty = true

    @Volatile
    private var pendingAlbumBitmap: Bitmap? = null

    @Volatile
    private var pendingAlbumVersion = -1L

    private var uploadedAlbumVersion = -1L
    private var hasAlbumTexture = false
    private var albumTextureId = 0
    private var quadVboId = 0
    private var blitProgramId = 0
    private var blitPosLoc = -1
    private var blitTexLoc = -1
    private var blitAlphaLoc = -1
    private var blitScaleLoc = -1
    private var blitOffsetLoc = -1

    fun onResize(width: Int, height: Int) {
        pauseLock.withLock {
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            sizeDirty = true
            pauseCondition.signalAll()
        }
    }

    fun submitAlbumBitmap(bmp: Bitmap?, version: Long) {
        pauseLock.withLock {
            pendingAlbumBitmap = bmp
            pendingAlbumVersion = version
            pauseCondition.signalAll()
        }
    }

    fun setPaused(pause: Boolean) {
        pauseLock.withLock {
            paused = pause
            pauseCondition.signalAll()
        }
    }

    fun notifyStateChanged() {
        pauseLock.withLock {
            pauseCondition.signalAll()
        }
    }

    fun requestStop() {
        running = false
        pauseLock.withLock {
            paused = false
            pauseCondition.signalAll()
        }
        runCatching { join(500L) }
    }

    override fun run() {
        if (!eglSession.init(surfaceTexture)) {
            mainHandler.post {
                onGlFailed("OpenGL ES 2.0 context failed to initialize on this device. Switched to Standard Canvas.")
            }
            eglSession.release()
            return
        }

        if (!initSharedResources()) {
            mainHandler.post {
                onGlFailed("OpenGL shader compiler failed to start. Switched to Standard Canvas.")
            }
            cleanupSharedResources()
            eglSession.release()
            return
        }

        var lastTickNs = System.nanoTime()
        var lastPresentNs = 0L

        try {
            while (running) {
                pauseLock.withLock {
                    var wasPaused = false
                    while (running && paused) {
                        wasPaused = true
                        runCatching { pauseCondition.await() }
                        lastTickNs = System.nanoTime()
                    }
                    if (wasPaused) {
                        lastPresentNs = 0L
                        adaptiveQuality.reset()
                    }
                }
                if (!running) break

                val frameStartNs = System.nanoTime()
                val dtSec = ((frameStartNs - lastTickNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                lastTickNs = frameStartNs

                val snap = snapshotProvider()
                val audioFrame = frameProvider()
                val peaks = peaksProvider()

                if (sizeDirty) {
                    val w = surfaceWidth.coerceAtLeast(16)
                    val h = surfaceHeight.coerceAtLeast(16)
                    bloomPipeline.ensureSize(w, h)
                    sizeDirty = false
                }

                syncAlbumTextureIfNeeded()
                renderGlFrame(snap, audioFrame, peaks, dtSec)
                eglSession.swapBuffers()

                val postSwapNs = System.nanoTime()
                val targetFps = snap.config.targetFps.coerceIn(30, 90)
                if (lastPresentNs > 0L) {
                    val observedMs = (postSwapNs - lastPresentNs) / 1_000_000f
                    adaptiveQuality.recordFrame(observedMs, targetFps)
                }
                lastPresentNs = postSwapNs

                val targetFrameNs = 1_000_000_000L / targetFps
                val elapsedNs = postSwapNs - frameStartNs
                val sleepNs = targetFrameNs - elapsedNs
                if (sleepNs > 1_000_000L) {
                    val sleepMs = sleepNs / 1_000_000L
                    val remNs = (sleepNs % 1_000_000L).toInt()
                    runCatching { Thread.sleep(sleepMs, remNs) }
                }
            }
        } finally {
            cleanupSharedResources()
            eglSession.release()
        }
    }

    private fun initSharedResources(): Boolean {
        quadVboId = GlUtils.createQuadVbo()
        albumTextureId = GlUtils.createTexture2D()
        bloomPipeline.ensurePrograms()

        blitProgramId = GlUtils.createProgram(
            GlUtils.PASSTHROUGH_VERTEX_SHADER,
            GlUtils.TEXTURE_BLIT_FRAGMENT_SHADER
        )
        if (blitProgramId == 0) return false
        blitPosLoc = GLES20.glGetAttribLocation(blitProgramId, "aPos")
        blitTexLoc = GLES20.glGetUniformLocation(blitProgramId, "uTexture")
        blitAlphaLoc = GLES20.glGetUniformLocation(blitProgramId, "uAlpha")
        blitScaleLoc = GLES20.glGetUniformLocation(blitProgramId, "uScale")
        blitOffsetLoc = GLES20.glGetUniformLocation(blitProgramId, "uOffset")

        val placeholder = GlUtils.createPlaceholderBitmap()
        GlUtils.uploadBitmapToTexture(albumTextureId, placeholder)
        placeholder.recycle()
        return quadVboId != 0
    }

    private fun syncAlbumTextureIfNeeded() {
        val ver = pendingAlbumVersion
        if (ver == uploadedAlbumVersion) return
        val bmp = pendingAlbumBitmap
        if (bmp != null && !bmp.isRecycled) {
            GlUtils.uploadBitmapToTexture(albumTextureId, bmp)
            hasAlbumTexture = true
        } else {
            hasAlbumTexture = false
        }
        uploadedAlbumVersion = ver
    }

    private fun renderGlFrame(
        snap: UnifiedGlRenderSnapshot,
        audioFrame: AudioAnalysisFrame,
        peaks: FloatArray,
        dtSec: Float
    ) {
        val w = surfaceWidth.coerceAtLeast(16)
        val h = surfaceHeight.coerceAtLeast(16)
        bloomPipeline.bindSceneTarget()
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glClearColor(snap.bgRed, snap.bgGreen, snap.bgBlue, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // Optional album art backdrop texture inside GL
        val style = snap.config.activeStyle
        if (snap.config.showAlbumArtBg &&
            hasAlbumTexture &&
            !snap.config.useOledBlackBg &&
            !style.isVideoBackground &&
            style != VisualizerStyle.VFD_STEREO_VU &&
            style != VisualizerStyle.GOLD_WATTS_VU
        ) {
            GLES20.glUseProgram(blitProgramId)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, albumTextureId)
            GLES20.glUniform1i(blitTexLoc, 0)
            GLES20.glUniform1f(blitAlphaLoc, 0.20f)
            GLES20.glUniform2f(blitScaleLoc, 1f, 1f)
            GLES20.glUniform2f(blitOffsetLoc, 0f, 0f)
            GlUtils.drawTexturedQuad(quadVboId, blitPosLoc)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }

        // Phase 4 & 5 shader visualizers and GL lyrics render here inside the shared scene FBO
        val bloomStrength = (snap.config.glowBlur * 0.85f).coerceIn(0f, 1f)
        val bloomPasses = if (adaptiveQuality.activeSmokeLayers <= 3) 1 else 2
        bloomPipeline.composeBloomToScreen(
            quadVboId = quadVboId,
            glowStrength = bloomStrength,
            brightness = snap.config.brightness.coerceIn(0.2f, 1.0f),
            passes = bloomPasses
        )
    }

    private fun cleanupSharedResources() {
        bloomPipeline.releaseAll()
        if (quadVboId != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(quadVboId), 0)
            quadVboId = 0
        }
        if (albumTextureId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(albumTextureId), 0)
            albumTextureId = 0
        }
        if (blitProgramId != 0) {
            GLES20.glDeleteProgram(blitProgramId)
            blitProgramId = 0
        }
    }
}
