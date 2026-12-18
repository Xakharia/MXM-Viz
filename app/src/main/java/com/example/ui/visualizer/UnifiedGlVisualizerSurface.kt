package com.example.ui.visualizer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.AudioAnalysisFrame
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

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
    val highlightRed: Float = 1f,
    val highlightGreen: Float = 1f,
    val highlightBlue: Float = 1f,
    val bgRed: Float = 0.03f,
    val bgGreen: Float = 0.04f,
    val bgBlue: Float = 0.07f,
    val phase: Float = 0f,
    val compactLyrics: Boolean = false,
    val densityScale: Float = 2f
)

/**
 * Shared OpenGL ES 3.0+ TextureView surface (with clean ES 2.0 fallback) that renders
 * all non-depth VisualizerStyles including:
 * - Bloom ping-pong FBO pipeline with VAO quad geometry
 * - 64x1 RGBA audio texture for zero-allocation shader spectrum/peaks/waveform sampling
 * - 3D Stereo VFD & Gold Watts analog meters with Gaussian glow and dynamic tilting needle shadows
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
    gravityProvider: () -> CalibratedGravity = { CalibratedGravity() },
    onGlStartupFailed: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val densityScale = LocalDensity.current.density
    val currentFrameProvider by rememberUpdatedState(frameProvider)
    val currentPhaseProvider by rememberUpdatedState(phaseProvider)
    val currentPlayback by rememberUpdatedState(playback)
    val currentLyricsState by rememberUpdatedState(lyricsState)
    val currentAlbumColors by rememberUpdatedState(albumColors)
    val currentAlbumBitmap by rememberUpdatedState(albumBitmap)
    val currentGravityProvider by rememberUpdatedState(gravityProvider)
    val currentOnGlFailed by rememberUpdatedState(onGlStartupFailed)

    val controller = remember { UnifiedGlSurfaceController() }
    val bgColor = when {
        config.activeStyle == VisualizerStyle.VFD_STEREO_VU -> Color(0xFF0A0D0E)
        config.activeStyle == VisualizerStyle.GOLD_WATTS_VU -> Color(0xFF140D04)
        config.activeStyle == VisualizerStyle.STEREO_NEON_DOTS ||
            config.activeStyle == VisualizerStyle.STEREO_VFD_TAPE -> Color.Black
        config.activeStyle == VisualizerStyle.STEREO_CONSOLE_GREEN -> Color(0xFF050706)
        config.useOledBlackBg || config.activeStyle.isVideoBackground -> Color.Black
        else -> Color(config.backgroundHex)
    }
    val palette = resolveEffectiveVisualizerPalette(config, albumColors.first, albumColors.second)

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
            highlightRed = palette.highlight.red,
            highlightGreen = palette.highlight.green,
            highlightBlue = palette.highlight.blue,
            bgRed = bgColor.red,
            bgGreen = bgColor.green,
            bgBlue = bgColor.blue,
            phase = phaseProvider(),
            compactLyrics = compactLyrics,
            densityScale = densityScale
        )
    )
    controller.frameProvider = { currentFrameProvider() }
    controller.phaseProvider = { currentPhaseProvider() }
    controller.peaks = peaks
    controller.playbackProvider = { currentPlayback }
    controller.lyricsProvider = { currentLyricsState }
    controller.albumColorProvider = { currentAlbumColors }
    controller.gravityProvider = { currentGravityProvider() }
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
    var gravityProvider: () -> CalibratedGravity = { CalibratedGravity() }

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
            gravityProvider = { gravityProvider() },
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
    private val gravityProvider: () -> CalibratedGravity,
    private val onGlFailed: (String) -> Unit
) : Thread("UnifiedGlRenderThread") {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pauseLock = ReentrantLock()
    private val pauseCondition = pauseLock.newCondition()
    private val eglSession = GlEglWindowSession()
    private val bloomPipeline = GlBloomPipeline()
    private val adaptiveQuality = DepthAdaptiveQuality()
    private val glStereoBallistics = StereoMeterBallistics()
    private var lastBallisticsStyle: VisualizerStyle? = null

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
    private var albumTexWidth = 1
    private var albumTexHeight = 1
    private var albumTextureId = 0
    private var audioTextureId = 0
    private var quadVboId = 0
    private var quadVaoId = 0

    // Pre-allocated 64x1 RGBA buffer (256 bytes) for zero-GC audio upload
    private val audioByteBuf: ByteBuffer = ByteBuffer.allocateDirect(64 * 4).order(ByteOrder.nativeOrder())
    private var smoothedFrame = AudioAnalysisFrame()

    // Backdrop blit shader
    private var blitProgramId = 0
    private var blitPosLoc = -1
    private var blitTexLoc = -1
    private var blitAlphaLoc = -1
    private var blitScaleLoc = -1
    private var blitOffsetLoc = -1

    // Procedural ES 3.00 / 2.00 stage shader (styles 0..16)
    private var stageProgramId = 0
    private var stPosLoc = -1
    private var stAudioTexLoc = -1
    private var stStyleLoc = -1
    private var stPhaseLoc = -1
    private var stBassLoc = -1
    private var stMidLoc = -1
    private var stTrebleLoc = -1
    private var stBeatLoc = -1
    private var stIntensityLoc = -1
    private var stFreqTiltLoc = -1
    private var stGlowLoc = -1
    private var stStereo3dLoc = -1
    private var stLeftLvlLoc = -1
    private var stRightLvlLoc = -1
    private var stLeftPkLoc = -1
    private var stRightPkLoc = -1
    private var stResLoc = -1
    private var stStereoTiltLoc = -1
    private var stShadowOffLoc = -1
    private var stPrimaryLoc = -1
    private var stSecondaryLoc = -1
    private var stTertiaryLoc = -1
    private var stHighlightLoc = -1
    private var stRainbowLoc = -1
    private var stStemLevelsLoc = -1

    // 3D Analog Stereo Dial + Needle + Dynamic Tilting Shadow Shaders (styles 17..18)
    private var stereoDialTexId = 0
    private var cachedDialStyle: VisualizerStyle? = null
    private var cachedDialW = -1
    private var cachedDialH = -1
    private var cachedDialTrueStereo: Boolean? = null
    private var cachedDialArtVisBucket = -1

    private var stereoOverlayTexId = 0
    private var cachedOverlayStyle: VisualizerStyle? = null
    private var cachedOverlayW = -1
    private var cachedOverlayH = -1

    private var stereoReadoutTexId = 0
    private var readoutBitmap: Bitmap? = null
    private var readoutCanvas: AndroidCanvas? = null
    private var cachedLeftDbText = ""
    private var cachedRightDbText = ""
    private var cachedReadoutStyle: VisualizerStyle? = null
    private var lastReadoutUploadNs = 0L
    private val readoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
        textSize = 27f
    }

    private var stereoDialProgramId = 0
    private var sdPosLoc = -1
    private var sdMvpLoc = -1
    private var sdZOffLoc = -1
    private var sdTexLoc = -1
    private var sdTiltLoc = -1
    private var sdStereo3dLoc = -1
    private var sdBeatLoc = -1
    private var sdIsGoldLoc = -1

    private var stereoNeedleProgramId = 0
    private var snPosLoc = -1
    private var snMvpLoc = -1
    private var snZOffLoc = -1
    private var snIsGoldLoc = -1
    private var snLeftNeedleLoc = -1
    private var snRightNeedleLoc = -1
    private var snLeftTrailNeedleLoc = -1
    private var snRightTrailNeedleLoc = -1
    private var snLeftMaxLedLoc = -1
    private var snRightMaxLedLoc = -1
    private var snShadowOffLoc = -1
    private var snPortraitLoc = -1
    private var snGlowLoc = -1
    private var snResLoc = -1
    private var snPrimaryBoundsLoc = -1
    private var snSecondaryBoundsLoc = -1

    private var stereoReadoutProgramId = 0
    private var srPosLoc = -1
    private var srMvpLoc = -1
    private var srZOffLoc = -1
    private var srQuadNdcLoc = -1
    private var srUvRectLoc = -1
    private var srTexLoc = -1

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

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
                onGlFailed("OpenGL context failed to initialize on this device. Switched to Standard Canvas.")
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
                        glStereoBallistics.reset()
                    }
                }
                if (!running) break

                val frameStartNs = System.nanoTime()
                val dtSec = ((frameStartNs - lastTickNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                lastTickNs = frameStartNs

                val snap = snapshotProvider()
                val rawFrame = frameProvider()
                smoothedFrame = smoothAudioFrame(smoothedFrame, rawFrame, dtSec)
                val peaks = peaksProvider()

                if (sizeDirty) {
                    val w = surfaceWidth.coerceAtLeast(16)
                    val h = surfaceHeight.coerceAtLeast(16)
                    bloomPipeline.ensureSize(w, h)
                    sizeDirty = false
                }

                syncAlbumTextureIfNeeded()
                renderGlFrame(snap, smoothedFrame, peaks, dtSec)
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
        val useEs3 = eglSession.isEs3
        quadVboId = GlUtils.createQuadVbo()
        if (quadVboId == 0) return false
        if (useEs3) {
            quadVaoId = GlUtils.createQuadVao(quadVboId, 0)
        }

        albumTextureId = GlUtils.createTexture2D()
        stereoDialTexId = GlUtils.createTexture2D(GLES20.GL_LINEAR)
        stereoOverlayTexId = GlUtils.createTexture2D(GLES20.GL_LINEAR)
        stereoReadoutTexId = GlUtils.createTexture2D(GLES20.GL_LINEAR)
        readoutBitmap = Bitmap.createBitmap(READOUT_ATLAS_W, READOUT_ATLAS_H, Bitmap.Config.ARGB_8888).also { bmp ->
            readoutCanvas = AndroidCanvas(bmp)
            GlUtils.uploadBitmapToTexture(stereoReadoutTexId, bmp)
        }

        audioTextureId = GlUtils.createTexture2D(GLES20.GL_LINEAR)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, audioTextureId)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 64, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

        bloomPipeline.ensurePrograms(isEs3 = useEs3)

        blitProgramId = if (useEs3) {
            GlUtils.createProgram(GlUtils.PASSTHROUGH_VERTEX_SHADER_ES3, GlUtils.TEXTURE_BLIT_FRAGMENT_SHADER_ES3)
        } else 0
        if (blitProgramId == 0) {
            blitProgramId = GlUtils.createProgram(GlUtils.PASSTHROUGH_VERTEX_SHADER, GlUtils.TEXTURE_BLIT_FRAGMENT_SHADER)
        }
        if (blitProgramId == 0) return false
        blitPosLoc = GLES20.glGetAttribLocation(blitProgramId, "aPos")
        blitTexLoc = GLES20.glGetUniformLocation(blitProgramId, "uTexture")
        blitAlphaLoc = GLES20.glGetUniformLocation(blitProgramId, "uAlpha")
        blitScaleLoc = GLES20.glGetUniformLocation(blitProgramId, "uScale")
        blitOffsetLoc = GLES20.glGetUniformLocation(blitProgramId, "uOffset")

        stageProgramId = if (useEs3) {
            GlUtils.createProgram(GlUtils.PASSTHROUGH_VERTEX_SHADER_ES3, UnifiedGlShaders.UNIFIED_STAGE_FRAGMENT_SHADER_ES3)
        } else 0
        if (stageProgramId == 0) {
            stageProgramId = GlUtils.createProgram(GlUtils.PASSTHROUGH_VERTEX_SHADER, UnifiedGlShaders.UNIFIED_STAGE_FRAGMENT_SHADER_ES2)
        }
        if (stageProgramId == 0) return false
        stPosLoc = GLES20.glGetAttribLocation(stageProgramId, "aPos")
        stAudioTexLoc = GLES20.glGetUniformLocation(stageProgramId, "uAudioTex")
        stStyleLoc = GLES20.glGetUniformLocation(stageProgramId, "uStyleIndex")
        stPhaseLoc = GLES20.glGetUniformLocation(stageProgramId, "uPhase")
        stBassLoc = GLES20.glGetUniformLocation(stageProgramId, "uBass")
        stMidLoc = GLES20.glGetUniformLocation(stageProgramId, "uMid")
        stTrebleLoc = GLES20.glGetUniformLocation(stageProgramId, "uTreble")
        stBeatLoc = GLES20.glGetUniformLocation(stageProgramId, "uBeat")
        stIntensityLoc = GLES20.glGetUniformLocation(stageProgramId, "uIntensity")
        stFreqTiltLoc = GLES20.glGetUniformLocation(stageProgramId, "uFreqTilt")
        stGlowLoc = GLES20.glGetUniformLocation(stageProgramId, "uGlow")
        stStereo3dLoc = GLES20.glGetUniformLocation(stageProgramId, "uStereo3d")
        stLeftLvlLoc = GLES20.glGetUniformLocation(stageProgramId, "uLeftLevel")
        stRightLvlLoc = GLES20.glGetUniformLocation(stageProgramId, "uRightLevel")
        stLeftPkLoc = GLES20.glGetUniformLocation(stageProgramId, "uLeftPeak")
        stRightPkLoc = GLES20.glGetUniformLocation(stageProgramId, "uRightPeak")
        stResLoc = GLES20.glGetUniformLocation(stageProgramId, "uResolution")
        stStereoTiltLoc = GLES20.glGetUniformLocation(stageProgramId, "uStereoTilt")
        stShadowOffLoc = GLES20.glGetUniformLocation(stageProgramId, "uShadowOffset")
        stPrimaryLoc = GLES20.glGetUniformLocation(stageProgramId, "uPrimary")
        stSecondaryLoc = GLES20.glGetUniformLocation(stageProgramId, "uSecondary")
        stTertiaryLoc = GLES20.glGetUniformLocation(stageProgramId, "uTertiary")
        stHighlightLoc = GLES20.glGetUniformLocation(stageProgramId, "uHighlight")
        stRainbowLoc = GLES20.glGetUniformLocation(stageProgramId, "uRainbowPrism")
        stStemLevelsLoc = GLES20.glGetUniformLocation(stageProgramId, "uStemLevels")

        stereoDialProgramId = if (useEs3) {
            GlUtils.createProgram(UnifiedGlShaders.STEREO_3D_QUAD_VERTEX_SHADER_ES3, UnifiedGlShaders.STEREO_DIAL_FRAGMENT_SHADER_ES3)
        } else 0
        if (stereoDialProgramId == 0) {
            stereoDialProgramId = GlUtils.createProgram(UnifiedGlShaders.STEREO_3D_QUAD_VERTEX_SHADER_ES2, UnifiedGlShaders.STEREO_DIAL_FRAGMENT_SHADER_ES2)
        }
        if (stereoDialProgramId != 0) {
            sdPosLoc = GLES20.glGetAttribLocation(stereoDialProgramId, "aPos")
            sdMvpLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uMvp")
            sdZOffLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uZOffset")
            sdTexLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uDialTex")
            sdTiltLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uTilt")
            sdStereo3dLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uStereo3d")
            sdBeatLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uBeat")
            sdIsGoldLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uIsGold")
        }

        stereoNeedleProgramId = if (useEs3) {
            GlUtils.createProgram(UnifiedGlShaders.STEREO_3D_QUAD_VERTEX_SHADER_ES3, UnifiedGlShaders.STEREO_NEEDLE_FRAGMENT_SHADER_ES3)
        } else 0
        if (stereoNeedleProgramId == 0) {
            stereoNeedleProgramId = GlUtils.createProgram(UnifiedGlShaders.STEREO_3D_QUAD_VERTEX_SHADER_ES2, UnifiedGlShaders.STEREO_NEEDLE_FRAGMENT_SHADER_ES2)
        }
        if (stereoNeedleProgramId != 0) {
            snPosLoc = GLES20.glGetAttribLocation(stereoNeedleProgramId, "aPos")
            snMvpLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uMvp")
            snZOffLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uZOffset")
            snIsGoldLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uIsGold")
            snLeftNeedleLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uLeftNeedle")
            snRightNeedleLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uRightNeedle")
            snLeftTrailNeedleLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uLeftTrailNeedle")
            snRightTrailNeedleLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uRightTrailNeedle")
            snLeftMaxLedLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uLeftMaxLed")
            snRightMaxLedLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uRightMaxLed")
            snShadowOffLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uShadowOffset")
            snPortraitLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uIsPortrait")
            snGlowLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uGlow")
            snResLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uResolution")
            snPrimaryBoundsLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uPrimaryBounds")
            snSecondaryBoundsLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uSecondaryBounds")
        }

        stereoReadoutProgramId = if (useEs3) {
            GlUtils.createProgram(UnifiedGlShaders.STEREO_READOUT_VERTEX_SHADER_ES3, UnifiedGlShaders.STEREO_READOUT_FRAGMENT_SHADER_ES3)
        } else 0
        if (stereoReadoutProgramId == 0) {
            stereoReadoutProgramId = GlUtils.createProgram(UnifiedGlShaders.STEREO_READOUT_VERTEX_SHADER_ES2, UnifiedGlShaders.STEREO_READOUT_FRAGMENT_SHADER_ES2)
        }
        if (stereoReadoutProgramId != 0) {
            srPosLoc = GLES20.glGetAttribLocation(stereoReadoutProgramId, "aPos")
            srMvpLoc = GLES20.glGetUniformLocation(stereoReadoutProgramId, "uMvp")
            srZOffLoc = GLES20.glGetUniformLocation(stereoReadoutProgramId, "uZOffset")
            srQuadNdcLoc = GLES20.glGetUniformLocation(stereoReadoutProgramId, "uQuadNdc")
            srUvRectLoc = GLES20.glGetUniformLocation(stereoReadoutProgramId, "uUvRect")
            srTexLoc = GLES20.glGetUniformLocation(stereoReadoutProgramId, "uTexture")
        }

        val placeholder = GlUtils.createPlaceholderBitmap()
        GlUtils.uploadBitmapToTexture(albumTextureId, placeholder)
        placeholder.recycle()
        return true
    }

    private fun syncAlbumTextureIfNeeded() {
        val ver = pendingAlbumVersion
        if (ver == uploadedAlbumVersion) return
        val bmp = pendingAlbumBitmap
        if (bmp != null && !bmp.isRecycled) {
            GlUtils.uploadBitmapToTexture(albumTextureId, bmp)
            albumTexWidth = bmp.width.coerceAtLeast(1)
            albumTexHeight = bmp.height.coerceAtLeast(1)
            hasAlbumTexture = true
        } else {
            albumTexWidth = 1
            albumTexHeight = 1
            hasAlbumTexture = false
        }
        uploadedAlbumVersion = ver
    }

    private fun uploadAudioFrameToTexture(audioFrame: AudioAnalysisFrame, peaks: FloatArray) {
        val spec = audioFrame.spectrum
        val wave = audioFrame.waveform
        audioByteBuf.position(0)
        for (i in 0 until 64) {
            val s = if (i < spec.size) spec[i].coerceIn(0f, 1f) else 0f
            val p = if (i < peaks.size) peaks[i].coerceIn(0f, 1f) else 0f
            val w1 = if (i < wave.size) (wave[i].coerceIn(-1f, 1f) * 0.5f + 0.5f) else 0.5f
            val w2 = if (i + 64 < wave.size) (wave[i + 64].coerceIn(-1f, 1f) * 0.5f + 0.5f) else w1
            audioByteBuf.put((s * 255f).toInt().coerceIn(0, 255).toByte())
            audioByteBuf.put((p * 255f).toInt().coerceIn(0, 255).toByte())
            audioByteBuf.put((w1 * 255f).toInt().coerceIn(0, 255).toByte())
            audioByteBuf.put((w2 * 255f).toInt().coerceIn(0, 255).toByte())
        }
        audioByteBuf.position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, audioTextureId)
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, 64, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, audioByteBuf)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    private fun renderGlFrame(
        snap: UnifiedGlRenderSnapshot,
        audioFrame: AudioAnalysisFrame,
        peaks: FloatArray,
        dtSec: Float
    ) {
        val w = surfaceWidth.coerceAtLeast(16)
        val h = surfaceHeight.coerceAtLeast(16)
        val style = snap.config.activeStyle
        if (lastBallisticsStyle != style) {
            glStereoBallistics.reset()
            lastBallisticsStyle = style
        }

        // Update peak-hold array identically to standard canvas path
        val baseIntensity = snap.config.intensity.coerceIn(0.3f, 2.0f)
        val spec = audioFrame.spectrum
        for (i in 0 until min(spec.size, peaks.size)) {
            val v = (spec[i] * baseIntensity).coerceIn(0f, 1f)
            peaks[i] = if (v >= peaks[i]) v else (peaks[i] - 0.012f).coerceAtLeast(v)
        }

        val calGrav = gravityProvider()
        val (yawRad, pitchRad) = DepthTiltController.stepFrame(
            sensorX = calGrav.tiltX,
            sensorY = calGrav.tiltY,
            dtSec = dtSec,
            movementAmount = if (style.isStereoMeter && snap.config.stereo3dDepthEnabled) 0.42f else 0.0f,
            movementSpeed = 0.85f
        )

        bloomPipeline.bindSceneTarget()
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glClearColor(snap.bgRed, snap.bgGreen, snap.bgBlue, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // Optional album art backdrop inside GL (fit-to-screen, centered, 0%..100%)
        val artAlpha = snap.config.effectiveAlbumArtVisibility
        if (artAlpha > 0.005f && hasAlbumTexture) {
            val viewAspect = w.toFloat() / h.toFloat().coerceAtLeast(1f)
            val artAspect = albumTexWidth.toFloat() / albumTexHeight.toFloat().coerceAtLeast(1f)
            val fitScaleX = if (artAspect >= viewAspect) 1f else (artAspect / viewAspect).coerceIn(0.15f, 1f)
            val fitScaleY = if (artAspect >= viewAspect) (viewAspect / artAspect).coerceIn(0.15f, 1f) else 1f
            GLES20.glUseProgram(blitProgramId)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, albumTextureId)
            GLES20.glUniform1i(blitTexLoc, 0)
            GLES20.glUniform1f(blitAlphaLoc, artAlpha)
            GLES20.glUniform2f(blitScaleLoc, fitScaleX, fitScaleY)
            GLES20.glUniform2f(blitOffsetLoc, 0f, 0f)
            GlUtils.drawTexturedQuad(quadVboId, blitPosLoc, quadVaoId)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }

        val stereo3d = style.isStereoMeter && snap.config.stereo3dDepthEnabled
        val (shOffX, shOffY) = StereoTiltMath.computeNormalizedShadowOffset(
            gravityX = calGrav.gx,
            gravityY = calGrav.gy,
            stereo3dEnabled = stereo3d
        )

        if (style == VisualizerStyle.VFD_STEREO_VU || style == VisualizerStyle.GOLD_WATTS_VU) {
            renderAnalogStereo3d(
                snap = snap,
                audioFrame = audioFrame,
                peaks = peaks,
                w = w,
                h = h,
                dtSec = dtSec,
                yawRad = yawRad,
                pitchRad = pitchRad,
                shadowOffX = shOffX,
                shadowOffY = shOffY,
                stereo3d = stereo3d
            )
        } else if (!style.isVideoBackground && !style.isDepthFamily) {
            uploadAudioFrameToTexture(audioFrame, peaks)
            val stereoPeak = if (style.isStereoMeter) {
                updateStereoPeakState(
                    frame = audioFrame,
                    peaks = peaks,
                    intensity = baseIntensity,
                    isGlowPass = false,
                    dtSec = dtSec,
                    ballistics = glStereoBallistics
                )
            } else null

            GLES20.glUseProgram(stageProgramId)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, audioTextureId)
            GLES20.glUniform1i(stAudioTexLoc, 0)
            GLES20.glUniform1i(stStyleLoc, style.index)
            GLES20.glUniform1f(stPhaseLoc, snap.phase)
            GLES20.glUniform1f(stBassLoc, audioFrame.bass.coerceIn(0f, 1f))
            GLES20.glUniform1f(stMidLoc, audioFrame.mid.coerceIn(0f, 1f))
            GLES20.glUniform1f(stTrebleLoc, audioFrame.treble.coerceIn(0f, 1f))
            GLES20.glUniform1f(stBeatLoc, audioFrame.beatIntensity.coerceIn(0f, 1f))
            GLES20.glUniform1f(stIntensityLoc, baseIntensity)
            GLES20.glUniform1f(stFreqTiltLoc, snap.config.frequencyTilt.coerceIn(-1f, 1f))
            GLES20.glUniform1f(stGlowLoc, snap.config.glowBlur.coerceIn(0f, 1f))
            GLES20.glUniform1f(stStereo3dLoc, if (stereo3d) 1f else 0f)
            GLES20.glUniform1f(stLeftLvlLoc, stereoPeak?.left ?: audioFrame.leftLevel)
            GLES20.glUniform1f(stRightLvlLoc, stereoPeak?.right ?: audioFrame.rightLevel)
            GLES20.glUniform1f(stLeftPkLoc, stereoPeak?.leftPeak ?: audioFrame.leftLevel)
            GLES20.glUniform1f(stRightPkLoc, stereoPeak?.rightPeak ?: audioFrame.rightLevel)
            GLES20.glUniform2f(stResLoc, w.toFloat(), h.toFloat())
            GLES20.glUniform2f(stStereoTiltLoc, yawRad, pitchRad)
            GLES20.glUniform2f(stShadowOffLoc, shOffX, shOffY)
            GLES20.glUniform3f(stPrimaryLoc, snap.primaryRed, snap.primaryGreen, snap.primaryBlue)
            GLES20.glUniform3f(stSecondaryLoc, snap.secondaryRed, snap.secondaryGreen, snap.secondaryBlue)
            GLES20.glUniform3f(stTertiaryLoc, snap.tertiaryRed, snap.tertiaryGreen, snap.tertiaryBlue)
            GLES20.glUniform3f(stHighlightLoc, snap.highlightRed, snap.highlightGreen, snap.highlightBlue)
            GLES20.glUniform1i(
                stRainbowLoc,
                if (snap.config.colorScheme == VisualizerColorScheme.RAINBOW_PRISM && !style.isReactiveStemStyle) 1 else 0
            )
            if (stStemLevelsLoc >= 0) {
                val stems = computeReactiveStemLevels(audioFrame, snap.config)
                GLES20.glUniform4f(stStemLevelsLoc, stems.bass, stems.snare, stems.hiHat, stems.vocal)
            }
            GlUtils.drawTexturedQuad(quadVboId, stPosLoc, quadVaoId)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

            // Crisp cached static channel labels & dB scale overlay for new stereo meter styles 18..20
            if (style == VisualizerStyle.STEREO_NEON_DOTS ||
                style == VisualizerStyle.STEREO_VFD_TAPE ||
                style == VisualizerStyle.STEREO_CONSOLE_GREEN
            ) {
                if (cachedOverlayStyle != style || cachedOverlayW != w || cachedOverlayH != h) {
                    val overlayBmp = StereoReferenceOverlayRasterizer.rasterizeOverlayBitmap(
                        style = style,
                        widthPx = w,
                        heightPx = h,
                        densityScale = snap.densityScale
                    )
                    GlUtils.uploadBitmapToTexture(stereoOverlayTexId, overlayBmp)
                    overlayBmp.recycle()
                    cachedOverlayStyle = style
                    cachedOverlayW = w
                    cachedOverlayH = h
                }
                val parallaxScale = when {
                    !stereo3d -> 0f
                    style == VisualizerStyle.STEREO_CONSOLE_GREEN -> 0.014f
                    else -> 0.025f
                }
                val offX = -yawRad * parallaxScale
                val offY = -pitchRad * parallaxScale
                GLES20.glUseProgram(blitProgramId)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stereoOverlayTexId)
                GLES20.glUniform1i(blitTexLoc, 0)
                GLES20.glUniform1f(blitAlphaLoc, 1.0f)
                GLES20.glUniform2f(blitScaleLoc, 1.0f, 1.0f)
                GLES20.glUniform2f(blitOffsetLoc, offX, offY)
                GlUtils.drawTexturedQuad(quadVboId, blitPosLoc, quadVaoId)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            }
        }

        val bloomStrength = if (style.supportsGlowBlur) {
            (snap.config.glowBlur * 0.85f).coerceIn(0f, 1f)
        } else 0f
        val bloomPasses = when {
            style.isStereoMeter && bloomStrength <= 0.35f -> 1
            adaptiveQuality.activeSmokeLayers <= 3 -> 1
            else -> 2
        }
        bloomPipeline.composeBloomToScreen(
            quadVboId = quadVboId,
            glowStrength = bloomStrength,
            brightness = snap.config.brightness.coerceIn(0.2f, 1.0f),
            passes = bloomPasses,
            quadVaoId = quadVaoId
        )
    }

    private fun renderAnalogStereo3d(
        snap: UnifiedGlRenderSnapshot,
        audioFrame: AudioAnalysisFrame,
        peaks: FloatArray,
        w: Int,
        h: Int,
        dtSec: Float,
        yawRad: Float,
        pitchRad: Float,
        shadowOffX: Float,
        shadowOffY: Float,
        stereo3d: Boolean
    ) {
        if (stereoDialProgramId == 0 || stereoNeedleProgramId == 0) return
        val style = snap.config.activeStyle
        val isGold = if (style == VisualizerStyle.GOLD_WATTS_VU) 1f else 0f
        val stereoRms = updateStereoRmsState(
            frame = audioFrame,
            peaks = peaks,
            intensity = snap.config.intensity,
            isGlowPass = false,
            dtSec = dtSec,
            ballistics = glStereoBallistics
        )

        val artAlpha = snap.config.effectiveAlbumArtVisibility
        val artVisBucket = (artAlpha * 25f).roundToInt()
        if (cachedDialStyle != style ||
            cachedDialW != w ||
            cachedDialH != h ||
            cachedDialTrueStereo != stereoRms.isTrueStereo ||
            cachedDialArtVisBucket != artVisBucket
        ) {
            val plateBmp = StereoTiltMath.rasterizeAnalogDialPlateBitmap(
                style = style,
                widthPx = w,
                heightPx = h,
                isTrueStereo = stereoRms.isTrueStereo,
                densityScale = snap.densityScale,
                artVisibility = artAlpha
            )
            GlUtils.uploadBitmapToTexture(stereoDialTexId, plateBmp)
            plateBmp.recycle()
            cachedDialStyle = style
            cachedDialW = w
            cachedDialH = h
            cachedDialTrueStereo = stereoRms.isTrueStereo
            cachedDialArtVisBucket = artVisBucket
        }

        // Compute 3D perspective camera so the stereo meter panel subtly tilts with phone angle
        val camDist = 2.4142135f // 1 / tan(22.5 deg) so a -1..1 quad exactly fills height at z = 0 when flat
        val fovYDeg = 45f
        val aspect = w.toFloat() / h.toFloat().coerceAtLeast(1f)
        Matrix.perspectiveM(projMatrix, 0, fovYDeg, aspect, 0.2f, 20f)
        val effYaw = if (stereo3d) (yawRad * 0.42f).coerceIn(-0.16f, 0.16f) else 0f
        val effPitch = if (stereo3d) (pitchRad * 0.42f).coerceIn(-0.14f, 0.14f) else 0f
        val eyeX = sin(effYaw) * camDist
        val eyeY = sin(effPitch) * camDist
        val eyeZ = cos(effYaw) * cos(effPitch) * camDist
        Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.scaleM(viewMatrix, 0, aspect, 1f, 1f)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        // 1. Draw backlit 3D dial face
        GLES20.glUseProgram(stereoDialProgramId)
        GLES20.glUniformMatrix4fv(sdMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(sdZOffLoc, 0f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stereoDialTexId)
        GLES20.glUniform1i(sdTexLoc, 0)
        GLES20.glUniform2f(sdTiltLoc, effYaw, effPitch)
        GLES20.glUniform1f(sdStereo3dLoc, if (stereo3d) 1f else 0f)
        GLES20.glUniform1f(sdBeatLoc, audioFrame.beatIntensity.coerceIn(0f, 1f))
        GLES20.glUniform1f(sdIsGoldLoc, isGold)
        GlUtils.drawTexturedQuad(quadVboId, sdPosLoc, quadVaoId)

        // 2. Draw crisp floating needles + subtle fast-swing trails + tilting shadows above dial
        val slots = StereoTiltMath.computeSlotBoundsList(w.toFloat(), h.toFloat())
        val b0 = slots.getOrNull(0)?.first
        val b1 = slots.getOrNull(1)?.first
        val wf = w.toFloat().coerceAtLeast(1f)
        val hf = h.toFloat().coerceAtLeast(1f)
        val nowNs = System.nanoTime()
        val ledPulse = 0.38f + 0.62f * (0.5f + 0.5f * sin((nowNs / 1_000_000_000.0) * 12.5).toFloat())

        GLES20.glUseProgram(stereoNeedleProgramId)
        GLES20.glUniformMatrix4fv(snMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(snZOffLoc, if (stereo3d) 0.028f else 0.0f)
        GLES20.glUniform1f(snIsGoldLoc, isGold)
        GLES20.glUniform1f(snLeftNeedleLoc, stereoRms.leftNeedle)
        GLES20.glUniform1f(snRightNeedleLoc, stereoRms.rightNeedle)
        GLES20.glUniform1f(snLeftTrailNeedleLoc, stereoRms.leftTrailNeedle)
        GLES20.glUniform1f(snRightTrailNeedleLoc, stereoRms.rightTrailNeedle)
        if (snLeftMaxLedLoc >= 0) {
            GLES20.glUniform1f(snLeftMaxLedLoc, (stereoRms.leftMaxLed * ledPulse).coerceIn(0f, 1f))
        }
        if (snRightMaxLedLoc >= 0) {
            GLES20.glUniform1f(snRightMaxLedLoc, (stereoRms.rightMaxLed * ledPulse).coerceIn(0f, 1f))
        }
        GLES20.glUniform2f(snShadowOffLoc, shadowOffX, shadowOffY)
        GLES20.glUniform1f(snPortraitLoc, if (h > w) 1f else 0f)
        GLES20.glUniform1f(snGlowLoc, snap.config.glowBlur.coerceIn(0f, 1f))
        GLES20.glUniform2f(snResLoc, wf, hf)
        if (b0 != null) {
            GLES20.glUniform4f(snPrimaryBoundsLoc, b0.left / wf, b0.top / hf, b0.right / wf, b0.bottom / hf)
        }
        if (b1 != null) {
            GLES20.glUniform4f(snSecondaryBoundsLoc, b1.left / wf, b1.top / hf, b1.right / wf, b1.bottom / hf)
        }
        GlUtils.drawTexturedQuad(quadVboId, snPosLoc, quadVaoId)

        // 3. Draw live channel + dB numeric readout from tiny 320x96 atlas quad (zero full-screen upload stall)
        val leftTxt = "L  ${formatDbReadout(stereoRms.leftDb)}"
        val rightTxt = "R  ${formatDbReadout(stereoRms.rightDb)}"
        val styleChanged = cachedReadoutStyle != style
        val textChanged = leftTxt != cachedLeftDbText || rightTxt != cachedRightDbText
        if (styleChanged || (textChanged && nowNs - lastReadoutUploadNs >= READOUT_THROTTLE_NS)) {
            val bmp = readoutBitmap
            val cvs = readoutCanvas
            if (bmp != null && !bmp.isRecycled && cvs != null && stereoReadoutTexId != 0) {
                cvs.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                readoutPaint.color = if (style == VisualizerStyle.GOLD_WATTS_VU) {
                    android.graphics.Color.rgb(34, 22, 6)
                } else {
                    android.graphics.Color.argb(235, 71, 216, 236)
                }
                cvs.drawText(leftTxt, 8f, 34f, readoutPaint)
                cvs.drawText(rightTxt, 8f, 82f, readoutPaint)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stereoReadoutTexId)
                GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            }
            cachedLeftDbText = leftTxt
            cachedRightDbText = rightTxt
            cachedReadoutStyle = style
            lastReadoutUploadNs = nowNs
        }

        if (stereoReadoutProgramId != 0 && stereoReadoutTexId != 0) {
            GLES20.glUseProgram(stereoReadoutProgramId)
            GLES20.glUniformMatrix4fv(srMvpLoc, 1, false, mvpMatrix, 0)
            GLES20.glUniform1f(srZOffLoc, if (stereo3d) 0.008f else 0f)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stereoReadoutTexId)
            GLES20.glUniform1i(srTexLoc, 0)

            fun drawSlotReadoutQuad(bounds: androidx.compose.ui.geometry.Rect, vTop: Float, vBottom: Float) {
                val quadW = bounds.width * 0.44f
                val quadH = bounds.height * 0.115f
                val leftPx = bounds.left + bounds.width * 0.035f
                val rightPx = leftPx + quadW
                val bottomPx = bounds.bottom - bounds.height * 0.045f
                val topPx = bottomPx - quadH

                val leftNdc = (leftPx / wf) * 2f - 1f
                val rightNdc = (rightPx / wf) * 2f - 1f
                val topNdc = 1f - (topPx / hf) * 2f
                val bottomNdc = 1f - (bottomPx / hf) * 2f

                GLES20.glUniform4f(srQuadNdcLoc, leftNdc, bottomNdc, rightNdc, topNdc)
                GLES20.glUniform4f(srUvRectLoc, 0f, vTop, 1f, vBottom)
                GlUtils.drawTexturedQuad(quadVboId, srPosLoc, quadVaoId)
            }

            b0?.let { drawSlotReadoutQuad(it, 0f, 0.5f) }
            b1?.let { drawSlotReadoutQuad(it, 0.5f, 1.0f) }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }
    }

    private fun cleanupSharedResources() {
        bloomPipeline.releaseAll()
        if (quadVaoId != 0) {
            GlUtils.deleteVao(quadVaoId)
            quadVaoId = 0
        }
        if (quadVboId != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(quadVboId), 0)
            quadVboId = 0
        }
        val texs = intArrayOf(albumTextureId, audioTextureId, stereoDialTexId, stereoOverlayTexId, stereoReadoutTexId)
            .filter { it != 0 }
            .toIntArray()
        if (texs.isNotEmpty()) {
            GLES20.glDeleteTextures(texs.size, texs, 0)
        }
        albumTextureId = 0
        audioTextureId = 0
        stereoDialTexId = 0
        stereoOverlayTexId = 0
        stereoReadoutTexId = 0
        cachedOverlayStyle = null
        cachedDialStyle = null
        cachedDialArtVisBucket = -1

        readoutBitmap?.recycle()
        readoutBitmap = null
        readoutCanvas = null

        intArrayOf(blitProgramId, stageProgramId, stereoDialProgramId, stereoNeedleProgramId, stereoReadoutProgramId)
            .filter { it != 0 }
            .forEach { GLES20.glDeleteProgram(it) }
        blitProgramId = 0
        stageProgramId = 0
        stereoDialProgramId = 0
        stereoNeedleProgramId = 0
        stereoReadoutProgramId = 0
    }

    private companion object {
        const val READOUT_ATLAS_W = 320
        const val READOUT_ATLAS_H = 96
        const val READOUT_THROTTLE_NS = 75_000_000L
    }
}
