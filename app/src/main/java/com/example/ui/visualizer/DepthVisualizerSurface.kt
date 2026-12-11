package com.example.ui.visualizer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.AudioAnalysisFrame
import com.example.model.DepthMaterial
import com.example.model.RefillAudioDriver
import com.example.model.VisualizerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

internal data class DepthRenderState(
    val targetFps: Int = 60,
    val bgRed: Float = 0.03f,
    val bgGreen: Float = 0.04f,
    val bgBlue: Float = 0.07f,
    val primaryRed: Float = 0f,
    val primaryGreen: Float = 0.90f,
    val primaryBlue: Float = 1.0f,
    val secondaryRed: Float = 0.49f,
    val secondaryGreen: Float = 0.30f,
    val secondaryBlue: Float = 1.0f,
    val intensity: Float = 1.0f,
    val animationSpeed: Float = 1.0f,
    val depthStrength: Float = 1.0f,
    val depthTiltSensitivity: Float = 1.0f,
    val depthMovementAmount: Float = 1.0f,
    val depthMovementSpeed: Float = 1.0f,
    val depthMaterial: DepthMaterial = DepthMaterial.SAND,
    val depthMaterialOpacity: Float = 0.78f,
    val smokeDensity: Float = 0.72f,
    val sandAmount: Float = 1.0f,
    val sandWeight: Float = 1.0f,
    val sandThickness: Float = 1.0f,
    val sandRefillSpeed: Float = 1.0f,
    val sandRefillAudioDriver: RefillAudioDriver = RefillAudioDriver.NONE,
    val brightness: Float = 1.0f,
    val transparency: Float = 0.95f,
    val bass: Float = 0f,
    val kick: Float = 0f,
    val snare: Float = 0f,
    val hat: Float = 0f,
    val kickCount: Int = 0,
    val snareCount: Int = 0,
    val hatCount: Int = 0
)

@Composable
fun DepthVisualizerSurface(
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    albumBitmap: Bitmap?,
    albumColors: Pair<Color?, Color?>,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
    onGlStartupFailed: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentFrameProvider by rememberUpdatedState(frameProvider)
    val currentGlFailed by rememberUpdatedState(onGlStartupFailed)
    val controller = remember { DepthSurfaceController() }
    val sensorTracker = remember(context) { DepthGravitySensorTracker(context) }

    val bgColor = if (config.useOledBlackBg) Color.Black else Color(config.backgroundHex)
    val palette = resolveVisualizerPalette(config, albumColors.first, albumColors.second)
    val sandCfg = config.sandPhysics

    sensorTracker.tiltSensitivity = config.depthTiltSensitivity.coerceIn(0.2f, 2.5f)
    controller.updateState(
        DepthRenderState(
            targetFps = config.targetFps.coerceIn(30, 90),
            bgRed = bgColor.red,
            bgGreen = bgColor.green,
            bgBlue = bgColor.blue,
            primaryRed = palette.primary.red,
            primaryGreen = palette.primary.green,
            primaryBlue = palette.primary.blue,
            secondaryRed = palette.secondary.red,
            secondaryGreen = palette.secondary.green,
            secondaryBlue = palette.secondary.blue,
            intensity = config.intensity,
            animationSpeed = config.animationSpeed,
            depthStrength = config.depthStrength.coerceIn(0.0f, 2.0f),
            depthTiltSensitivity = config.depthTiltSensitivity.coerceIn(0.2f, 2.5f),
            depthMovementAmount = config.depthMovementAmount.coerceIn(0.0f, 2.0f),
            depthMovementSpeed = config.depthMovementSpeed.coerceIn(0.2f, 2.5f),
            depthMaterial = config.depthMaterial,
            depthMaterialOpacity = config.depthMaterialOpacity.coerceIn(0.0f, 1.0f),
            smokeDensity = config.smokeDensity.coerceIn(0.0f, 1.5f),
            sandAmount = sandCfg.amount.coerceIn(0.1f, 1.5f),
            sandWeight = sandCfg.weight.coerceIn(0.2f, 2.5f),
            sandThickness = sandCfg.thickness.coerceIn(0.2f, 2.0f),
            sandRefillSpeed = sandCfg.refillSpeed.coerceIn(0.0f, 2.5f),
            sandRefillAudioDriver = sandCfg.refillAudioDriver,
            brightness = config.brightness.coerceIn(0.2f, 1.0f),
            transparency = config.transparency.coerceIn(0.2f, 1.0f)
        )
    )
    controller.frameProvider = { currentFrameProvider() }
    controller.gravityProvider = {
        sensorTracker.syncRecalibrateNonce(DepthTiltController.recalibrateNonce)
        sensorTracker.latestGravity
    }
    controller.onGlFailed = { msg -> currentGlFailed?.invoke(msg) }
    controller.setExternalPaused(paused)

    // Build sharp bottom album-art textured mesh asynchronously whenever artwork or fallback colors change
    LaunchedEffect(
        albumBitmap,
        palette.primary.red,
        palette.primary.green,
        palette.primary.blue,
        palette.secondary.red,
        palette.secondary.green,
        palette.secondary.blue
    ) {
        val primaryArr = floatArrayOf(palette.primary.red, palette.primary.green, palette.primary.blue)
        val secondaryArr = floatArrayOf(palette.secondary.red, palette.secondary.green, palette.secondary.blue)
        val mesh = withContext(Dispatchers.Default) {
            DepthFieldProcessor.buildImageMesh(
                albumBitmap = albumBitmap,
                primaryRgb = primaryArr,
                secondaryRgb = secondaryArr,
                gridSide = DepthFieldProcessor.IMAGE_MESH_SIDE
            )
        }
        controller.updateImageMesh(mesh)
    }

    LaunchedEffect(config.targetFps, config.styleIndex) {
        controller.setActive(true)
    }

    DisposableEffect(lifecycleOwner, sensorTracker) {
        DepthTiltController.resetDragTilt()
        val started = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        controller.setLifecycleActive(started)
        if (started) {
            sensorTracker.start(resetBaseline = true)
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START,
                Lifecycle.Event.ON_RESUME -> {
                    controller.setLifecycleActive(true)
                    sensorTracker.start(resetBaseline = false)
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    controller.setLifecycleActive(false)
                    sensorTracker.stop()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            sensorTracker.stop()
            controller.setActive(false)
            controller.shutdown()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("depth_visualizer_surface")
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                DepthTextureView(ctx) { visible ->
                    controller.setViewVisible(visible)
                    if (visible) sensorTracker.start(resetBaseline = false) else sensorTracker.stop()
                }.apply {
                    isOpaque = true
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            st: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            controller.attachSurface(st, width, height)
                            val vis = visibility == View.VISIBLE && windowVisibility == View.VISIBLE
                            controller.setViewVisible(vis)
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

private class DepthTextureView(
    context: Context,
    private val onVisibilityChangedCallback: (Boolean) -> Unit
) : TextureView(context) {
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        onVisibilityChangedCallback(visibility == View.VISIBLE && windowVisibility == View.VISIBLE)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        onVisibilityChangedCallback(visibility == View.VISIBLE && this.visibility == View.VISIBLE)
    }
}

private class DepthSurfaceController {
    @Volatile
    var renderState = DepthRenderState()

    @Volatile
    var frameProvider: () -> AudioAnalysisFrame = { AudioAnalysisFrame() }

    @Volatile
    var gravityProvider: () -> CalibratedGravity = { CalibratedGravity() }

    @Volatile
    var onGlFailed: (String) -> Unit = {}

    @Volatile
    private var latestImageMesh: DepthImageMesh? = null

    @Volatile
    private var meshVersion: Long = 0L

    private var lifecycleActive = true
    private var viewVisible = true
    private var active = true
    private var externalPaused = false
    private var renderThread: DepthGlRenderThread? = null

    @Synchronized
    fun updateState(state: DepthRenderState) {
        renderState = state
        renderThread?.notifyStateChanged()
    }

    @Synchronized
    fun updateImageMesh(mesh: DepthImageMesh) {
        latestImageMesh = mesh
        meshVersion++
        renderThread?.submitImageMesh(mesh, meshVersion)
    }

    @Synchronized
    fun attachSurface(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        detachSurface()
        val thread = DepthGlRenderThread(
            surfaceTexture = surfaceTexture,
            surfaceWidth = width,
            surfaceHeight = height,
            stateProvider = {
                val base = renderState
                val f = frameProvider()
                base.copy(
                    bass = f.bass,
                    kick = f.kick,
                    snare = f.snare,
                    hat = f.hat,
                    kickCount = f.kickCount,
                    snareCount = f.snareCount,
                    hatCount = f.hatCount
                )
            },
            gravityProvider = { gravityProvider() },
            onGlFailed = onGlFailed
        )
        latestImageMesh?.let { thread.submitImageMesh(it, meshVersion) }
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
    fun setLifecycleActive(isActive: Boolean) {
        lifecycleActive = isActive
        renderThread?.setPaused(!shouldRenderLocked())
    }

    @Synchronized
    fun setViewVisible(visible: Boolean) {
        viewVisible = visible
        renderThread?.setPaused(!shouldRenderLocked())
    }

    @Synchronized
    fun setActive(isActive: Boolean) {
        active = isActive
        renderThread?.setPaused(!shouldRenderLocked())
    }

    @Synchronized
    fun setExternalPaused(isPaused: Boolean) {
        externalPaused = isPaused
        renderThread?.setPaused(!shouldRenderLocked())
    }

    @Synchronized
    fun shutdown() {
        detachSurface()
    }

    private fun shouldRenderLocked(): Boolean = lifecycleActive && viewVisible && active && !externalPaused
}

private class DepthGlRenderThread(
    private val surfaceTexture: SurfaceTexture,
    private var surfaceWidth: Int,
    private var surfaceHeight: Int,
    private val stateProvider: () -> DepthRenderState,
    private val gravityProvider: () -> CalibratedGravity,
    private val onGlFailed: (String) -> Unit
) : Thread("DepthGlRenderThread") {

    private val pauseLock = ReentrantLock()
    private val pauseCondition = pauseLock.newCondition()

    @Volatile
    private var running = true

    @Volatile
    private var paused = false

    @Volatile
    private var sizeDirty = true

    @Volatile
    private var pendingImageMesh: DepthImageMesh? = null

    @Volatile
    private var pendingMeshVersion: Long = -1L

    private var uploadedMeshVersion: Long = -1L

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    // Separate GL programs for bottom image mesh and top materials
    private var imageProgramId = 0
    private var sandShadowProgramId = 0
    private var sandProgramId = 0
    private var waterProgramId = 0
    private var fireProgramId = 0
    private var sparkProgramId = 0
    private var smokeProgramId = 0

    // Separate VBOs / IBOs / texture handles
    private var imageVboId = 0
    private var imageIboId = 0
    private var imageIndexCount = 0
    private var imageTextureId = 0

    private var sandVboId = 0
    private var cpuSandRenderCount = 0
    private var latestCpuSnapshotVersion = -1L

    private val sandGpuSimulator = DepthSandGpuSimulator()
    private var sandCpuWorker: DepthSandCpuWorker? = null
    private var usingGpuSand = false
    private val sandPhysicsStepper = FixedTimestepStepper(FixedTimestepStepper.DEFAULT_FIXED_DT, maxSubStepsPerTick = 3)
    private var pendingKickForSand = 0f
    private var pendingSnareForSand = 0f
    private var lastResetSandNonce = DepthTiltController.resetSandNonce
    private var currentSandHeights: FloatArray? = null
    private var currentSandCavities: FloatArray? = null
    private var currentFieldSide: Int = DepthFieldProcessor.IMAGE_MESH_SIDE

    private var waterVboId = 0
    private var waterIboId = 0
    private var waterIndexCount = 0

    private var quadVboId = 0
    private var sparkVboId = 0

    private var viewportAspect = 1f
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    // Top-material-only drum & tilt evaporation/fall-off physics (never touches bottom image!)
    private var prevKickCount = -1
    private var prevSnareCount = -1
    private var prevHatCount = -1
    private var sandShake = 0f
    private var kickRingRadius = 0f
    private var kickRingEnv = 0f
    private var snareRingRadius = 0f
    private var snareRingEnv = 0f
    private var snarePhase = 0f
    private var hatFlashEnv = 0f
    private var fireRedShift = 0f
    private var fireBlueShift = 0f
    private var smokeBillow = 0f
    private var smokeSwirl = 0f
    private var smokeHatWisp = 0f

    // Material gravity slide / fall-off / evaporate response to tilting
    private var sandSlideX = 0f
    private var sandSlideY = 0f
    private var sandFallEvaporate = 0f
    private var waterGravityX = 0f
    private var waterGravityY = 0f
    private var fireTiltLeanX = 0f
    private var fireEvaporate = 0f
    private var smokeDriftX = 0f
    private var smokeDriftY = 0f
    private var smokeThinning = 0f
    private var stillMaterialTimerSec = 0f

    private val sparkSystem = FireSparkSystem(maxSparks = 180)
    private val adaptiveQuality = DepthAdaptiveQuality()

    // Cached uniform & attribute locations
    private var imgMvpLoc = -1
    private var imgDepthLoc = -1
    private var imgScaleLoc = -1
    private var imgTexLoc = -1
    private var imgBrightLoc = -1
    private var imgAttrPos = -1
    private var imgAttrUv = -1
    private var imgAttrDepth = -1

    private var sndShMvpLoc = -1
    private var sndShScaleLoc = -1
    private var sndShPtScaleLoc = -1
    private var sndShOpacityLoc = -1
    private var sndShAttrPosRadius = -1
    private var sndShAttrVelGlow = -1
    private var sndShAttrMeta = -1

    private var sndMvpLoc = -1
    private var sndScaleLoc = -1
    private var sndPtScaleLoc = -1
    private var sndHatLoc = -1
    private var sndOpacityLoc = -1
    private var sndPhaseLoc = -1
    private var sndIntensityLoc = -1
    private var sndPrimaryLoc = -1
    private var sndAttrPosRadius = -1
    private var sndAttrVelGlow = -1
    private var sndAttrMeta = -1

    private var watMvpLoc = -1
    private var watDepthLoc = -1
    private var watScaleLoc = -1
    private var watPhaseLoc = -1
    private var watIntensityLoc = -1
    private var watKickLoc = -1
    private var watSnareLoc = -1
    private var watKickRingLoc = -1
    private var watSnarePhaseLoc = -1
    private var watTiltGravLoc = -1
    private var watOpacityLoc = -1
    private var watHatLoc = -1
    private var watPrimaryLoc = -1
    private var watSecondaryLoc = -1
    private var watAttrPos = -1
    private var watAttrDepth = -1
    private var watAttrSeed = -1

    private var frMvpLoc = -1
    private var frLayerZLoc = -1
    private var frQuadExtentLoc = -1
    private var frPhaseLoc = -1
    private var frLayerNormLoc = -1
    private var frOpacityLoc = -1
    private var frIntensityLoc = -1
    private var frKickLoc = -1
    private var frRedLoc = -1
    private var frBlueLoc = -1
    private var frLeanLoc = -1
    private var frEvapLoc = -1
    private var frAttrQuadPos = -1

    private var spMvpLoc = -1
    private var spPointScaleLoc = -1
    private var spAlphaLoc = -1
    private var spAttrPos = -1
    private var spAttrLife = -1
    private var spAttrSize = -1

    private var smMvpLoc = -1
    private var smLayerZLoc = -1
    private var smQuadExtentLoc = -1
    private var smPhaseLoc = -1
    private var smLayerNormLoc = -1
    private var smLayerSpeedLoc = -1
    private var smDensityLoc = -1
    private var smThinningLoc = -1
    private var smDriftLoc = -1
    private var smBillowLoc = -1
    private var smSwirlLoc = -1
    private var smWispLoc = -1
    private var smPrimaryLoc = -1
    private var smSecondaryLoc = -1
    private var smAlphaLoc = -1
    private var smAttrQuadPos = -1

    fun onResize(width: Int, height: Int) {
        pauseLock.withLock {
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            sizeDirty = true
            pauseCondition.signalAll()
        }
    }

    fun submitImageMesh(mesh: DepthImageMesh, version: Long) {
        pauseLock.withLock {
            pendingImageMesh = mesh
            pendingMeshVersion = version
            pauseCondition.signalAll()
        }
    }

    fun setPaused(pause: Boolean) {
        pauseLock.withLock {
            paused = pause
            pauseCondition.signalAll()
        }
        sandCpuWorker?.setPaused(pause)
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
        if (!initEgl()) {
            onGlFailed("OpenGL ES 2.0 context initialization failed.")
            cleanupEgl()
            return
        }
        initGlScene()
        DepthTiltController.resetSimulation(initialStillSeconds = 0f)

        var phaseRad = 0f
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

                val state = stateProvider()
                phaseRad += dtSec * state.animationSpeed * 1.15f

                if (sizeDirty) {
                    val w = surfaceWidth.coerceAtLeast(1)
                    val h = surfaceHeight.coerceAtLeast(1)
                    GLES20.glViewport(0, 0, w, h)
                    viewportAspect = w.toFloat() / h.toFloat()
                    Matrix.perspectiveM(projMatrix, 0, 44f, viewportAspect, 0.1f, 32f)
                    sizeDirty = false
                }

                val meshCandidate = pendingImageMesh
                val meshVer = pendingMeshVersion
                if (meshCandidate != null && meshVer != uploadedMeshVersion) {
                    uploadImageMesh(meshCandidate)
                    uploadedMeshVersion = meshVer
                }

                drawFrame(state, phaseRad, dtSec)
                EGL14.eglSwapBuffers(eglDisplay, eglSurface)

                val postSwapNs = System.nanoTime()
                val targetFps = state.targetFps.coerceIn(30, 90)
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
            cleanupGlScene()
            cleanupEgl()
        }
    }

    private fun uploadImageMesh(mesh: DepthImageMesh) {
        if (imageVboId == 0 || imageIboId == 0) {
            val bufs = IntArray(2)
            GLES20.glGenBuffers(2, bufs, 0)
            imageVboId = bufs[0]
            imageIboId = bufs[1]
        }
        imageIndexCount = mesh.indexCount

        mesh.vertexBuffer.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, imageVboId)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            mesh.vertexCount * mesh.floatsPerVertex * 4,
            mesh.vertexBuffer,
            GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        mesh.indexBuffer.position(0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, imageIboId)
        GLES20.glBufferData(
            GLES20.GL_ELEMENT_ARRAY_BUFFER,
            mesh.indexCount * 2,
            mesh.indexBuffer,
            GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)

        if (imageTextureId == 0) {
            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            imageTextureId = tex[0]
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, imageTextureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        if (!mesh.textureBitmap.isRecycled) {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, mesh.textureBitmap, 0)
            if (mesh.ownsTextureBitmap) {
                mesh.textureBitmap.recycle()
            }
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

        currentSandHeights = mesh.sandHeight
        currentSandCavities = mesh.sandCavity
        currentFieldSide = mesh.side
        if (usingGpuSand) {
            sandGpuSimulator.uploadHeightField(mesh.sandHeight, mesh.sandCavity, mesh.side)
        } else {
            sandCpuWorker?.submitHeightField(
                DepthHeightField(mesh.side, mesh.sandHeight, mesh.sandCavity),
                pendingMeshVersion.coerceAtLeast(1L)
            )
        }
    }

    private fun initEgl(): Boolean {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false

        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

        val configAttribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) ||
            numConfigs[0] <= 0 || configs[0] == null
        ) {
            return false
        }
        val eglConfig = configs[0]!!

        // Try OpenGL ES 3.0+ context first so ES 3.1 compute physics can run when supported;
        // fall back cleanly to ES 2.0 on older GPUs.
        val es3Attribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL14.EGL_NONE
        )
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, es3Attribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) {
            val es2Attribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE
            )
            eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, es2Attribs, 0)
        }
        if (eglContext == EGL14.EGL_NO_CONTEXT) return false

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surfaceTexture, surfaceAttribs, 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) return false

        return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
    }

    private fun initGlScene() {
        viewportAspect = (surfaceWidth.coerceAtLeast(1).toFloat() / surfaceHeight.coerceAtLeast(1).toFloat())
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        imageProgramId = createProgram(
            DepthMaterialShaders.IMAGE_VERTEX_SHADER,
            DepthMaterialShaders.IMAGE_FRAGMENT_SHADER
        )
        if (imageProgramId != 0) {
            imgMvpLoc = GLES20.glGetUniformLocation(imageProgramId, "uMvp")
            imgDepthLoc = GLES20.glGetUniformLocation(imageProgramId, "uDepthStrength")
            imgScaleLoc = GLES20.glGetUniformLocation(imageProgramId, "uPlaneScale")
            imgTexLoc = GLES20.glGetUniformLocation(imageProgramId, "uTexture")
            imgBrightLoc = GLES20.glGetUniformLocation(imageProgramId, "uBrightness")
            imgAttrPos = GLES20.glGetAttribLocation(imageProgramId, "aGridPos")
            imgAttrUv = GLES20.glGetAttribLocation(imageProgramId, "aTexCoord")
            imgAttrDepth = GLES20.glGetAttribLocation(imageProgramId, "aDepth")
        }

        sandShadowProgramId = createProgram(
            DepthMaterialShaders.SAND_SHADOW_VERTEX_SHADER,
            DepthMaterialShaders.SAND_SHADOW_FRAGMENT_SHADER
        )
        if (sandShadowProgramId != 0) {
            sndShMvpLoc = GLES20.glGetUniformLocation(sandShadowProgramId, "uMvp")
            sndShScaleLoc = GLES20.glGetUniformLocation(sandShadowProgramId, "uPlaneScale")
            sndShPtScaleLoc = GLES20.glGetUniformLocation(sandShadowProgramId, "uPointScale")
            sndShOpacityLoc = GLES20.glGetUniformLocation(sandShadowProgramId, "uOpacity")
            sndShAttrPosRadius = GLES20.glGetAttribLocation(sandShadowProgramId, "aPosRadius")
            sndShAttrVelGlow = GLES20.glGetAttribLocation(sandShadowProgramId, "aVelGlow")
            sndShAttrMeta = GLES20.glGetAttribLocation(sandShadowProgramId, "aMeta")
        }

        sandProgramId = createProgram(
            DepthMaterialShaders.SAND_VERTEX_SHADER,
            DepthMaterialShaders.SAND_FRAGMENT_SHADER
        )
        if (sandProgramId != 0) {
            sndMvpLoc = GLES20.glGetUniformLocation(sandProgramId, "uMvp")
            sndScaleLoc = GLES20.glGetUniformLocation(sandProgramId, "uPlaneScale")
            sndPtScaleLoc = GLES20.glGetUniformLocation(sandProgramId, "uPointScale")
            sndHatLoc = GLES20.glGetUniformLocation(sandProgramId, "uHat")
            sndOpacityLoc = GLES20.glGetUniformLocation(sandProgramId, "uOpacity")
            sndPhaseLoc = GLES20.glGetUniformLocation(sandProgramId, "uPhase")
            sndIntensityLoc = GLES20.glGetUniformLocation(sandProgramId, "uIntensity")
            sndPrimaryLoc = GLES20.glGetUniformLocation(sandProgramId, "uPrimary")
            sndAttrPosRadius = GLES20.glGetAttribLocation(sandProgramId, "aPosRadius")
            sndAttrVelGlow = GLES20.glGetAttribLocation(sandProgramId, "aVelGlow")
            sndAttrMeta = GLES20.glGetAttribLocation(sandProgramId, "aMeta")
        }

        waterProgramId = createProgram(
            DepthMaterialShaders.WATER_VERTEX_SHADER,
            DepthMaterialShaders.WATER_FRAGMENT_SHADER
        )
        if (waterProgramId != 0) {
            watMvpLoc = GLES20.glGetUniformLocation(waterProgramId, "uMvp")
            watDepthLoc = GLES20.glGetUniformLocation(waterProgramId, "uDepthStrength")
            watScaleLoc = GLES20.glGetUniformLocation(waterProgramId, "uPlaneScale")
            watPhaseLoc = GLES20.glGetUniformLocation(waterProgramId, "uPhase")
            watIntensityLoc = GLES20.glGetUniformLocation(waterProgramId, "uIntensity")
            watKickLoc = GLES20.glGetUniformLocation(waterProgramId, "uKick")
            watSnareLoc = GLES20.glGetUniformLocation(waterProgramId, "uSnare")
            watKickRingLoc = GLES20.glGetUniformLocation(waterProgramId, "uKickRingRadius")
            watSnarePhaseLoc = GLES20.glGetUniformLocation(waterProgramId, "uSnarePhase")
            watTiltGravLoc = GLES20.glGetUniformLocation(waterProgramId, "uTiltGravity")
            watOpacityLoc = GLES20.glGetUniformLocation(waterProgramId, "uOpacity")
            watHatLoc = GLES20.glGetUniformLocation(waterProgramId, "uHat")
            watPrimaryLoc = GLES20.glGetUniformLocation(waterProgramId, "uPrimary")
            watSecondaryLoc = GLES20.glGetUniformLocation(waterProgramId, "uSecondary")
            watAttrPos = GLES20.glGetAttribLocation(waterProgramId, "aGridPos")
            watAttrDepth = GLES20.glGetAttribLocation(waterProgramId, "aBaseDepth")
            watAttrSeed = GLES20.glGetAttribLocation(waterProgramId, "aSeed")
        }

        fireProgramId = createProgram(
            DepthMaterialShaders.FIRE_LAYER_VERTEX_SHADER,
            DepthMaterialShaders.FIRE_LAYER_FRAGMENT_SHADER
        )
        if (fireProgramId != 0) {
            frMvpLoc = GLES20.glGetUniformLocation(fireProgramId, "uMvp")
            frLayerZLoc = GLES20.glGetUniformLocation(fireProgramId, "uLayerZ")
            frQuadExtentLoc = GLES20.glGetUniformLocation(fireProgramId, "uQuadExtent")
            frPhaseLoc = GLES20.glGetUniformLocation(fireProgramId, "uPhase")
            frLayerNormLoc = GLES20.glGetUniformLocation(fireProgramId, "uLayerNorm")
            frOpacityLoc = GLES20.glGetUniformLocation(fireProgramId, "uOpacity")
            frIntensityLoc = GLES20.glGetUniformLocation(fireProgramId, "uIntensity")
            frKickLoc = GLES20.glGetUniformLocation(fireProgramId, "uKick")
            frRedLoc = GLES20.glGetUniformLocation(fireProgramId, "uFireRedShift")
            frBlueLoc = GLES20.glGetUniformLocation(fireProgramId, "uFireBlueShift")
            frLeanLoc = GLES20.glGetUniformLocation(fireProgramId, "uTiltLeanX")
            frEvapLoc = GLES20.glGetUniformLocation(fireProgramId, "uEvaporate")
            frAttrQuadPos = GLES20.glGetAttribLocation(fireProgramId, "aQuadPos")
        }

        sparkProgramId = createProgram(
            DepthMaterialShaders.SPARK_VERTEX_SHADER,
            DepthMaterialShaders.SPARK_FRAGMENT_SHADER
        )
        if (sparkProgramId != 0) {
            spMvpLoc = GLES20.glGetUniformLocation(sparkProgramId, "uMvp")
            spPointScaleLoc = GLES20.glGetUniformLocation(sparkProgramId, "uPointSizeScale")
            spAlphaLoc = GLES20.glGetUniformLocation(sparkProgramId, "uAlpha")
            spAttrPos = GLES20.glGetAttribLocation(sparkProgramId, "aSparkPos")
            spAttrLife = GLES20.glGetAttribLocation(sparkProgramId, "aSparkLife")
            spAttrSize = GLES20.glGetAttribLocation(sparkProgramId, "aSparkSize")
        }

        smokeProgramId = createProgram(
            DepthMaterialShaders.SMOKE_LAYER_VERTEX_SHADER,
            DepthMaterialShaders.SMOKE_LAYER_FRAGMENT_SHADER
        )
        if (smokeProgramId != 0) {
            smMvpLoc = GLES20.glGetUniformLocation(smokeProgramId, "uMvp")
            smLayerZLoc = GLES20.glGetUniformLocation(smokeProgramId, "uLayerZ")
            smQuadExtentLoc = GLES20.glGetUniformLocation(smokeProgramId, "uQuadExtent")
            smPhaseLoc = GLES20.glGetUniformLocation(smokeProgramId, "uPhase")
            smLayerNormLoc = GLES20.glGetUniformLocation(smokeProgramId, "uLayerNorm")
            smLayerSpeedLoc = GLES20.glGetUniformLocation(smokeProgramId, "uLayerSpeed")
            smDensityLoc = GLES20.glGetUniformLocation(smokeProgramId, "uSmokeDensity")
            smThinningLoc = GLES20.glGetUniformLocation(smokeProgramId, "uSmokeThinning")
            smDriftLoc = GLES20.glGetUniformLocation(smokeProgramId, "uSmokeDrift")
            smBillowLoc = GLES20.glGetUniformLocation(smokeProgramId, "uKickBillow")
            smSwirlLoc = GLES20.glGetUniformLocation(smokeProgramId, "uSnareSwirl")
            smWispLoc = GLES20.glGetUniformLocation(smokeProgramId, "uHatWisp")
            smPrimaryLoc = GLES20.glGetUniformLocation(smokeProgramId, "uPrimary")
            smSecondaryLoc = GLES20.glGetUniformLocation(smokeProgramId, "uSecondary")
            smAlphaLoc = GLES20.glGetUniformLocation(smokeProgramId, "uAlpha")
            smAttrQuadPos = GLES20.glGetAttribLocation(smokeProgramId, "aQuadPos")
        }

        // Upload independent top-layer geometry (Water mesh, Fire/Smoke quads, Spark VBO)
        val bufs = IntArray(4)
        GLES20.glGenBuffers(4, bufs, 0)
        waterVboId = bufs[0]
        waterIboId = bufs[1]
        quadVboId = bufs[2]
        sparkVboId = bufs[3]

        val waterMesh = DepthFieldProcessor.buildWaterSurfaceMesh()
        waterIndexCount = waterMesh.indexCount
        waterMesh.vertexBuffer.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, waterVboId)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            waterMesh.vertexCount * waterMesh.floatsPerVertex * 4,
            waterMesh.vertexBuffer,
            GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        waterMesh.indexBuffer.position(0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, waterIboId)
        GLES20.glBufferData(
            GLES20.GL_ELEMENT_ARRAY_BUFFER,
            waterMesh.indexCount * 2,
            waterMesh.indexBuffer,
            GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)

        val quadVerts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val quadBuf: FloatBuffer = ByteBuffer.allocateDirect(quadVerts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(quadVerts)
        quadBuf.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, quadVerts.size * 4, quadBuf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        // Upload initial sharp fallback gradient image mesh immediately
        val fallback = DepthFieldProcessor.buildImageMesh(
            albumBitmap = null,
            primaryRgb = floatArrayOf(0f, 0.90f, 1.0f),
            secondaryRgb = floatArrayOf(0.49f, 0.30f, 1.0f),
            gridSide = DepthFieldProcessor.IMAGE_MESH_SIDE
        )
        uploadImageMesh(fallback)

        currentSandHeights = fallback.sandHeight
        currentSandCavities = fallback.sandCavity
        currentFieldSide = fallback.side

        // Initialize dual-backend Sand PBD solver: ES 3.1+ GPU compute (20k grains) or background CPU thread fallback
        usingGpuSand = sandGpuSimulator.init(fallback.sandHeight, fallback.sandCavity, fallback.side)
        if (!usingGpuSand) {
            val sBuf = IntArray(1)
            GLES20.glGenBuffers(1, sBuf, 0)
            sandVboId = sBuf[0]
            sandCpuWorker = DepthSandCpuWorker(SandPbdSimulation.DEFAULT_CPU_GRAINS).apply {
                submitHeightField(DepthHeightField(fallback.side, fallback.sandHeight, fallback.sandCavity), 0L)
                setPaused(paused)
                start()
            }
        }
    }

    private fun updateTopMaterialSimulation(
        state: DepthRenderState,
        userTiltX: Float,
        userTiltY: Float,
        tiltVelX: Float,
        tiltVelY: Float,
        dtSec: Float
    ) {
        if (prevKickCount < 0) {
            prevKickCount = state.kickCount
            prevSnareCount = state.snareCount
            prevHatCount = state.hatCount
        }
        val kickHit = state.kickCount != prevKickCount
        val snareHit = state.snareCount != prevSnareCount
        val hatHit = state.hatCount != prevHatCount
        prevKickCount = state.kickCount
        prevSnareCount = state.snareCount
        prevHatCount = state.hatCount

        if (kickHit) {
            sandShake = 1f
            pendingKickForSand = maxOf(pendingKickForSand, 0.95f)
            kickRingRadius = 0f
            kickRingEnv = 1f
            fireRedShift = 1f
            smokeBillow = 1f
        }
        if (snareHit) {
            pendingSnareForSand = maxOf(pendingSnareForSand, 0.95f)
            snareRingRadius = 0f
            snareRingEnv = 1f
            fireBlueShift = 1f
            smokeSwirl = 1f
        }
        if (hatHit) {
            hatFlashEnv = 1f
            smokeHatWisp = 1f
            if (state.depthMaterial == DepthMaterial.FIRE) {
                sparkSystem.spawnBurst(
                    count = 18,
                    depthStrength = state.depthStrength,
                    intensity = state.intensity,
                    tiltLeanX = fireTiltLeanX
                )
            }
        }
        if (state.depthMaterial != DepthMaterial.FIRE) {
            sparkSystem.clear()
        }

        sandShake *= exp((-dtSec * 6.5f).toDouble()).toFloat()
        kickRingRadius = (kickRingRadius + dtSec * 1.45f).coerceAtMost(2.2f)
        kickRingEnv *= exp((-dtSec * 2.8f).toDouble()).toFloat()
        snareRingRadius = (snareRingRadius + dtSec * 1.65f).coerceAtMost(2.2f)
        snareRingEnv *= exp((-dtSec * 3.8f).toDouble()).toFloat()
        snarePhase += dtSec * (1.0f + state.snare * 1.8f)
        hatFlashEnv *= exp((-dtSec * 11.5f).toDouble()).toFloat()
        fireRedShift *= exp((-dtSec * 4.2f).toDouble()).toFloat()
        fireBlueShift *= exp((-dtSec * 4.0f).toDouble()).toFloat()
        smokeBillow *= exp((-dtSec * 3.1f).toDouble()).toFloat()
        smokeSwirl *= exp((-dtSec * 3.4f).toDouble()).toFloat()
        smokeHatWisp *= exp((-dtSec * 8.0f).toDouble()).toFloat()

        val tiltMag = sqrt(userTiltX * userTiltX + userTiltY * userTiltY)
        val tiltSpeed = sqrt(tiltVelX * tiltVelX + tiltVelY * tiltVelY)

        if (tiltSpeed > 0.08f || tiltMag > 0.14f) {
            if (tiltSpeed > 0.08f) stillMaterialTimerSec = 0f else stillMaterialTimerSec += dtSec
            val targetSlideX = (userTiltX * 0.92f).coerceIn(-0.85f, 0.85f)
            val targetSlideY = (-userTiltY * 0.92f).coerceIn(-0.85f, 0.85f)
            val follow = (dtSec * 3.6f).coerceAtMost(1f)
            sandSlideX += (targetSlideX - sandSlideX) * follow
            sandSlideY += (targetSlideY - sandSlideY) * follow
            waterGravityX += (userTiltX * 1.35f - waterGravityX) * follow
            waterGravityY += (-userTiltY * 1.35f - waterGravityY) * follow
            fireTiltLeanX += (userTiltX * 1.4f - fireTiltLeanX) * follow

            val targetFallEvap = (tiltMag * 1.15f + tiltSpeed * 0.22f).coerceIn(0f, 0.88f)
            sandFallEvaporate += (targetFallEvap - sandFallEvaporate) * (dtSec * 2.8f).coerceAtMost(1f)
            fireEvaporate += (targetFallEvap - fireEvaporate) * (dtSec * 3.0f).coerceAtMost(1f)
            if (tiltSpeed > 0.08f) {
                smokeDriftX += (userTiltX * 0.65f - smokeDriftX) * (dtSec * 4.5f).coerceAtMost(1f)
                smokeDriftY += (userTiltY * 0.65f - smokeDriftY) * (dtSec * 4.5f).coerceAtMost(1f)
                smokeThinning += (targetFallEvap - smokeThinning) * (dtSec * 3.4f).coerceAtMost(1f)
            } else if (stillMaterialTimerSec > 0.45f) {
                // When view is still again, smoke drifts slowly back over the image
                smokeThinning *= exp((-dtSec * 0.65f).toDouble()).toFloat()
                smokeDriftX *= exp((-dtSec * 0.50f).toDouble()).toFloat()
                smokeDriftY *= exp((-dtSec * 0.50f).toDouble()).toFloat()
            }
        } else {
            stillMaterialTimerSec += dtSec
            if (stillMaterialTimerSec > 0.35f) {
                val recover = exp((-dtSec * 0.95f).toDouble()).toFloat()
                sandSlideX *= recover
                sandSlideY *= recover
                sandFallEvaporate *= recover
                waterGravityX *= recover
                waterGravityY *= recover
                fireTiltLeanX *= recover
                fireEvaporate *= recover
                smokeThinning *= exp((-dtSec * 0.65f).toDouble()).toFloat()
                smokeDriftX *= exp((-dtSec * 0.50f).toDouble()).toFloat()
                smokeDriftY *= exp((-dtSec * 0.50f).toDouble()).toFloat()
            }
        }
    }

    private fun drawFrame(state: DepthRenderState, phase: Float, dtSec: Float) {
        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glClearColor(state.bgRed, state.bgGreen, state.bgBlue, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (imageProgramId == 0 || imageVboId == 0 || imageIndexCount <= 0 || imageTextureId == 0) return

        val calGravity = gravityProvider()
        val (totalYaw, totalPitch) = DepthTiltController.stepFrame(
            sensorX = calGravity.tiltX,
            sensorY = calGravity.tiltY,
            dtSec = dtSec,
            movementAmount = state.depthMovementAmount,
            movementSpeed = state.depthMovementSpeed
        )

        updateTopMaterialSimulation(
            state = state,
            userTiltX = DepthTiltController.userTiltX,
            userTiltY = DepthTiltController.userTiltY,
            tiltVelX = DepthTiltController.tiltVelocityX,
            tiltVelY = DepthTiltController.tiltVelocityY,
            dtSec = dtSec
        )

        val effDepth = state.depthStrength.coerceIn(0.0f, 2.0f)
        val camDist = 2.05f
        val planeScale = DepthFieldProcessor.computeSafePlaneScale(
            depthStrength = effDepth,
            movementAmount = state.depthMovementAmount,
            viewportAspect = viewportAspect,
            camDist = camDist
        )

        // Advance physics Sand solver when Sand material is active; keep CPU worker paused otherwise
        if (state.depthMaterial == DepthMaterial.SAND) {
            val rawGx = calGravity.gx + DepthTiltController.dragTiltX * 1.15f
            val rawGy = calGravity.gy + DepthTiltController.dragTiltY * 1.15f
            val rawGz = calGravity.gz
            val gLen = sqrt(rawGx * rawGx + rawGy * rawGy + rawGz * rawGz).coerceAtLeast(1e-4f)
            val gNormX = rawGx / gLen
            val gNormY = rawGy / gLen
            val gNormZ = (rawGz / gLen).coerceIn(-1f, -0.05f)

            val sandParams = SandPhysicsParams(
                depthStrength = effDepth,
                planeScale = planeScale,
                boundX = SandPbdSimulation.WALL_LIMIT,
                boundY = SandPbdSimulation.WALL_LIMIT,
                gravityX = gNormX,
                gravityY = gNormY,
                gravityZ = gNormZ,
                weight = state.sandWeight,
                thickness = state.sandThickness,
                amount = state.sandAmount,
                refillSpeed = 0f,
                intensity = state.intensity
            )

            val resetNonce = DepthTiltController.resetSandNonce
            if (resetNonce != lastResetSandNonce) {
                lastResetSandNonce = resetNonce
                pendingKickForSand = 0f
                pendingSnareForSand = 0f
                sandPhysicsStepper.reset()
                if (usingGpuSand) {
                    sandGpuSimulator.resetSand(
                        params = sandParams,
                        heights = currentSandHeights,
                        cavities = currentSandCavities,
                        fieldSide = currentFieldSide
                    )
                } else {
                    sandCpuWorker?.requestReset(resetNonce)
                }
            }

            if (usingGpuSand) {
                if (pendingSnareForSand > 0.01f) {
                    sandGpuSimulator.triggerSnareShockwave(pendingSnareForSand, state.intensity)
                    pendingSnareForSand = 0f
                }
                sandPhysicsStepper.advance(dtSec) { fixedDt ->
                    val kickNow = pendingKickForSand
                    pendingKickForSand = 0f
                    sandGpuSimulator.stepFixed(
                        dtSec = fixedDt,
                        params = sandParams,
                        kickStrength = kickNow
                    )
                }
            } else {
                sandCpuWorker?.let { worker ->
                    worker.setPaused(paused)
                    worker.updateParams(sandParams)
                    if (pendingKickForSand > 0.01f) {
                        worker.enqueueKick(pendingKickForSand)
                        pendingKickForSand = 0f
                    }
                    if (pendingSnareForSand > 0.01f) {
                        worker.enqueueSnare(pendingSnareForSand)
                        pendingSnareForSand = 0f
                    }
                    worker.readLatestSnapshot { buf, count, ver ->
                        if (ver != latestCpuSnapshotVersion && sandVboId != 0) {
                            latestCpuSnapshotVersion = ver
                            cpuSandRenderCount = count
                            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, sandVboId)
                            GLES20.glBufferData(
                                GLES20.GL_ARRAY_BUFFER,
                                count * SandPbdSimulation.BYTES_PER_GRAIN,
                                buf,
                                GLES20.GL_DYNAMIC_DRAW
                            )
                            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                        }
                    }
                }
            }
        } else {
            pendingKickForSand = 0f
            pendingSnareForSand = 0f
            sandPhysicsStepper.reset()
            sandCpuWorker?.setPaused(true)
        }

        val camYaw = totalYaw.coerceIn(-0.25f, 0.25f)
        val camPitch = totalPitch.coerceIn(-0.25f, 0.25f)
        val targetZ = 0.20f * effDepth
        val eyeX = sin(camYaw) * camDist
        val eyeY = sin(camPitch) * camDist * 0.65f
        val eyeZ = targetZ + cos(camYaw) * cos(camPitch) * camDist

        Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, 0f, 0f, targetZ, 0f, 1f, 0f)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        // =====================================================================
        // LAYER 1 (BOTTOM): SHARP ALBUM-ART DEPTH MESH
        // Zero reaction to materials or music/drums!
        // =====================================================================
        GLES20.glUseProgram(imageProgramId)
        GLES20.glUniformMatrix4fv(imgMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(imgDepthLoc, effDepth)
        GLES20.glUniform1f(imgScaleLoc, planeScale)
        GLES20.glUniform1f(imgBrightLoc, state.brightness)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, imageTextureId)
        GLES20.glUniform1i(imgTexLoc, 0)

        val imgStride = DepthFieldProcessor.IMAGE_FLOATS_PER_VERTEX * 4
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, imageVboId)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, imageIboId)
        GLES20.glEnableVertexAttribArray(imgAttrPos)
        GLES20.glVertexAttribPointer(imgAttrPos, 2, GLES20.GL_FLOAT, false, imgStride, 0)
        GLES20.glEnableVertexAttribArray(imgAttrUv)
        GLES20.glVertexAttribPointer(imgAttrUv, 2, GLES20.GL_FLOAT, false, imgStride, 2 * 4)
        GLES20.glEnableVertexAttribArray(imgAttrDepth)
        GLES20.glVertexAttribPointer(imgAttrDepth, 1, GLES20.GL_FLOAT, false, imgStride, 4 * 4)

        GLES20.glDrawElements(GLES20.GL_TRIANGLES, imageIndexCount, GLES20.GL_UNSIGNED_SHORT, 0)

        GLES20.glDisableVertexAttribArray(imgAttrPos)
        GLES20.glDisableVertexAttribArray(imgAttrUv)
        GLES20.glDisableVertexAttribArray(imgAttrDepth)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

        // =====================================================================
        // LAYER 2 (TOP): INDEPENDENT AUDIO & TILT REACTIVE MATERIAL LAYER
        // =====================================================================
        val materialOpacity = (state.depthMaterialOpacity * state.transparency).coerceIn(0f, 1f)
        if (state.depthMaterial == DepthMaterial.NONE || materialOpacity <= 0.01f) {
            return
        }

        val minDim = minOf(surfaceWidth, surfaceHeight).coerceAtLeast(200).toFloat()
        val effKick = maxOf(state.kick, kickRingEnv).coerceIn(0f, 1f)
        val effSnare = maxOf(state.snare, snareRingEnv).coerceIn(0f, 1f)
        val effHat = maxOf(state.hat, hatFlashEnv).coerceIn(0f, 1f)
        val effSandShake = maxOf(sandShake, state.kick).coerceIn(0f, 1f)

        GLES20.glDepthMask(false)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        when (state.depthMaterial) {
            DepthMaterial.SAND -> {
                val activeVbo = if (usingGpuSand) sandGpuSimulator.grainSsboId else sandVboId
                val amountRatio = (state.sandAmount / 1.15f).coerceIn(0.10f, 1.0f)
                val qualityRatio = adaptiveQuality.activeStrata / 4f
                val drawCount = if (usingGpuSand) {
                    (sandGpuSimulator.maxGrains * amountRatio * qualityRatio)
                        .toInt()
                        .coerceIn(512, sandGpuSimulator.maxGrains)
                } else {
                    (cpuSandRenderCount * amountRatio)
                        .toInt()
                        .coerceIn(0, cpuSandRenderCount)
                }
                if (activeVbo != 0 && drawCount > 0) {
                    val stride = SandPbdSimulation.BYTES_PER_GRAIN
                    val pointScale = (minDim * 0.88f).coerceAtLeast(180f)

                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, activeVbo)

                    // Pass 1: Soft shadows projected onto underlying image heightfield
                    if (sandShadowProgramId != 0) {
                        GLES20.glUseProgram(sandShadowProgramId)
                        GLES20.glUniformMatrix4fv(sndShMvpLoc, 1, false, mvpMatrix, 0)
                        GLES20.glUniform1f(sndShScaleLoc, planeScale)
                        GLES20.glUniform1f(sndShPtScaleLoc, pointScale)
                        GLES20.glUniform1f(sndShOpacityLoc, materialOpacity)

                        GLES20.glEnableVertexAttribArray(sndShAttrPosRadius)
                        GLES20.glVertexAttribPointer(sndShAttrPosRadius, 4, GLES20.GL_FLOAT, false, stride, 0)
                        GLES20.glEnableVertexAttribArray(sndShAttrVelGlow)
                        GLES20.glVertexAttribPointer(sndShAttrVelGlow, 4, GLES20.GL_FLOAT, false, stride, 16)
                        GLES20.glEnableVertexAttribArray(sndShAttrMeta)
                        GLES20.glVertexAttribPointer(sndShAttrMeta, 4, GLES20.GL_FLOAT, false, stride, 32)

                        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, drawCount)

                        GLES20.glDisableVertexAttribArray(sndShAttrPosRadius)
                        GLES20.glDisableVertexAttribArray(sndShAttrVelGlow)
                        GLES20.glDisableVertexAttribArray(sndShAttrMeta)
                    }

                    // Pass 2: Irregular faceted lit mineral grains
                    if (sandProgramId != 0) {
                        GLES20.glUseProgram(sandProgramId)
                        GLES20.glUniformMatrix4fv(sndMvpLoc, 1, false, mvpMatrix, 0)
                        GLES20.glUniform1f(sndScaleLoc, planeScale)
                        GLES20.glUniform1f(sndPtScaleLoc, pointScale)
                        GLES20.glUniform1f(sndHatLoc, effHat)
                        GLES20.glUniform1f(sndOpacityLoc, materialOpacity)
                        GLES20.glUniform1f(sndPhaseLoc, phase)
                        GLES20.glUniform1f(sndIntensityLoc, state.intensity)
                        GLES20.glUniform3f(sndPrimaryLoc, state.primaryRed, state.primaryGreen, state.primaryBlue)

                        GLES20.glEnableVertexAttribArray(sndAttrPosRadius)
                        GLES20.glVertexAttribPointer(sndAttrPosRadius, 4, GLES20.GL_FLOAT, false, stride, 0)
                        GLES20.glEnableVertexAttribArray(sndAttrVelGlow)
                        GLES20.glVertexAttribPointer(sndAttrVelGlow, 4, GLES20.GL_FLOAT, false, stride, 16)
                        GLES20.glEnableVertexAttribArray(sndAttrMeta)
                        GLES20.glVertexAttribPointer(sndAttrMeta, 4, GLES20.GL_FLOAT, false, stride, 32)

                        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, drawCount)

                        GLES20.glDisableVertexAttribArray(sndAttrPosRadius)
                        GLES20.glDisableVertexAttribArray(sndAttrVelGlow)
                        GLES20.glDisableVertexAttribArray(sndAttrMeta)
                    }

                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                }
            }

            DepthMaterial.WATER -> {
                if (waterProgramId != 0 && waterVboId != 0 && waterIboId != 0 && waterIndexCount > 0) {
                    GLES20.glUseProgram(waterProgramId)
                    GLES20.glUniformMatrix4fv(watMvpLoc, 1, false, mvpMatrix, 0)
                    GLES20.glUniform1f(watDepthLoc, effDepth)
                    GLES20.glUniform1f(watScaleLoc, planeScale)
                    GLES20.glUniform1f(watPhaseLoc, phase)
                    GLES20.glUniform1f(watIntensityLoc, state.intensity)
                    GLES20.glUniform1f(watKickLoc, effKick)
                    GLES20.glUniform1f(watSnareLoc, effSnare)
                    GLES20.glUniform1f(watKickRingLoc, kickRingRadius)
                    GLES20.glUniform1f(watSnarePhaseLoc, snarePhase)
                    GLES20.glUniform2f(watTiltGravLoc, waterGravityX, waterGravityY)
                    GLES20.glUniform1f(watOpacityLoc, materialOpacity)
                    GLES20.glUniform1f(watHatLoc, effHat)
                    GLES20.glUniform3f(watPrimaryLoc, state.primaryRed, state.primaryGreen, state.primaryBlue)
                    GLES20.glUniform3f(watSecondaryLoc, state.secondaryRed, state.secondaryGreen, state.secondaryBlue)

                    val stride = DepthFieldProcessor.WATER_FLOATS_PER_VERTEX * 4
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, waterVboId)
                    GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, waterIboId)
                    GLES20.glEnableVertexAttribArray(watAttrPos)
                    GLES20.glVertexAttribPointer(watAttrPos, 2, GLES20.GL_FLOAT, false, stride, 0)
                    GLES20.glEnableVertexAttribArray(watAttrDepth)
                    GLES20.glVertexAttribPointer(watAttrDepth, 1, GLES20.GL_FLOAT, false, stride, 2 * 4)
                    GLES20.glEnableVertexAttribArray(watAttrSeed)
                    GLES20.glVertexAttribPointer(watAttrSeed, 1, GLES20.GL_FLOAT, false, stride, 3 * 4)

                    GLES20.glDrawElements(GLES20.GL_TRIANGLES, waterIndexCount, GLES20.GL_UNSIGNED_SHORT, 0)

                    GLES20.glDisableVertexAttribArray(watAttrPos)
                    GLES20.glDisableVertexAttribArray(watAttrDepth)
                    GLES20.glDisableVertexAttribArray(watAttrSeed)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                    GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
                }
            }

            DepthMaterial.FIRE -> {
                if (fireProgramId != 0 && quadVboId != 0) {
                    val fireLayers = adaptiveQuality.activeFireLayers.coerceAtLeast(1)
                    val layerDepthSpan = effDepth.coerceAtLeast(0.32f)
                    GLES20.glUseProgram(fireProgramId)
                    GLES20.glUniformMatrix4fv(frMvpLoc, 1, false, mvpMatrix, 0)
                    GLES20.glUniform1f(frQuadExtentLoc, planeScale)
                    GLES20.glUniform1f(frPhaseLoc, phase)
                    GLES20.glUniform1f(frOpacityLoc, materialOpacity)
                    GLES20.glUniform1f(frIntensityLoc, state.intensity)
                    GLES20.glUniform1f(frKickLoc, effKick)
                    GLES20.glUniform1f(frRedLoc, maxOf(fireRedShift, state.kick * 0.85f).coerceIn(0f, 1f))
                    GLES20.glUniform1f(frBlueLoc, maxOf(fireBlueShift, state.snare * 0.90f).coerceIn(0f, 1f))
                    GLES20.glUniform1f(frLeanLoc, fireTiltLeanX)
                    GLES20.glUniform1f(frEvapLoc, fireEvaporate)

                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
                    GLES20.glEnableVertexAttribArray(frAttrQuadPos)
                    GLES20.glVertexAttribPointer(frAttrQuadPos, 2, GLES20.GL_FLOAT, false, 2 * 4, 0)

                    for (layer in 0 until fireLayers) {
                        val layerNorm = if (fireLayers == 1) 0.5f else layer / (fireLayers - 1f)
                        val layerZ = 0.22f + (0.20f + layerNorm * 0.36f) * layerDepthSpan
                        GLES20.glUniform1f(frLayerZLoc, layerZ)
                        GLES20.glUniform1f(frLayerNormLoc, layerNorm)
                        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                    }

                    GLES20.glDisableVertexAttribArray(frAttrQuadPos)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                }

                if (sparkProgramId != 0 && sparkVboId != 0) {
                    val activeSparks = sparkSystem.stepAndBuildBuffer(dtSec, phase)
                    if (activeSparks > 0) {
                        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
                        GLES20.glUseProgram(sparkProgramId)
                        GLES20.glUniformMatrix4fv(spMvpLoc, 1, false, mvpMatrix, 0)
                        GLES20.glUniform1f(spPointScaleLoc, (minDim / 260f).coerceIn(1.3f, 3.4f))
                        GLES20.glUniform1f(spAlphaLoc, materialOpacity)

                        val sparkStride = 5 * 4
                        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, sparkVboId)
                        GLES20.glBufferData(
                            GLES20.GL_ARRAY_BUFFER,
                            activeSparks * sparkStride,
                            sparkSystem.vertexBuffer,
                            GLES20.GL_DYNAMIC_DRAW
                        )
                        GLES20.glEnableVertexAttribArray(spAttrPos)
                        GLES20.glVertexAttribPointer(spAttrPos, 3, GLES20.GL_FLOAT, false, sparkStride, 0)
                        GLES20.glEnableVertexAttribArray(spAttrLife)
                        GLES20.glVertexAttribPointer(spAttrLife, 1, GLES20.GL_FLOAT, false, sparkStride, 3 * 4)
                        GLES20.glEnableVertexAttribArray(spAttrSize)
                        GLES20.glVertexAttribPointer(spAttrSize, 1, GLES20.GL_FLOAT, false, sparkStride, 4 * 4)

                        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, activeSparks)

                        GLES20.glDisableVertexAttribArray(spAttrPos)
                        GLES20.glDisableVertexAttribArray(spAttrLife)
                        GLES20.glDisableVertexAttribArray(spAttrSize)
                        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                    }
                }
            }

            DepthMaterial.SMOKE -> {
                if (smokeProgramId != 0 && quadVboId != 0 && state.smokeDensity > 0.01f) {
                    val smokeLayers = adaptiveQuality.activeSmokeLayers.coerceAtLeast(2)
                    val layerDepthSpan = effDepth.coerceAtLeast(0.32f)
                    GLES20.glUseProgram(smokeProgramId)
                    GLES20.glUniformMatrix4fv(smMvpLoc, 1, false, mvpMatrix, 0)
                    GLES20.glUniform1f(smQuadExtentLoc, planeScale)
                    GLES20.glUniform1f(smPhaseLoc, phase)
                    GLES20.glUniform1f(smDensityLoc, state.smokeDensity)
                    GLES20.glUniform1f(smThinningLoc, smokeThinning)
                    GLES20.glUniform2f(smDriftLoc, smokeDriftX, smokeDriftY)
                    GLES20.glUniform1f(smBillowLoc, maxOf(smokeBillow, state.kick * 0.8f).coerceIn(0f, 1f))
                    GLES20.glUniform1f(smSwirlLoc, maxOf(smokeSwirl, state.snare * 0.8f).coerceIn(0f, 1f))
                    GLES20.glUniform1f(smWispLoc, maxOf(smokeHatWisp, effHat).coerceIn(0f, 1f))
                    GLES20.glUniform3f(smPrimaryLoc, state.primaryRed, state.primaryGreen, state.primaryBlue)
                    GLES20.glUniform3f(smSecondaryLoc, state.secondaryRed, state.secondaryGreen, state.secondaryBlue)
                    GLES20.glUniform1f(smAlphaLoc, materialOpacity)

                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
                    GLES20.glEnableVertexAttribArray(smAttrQuadPos)
                    GLES20.glVertexAttribPointer(smAttrQuadPos, 2, GLES20.GL_FLOAT, false, 2 * 4, 0)

                    for (layer in 0 until smokeLayers) {
                        val layerNorm = layer / (smokeLayers - 1f).coerceAtLeast(1f)
                        val layerZ = (0.09f + layerNorm * 0.56f) * layerDepthSpan
                        val layerSpeed = 0.45f + layerNorm * 1.40f
                        GLES20.glUniform1f(smLayerZLoc, layerZ)
                        GLES20.glUniform1f(smLayerNormLoc, layerNorm)
                        GLES20.glUniform1f(smLayerSpeedLoc, layerSpeed)
                        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                    }

                    GLES20.glDisableVertexAttribArray(smAttrQuadPos)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                }
            }

            DepthMaterial.NONE -> Unit
        }

        GLES20.glDepthMask(true)
    }

    private fun cleanupGlScene() {
        sandCpuWorker?.stop()
        sandCpuWorker = null
        if (usingGpuSand) {
            sandGpuSimulator.release()
            usingGpuSand = false
        }

        val bufs = intArrayOf(imageVboId, imageIboId, sandVboId, waterVboId, waterIboId, quadVboId, sparkVboId)
            .filter { it != 0 }
            .toIntArray()
        if (bufs.isNotEmpty()) {
            GLES20.glDeleteBuffers(bufs.size, bufs, 0)
        }
        imageVboId = 0
        imageIboId = 0
        sandVboId = 0
        waterVboId = 0
        waterIboId = 0
        quadVboId = 0
        sparkVboId = 0

        if (imageTextureId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(imageTextureId), 0)
            imageTextureId = 0
        }

        intArrayOf(
            imageProgramId,
            sandShadowProgramId,
            sandProgramId,
            waterProgramId,
            fireProgramId,
            sparkProgramId,
            smokeProgramId
        )
            .filter { it != 0 }
            .forEach { GLES20.glDeleteProgram(it) }
        imageProgramId = 0
        sandShadowProgramId = 0
        sandProgramId = 0
        waterProgramId = 0
        fireProgramId = 0
        sparkProgramId = 0
        smokeProgramId = 0
    }

    private fun cleanupEgl() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    private fun createProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        if (vShader == 0 || fShader == 0) return 0
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vShader)
        GLES20.glAttachShader(prog, fShader)
        GLES20.glLinkProgram(prog)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0)
        GLES20.glDeleteShader(vShader)
        GLES20.glDeleteShader(fShader)
        return if (linked[0] != 0) prog else {
            GLES20.glDeleteProgram(prog)
            0
        }
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        return if (compiled[0] != 0) shader else {
            GLES20.glDeleteShader(shader)
            0
        }
    }
}
