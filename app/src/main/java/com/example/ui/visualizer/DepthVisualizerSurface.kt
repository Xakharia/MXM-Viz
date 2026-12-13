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
import android.opengl.GLES30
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
import com.example.model.MaterialPhysicsConfig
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
    val isGaussianSplat: Boolean = false,
    val gaussianSplatDensity: Float = 1.0f,
    val waterRefractionEnabled: Boolean = false,
    val smokeDensity: Float = 0.72f,
    val sandAmount: Float = 1.0f,
    val sandWeight: Float = 1.0f,
    val sandThickness: Float = 1.0f,
    val sandRefillSpeed: Float = 1.0f,
    val sandRefillAudioDriver: RefillAudioDriver = RefillAudioDriver.NONE,
    val waterPhysics: MaterialPhysicsConfig = MaterialPhysicsConfig(),
    val firePhysics: MaterialPhysicsConfig = MaterialPhysicsConfig(),
    val smokePhysics: MaterialPhysicsConfig = MaterialPhysicsConfig(),
    val brightness: Float = 1.0f,
    val transparency: Float = 0.95f,
    val bass: Float = 0f,
    val beatIntensity: Float = 0f,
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
    externalGravityProvider: (() -> CalibratedGravity)? = null,
    onGlStartupFailed: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentFrameProvider by rememberUpdatedState(frameProvider)
    val currentExternalGravity by rememberUpdatedState(externalGravityProvider)
    val currentGlFailed by rememberUpdatedState(onGlStartupFailed)
    val controller = remember { DepthSurfaceController() }
    val sensorTracker = remember(context, externalGravityProvider == null) {
        if (externalGravityProvider == null) DepthGravitySensorTracker(context) else null
    }

    val bgColor = if (config.useOledBlackBg) Color.Black else Color(config.backgroundHex)
    val palette = resolveVisualizerPalette(config, albumColors.first, albumColors.second)
    val sandCfg = config.sandPhysics

    sensorTracker?.tiltSensitivity = config.depthTiltSensitivity.coerceIn(0.2f, 2.5f)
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
            depthMaterial = if (config.activeStyle.isGaussianSplat) DepthMaterial.NONE else config.depthMaterial,
            depthMaterialOpacity = config.depthMaterialOpacity.coerceIn(0.0f, 1.0f),
            isGaussianSplat = config.activeStyle.isGaussianSplat,
            gaussianSplatDensity = config.gaussianSplatDensity.coerceIn(0.25f, 1.0f),
            waterRefractionEnabled = config.waterRefractionEnabled,
            smokeDensity = config.smokePhysics.amount.coerceIn(0.1f, 1.5f),
            sandAmount = sandCfg.amount.coerceIn(0.1f, 1.5f),
            sandWeight = sandCfg.weight.coerceIn(0.2f, 2.5f),
            sandThickness = sandCfg.thickness.coerceIn(0.2f, 2.0f),
            sandRefillSpeed = sandCfg.refillSpeed.coerceIn(0.0f, 2.5f),
            sandRefillAudioDriver = sandCfg.refillAudioDriver,
            waterPhysics = config.waterPhysics,
            firePhysics = config.firePhysics,
            smokePhysics = config.smokePhysics,
            brightness = config.brightness.coerceIn(0.2f, 1.0f),
            transparency = config.transparency.coerceIn(0.2f, 1.0f)
        )
    )
    controller.frameProvider = { currentFrameProvider() }
    controller.gravityProvider = {
        currentExternalGravity?.invoke() ?: run {
            val tracker = sensorTracker
            if (tracker != null) {
                tracker.syncRecalibrateNonce(DepthTiltController.recalibrateNonce)
                tracker.latestGravity
            } else {
                CalibratedGravity()
            }
        }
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

    // Build 50,000 volumetric 3D Gaussian splats asynchronously whenever Gaussian 3D Splat style is active
    LaunchedEffect(
        config.activeStyle.isGaussianSplat,
        albumBitmap,
        palette.primary.red,
        palette.primary.green,
        palette.primary.blue,
        palette.secondary.red,
        palette.secondary.green,
        palette.secondary.blue
    ) {
        if (!config.activeStyle.isGaussianSplat) return@LaunchedEffect
        val primaryArr = floatArrayOf(palette.primary.red, palette.primary.green, palette.primary.blue)
        val secondaryArr = floatArrayOf(palette.secondary.red, palette.secondary.green, palette.secondary.blue)
        val cloud = withContext(Dispatchers.Default) {
            GaussianSplatGenerator.generateFromBitmap(
                albumBitmap = albumBitmap,
                primaryRgb = primaryArr,
                secondaryRgb = secondaryArr,
                splatCount = GaussianSplatGenerator.DEFAULT_SPLAT_COUNT
            )
        }
        controller.updateGaussianCloud(cloud)
    }

    LaunchedEffect(config.targetFps, config.styleIndex) {
        controller.setActive(true)
    }

    DisposableEffect(lifecycleOwner, sensorTracker) {
        DepthTiltController.resetDragTilt()
        val started = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        controller.setLifecycleActive(started)
        if (started) {
            sensorTracker?.start(resetBaseline = true)
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START,
                Lifecycle.Event.ON_RESUME -> {
                    controller.setLifecycleActive(true)
                    sensorTracker?.start(resetBaseline = false)
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    controller.setLifecycleActive(false)
                    sensorTracker?.stop()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            sensorTracker?.stop()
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
                    if (visible) sensorTracker?.start(resetBaseline = false) else sensorTracker?.stop()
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

    @Volatile
    private var latestGaussianCloud: GaussianSplatCloudData? = null

    @Volatile
    private var gaussianCloudVersion: Long = 0L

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
    fun updateGaussianCloud(cloud: GaussianSplatCloudData) {
        latestGaussianCloud = cloud
        gaussianCloudVersion++
        renderThread?.submitGaussianCloud(cloud, gaussianCloudVersion)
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
                    beatIntensity = f.beatIntensity,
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
        latestGaussianCloud?.let { thread.submitGaussianCloud(it, gaussianCloudVersion) }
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

    @Volatile
    private var pendingGaussianCloud: GaussianSplatCloudData? = null

    @Volatile
    private var pendingCloudVersion: Long = -1L

    private var uploadedCloudVersion: Long = -1L
    private var hasGaussianCloud = false
    private var cloudArtworkAspect = 1.0f

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var glEsMajor = 2
    private val isEs3: Boolean
        get() = glEsMajor >= 3

    // Separate GL programs for bottom image mesh and top materials
    private var imageProgramId = 0
    private var sandShadowProgramId = 0
    private var sandProgramId = 0
    private var waterSplatProgramId = 0
    private var waterBlurProgramId = 0
    private var waterProgramId = 0
    private var fireProgramId = 0
    private var sparkProgramId = 0
    private var smokeProgramId = 0

    // Separate VBOs / IBOs / FBOs / texture handles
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
    private var currentArtworkAspect = 1.0f
    private val gaussianSplatRenderer = GaussianSplatRenderer()

    // Water PBF + Offscreen Metaball FBO state
    private val waterGpuSimulator = DepthWaterGpuSimulator()
    private var waterCpuWorker: DepthWaterCpuWorker? = null
    private var usingGpuWater = false
    private val waterPhysicsStepper = FixedTimestepStepper(FixedTimestepStepper.DEFAULT_FIXED_DT, maxSubStepsPerTick = 3)
    private var waterVboId = 0
    private var cpuWaterRenderCount = 0
    private var latestWaterSnapshotVersion = -1L
    private var pendingKickForWater = 0f
    private var pendingSnareForWater = 0f
    private var pendingHatForWater = 0f
    private var waterSplatFboId = 0
    private var waterSplatTexId = 0
    private var waterBlurTempFboId = 0
    private var waterBlurTempTexId = 0
    private var waterBlurFboId = 0
    private var waterBlurTexId = 0
    private val waterFboSize = 384

    // 128x256 Stable Fluids (Fire & Smoke) state
    private var fireSmokeWorker: DepthFireSmokeWorker? = null
    private var fluidTexId = 0
    private var latestFluidSnapshotVersion = -1L
    private var lastFluidMode = FluidSolverMode.FIRE

    private var quadVboId = 0
    private var sparkVboId = 0

    private var viewportAspect = 1f
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    // Top-material-only drum & tilt tracking (never touches bottom image!)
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

    // Material tilt tracking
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

    private var watSplPtSizeLoc = -1
    private var watSplAttrParticle = -1

    private var watBlurTexLoc = -1
    private var watBlurStepLoc = -1
    private var watBlurAttrQuad = -1

    private var watMvpLoc = -1
    private var watDepthLoc = -1
    private var watScaleLoc = -1
    private var watWaterTexLoc = -1
    private var watImageTexLoc = -1
    private var watTexelSizeLoc = -1
    private var watOpacityLoc = -1
    private var watRefractionLoc = -1
    private var watPhaseLoc = -1
    private var watHatLoc = -1
    private var watSnareLoc = -1
    private var watPrimaryLoc = -1
    private var watSecondaryLoc = -1
    private var watAttrPos = -1
    private var watAttrUv = -1
    private var watAttrDepth = -1

    private var frMvpLoc = -1
    private var frLayerZLoc = -1
    private var frQuadExtentLoc = -1
    private var frFluidTexLoc = -1
    private var frOpacityLoc = -1
    private var frRedBoostLoc = -1
    private var frBlueBoostLoc = -1
    private var frAttrQuadPos = -1

    private var spMvpLoc = -1
    private var spPlaneScaleLoc = -1
    private var spPointScaleLoc = -1
    private var spAlphaLoc = -1
    private var spAttrPos = -1
    private var spAttrLife = -1
    private var spAttrSize = -1

    private var smMvpLoc = -1
    private var smLayerZLoc = -1
    private var smQuadExtentLoc = -1
    private var smFluidTexLoc = -1
    private var smTexelSizeLoc = -1
    private var smOpacityLoc = -1
    private var smPrimaryLoc = -1
    private var smSecondaryLoc = -1
    private var smHatLoc = -1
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

    fun submitGaussianCloud(cloud: GaussianSplatCloudData, version: Long) {
        pauseLock.withLock {
            pendingGaussianCloud = cloud
            pendingCloudVersion = version
            pauseCondition.signalAll()
        }
    }

    fun setPaused(pause: Boolean) {
        pauseLock.withLock {
            paused = pause
            pauseCondition.signalAll()
        }
        if (pause) {
            sandCpuWorker?.setPaused(true)
            waterCpuWorker?.setPaused(true)
            fireSmokeWorker?.setPaused(true)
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

                val cloudCandidate = pendingGaussianCloud
                val cloudVer = pendingCloudVersion
                if (cloudCandidate != null && cloudVer != uploadedCloudVersion) {
                    gaussianSplatRenderer.uploadCloud(cloudCandidate)
                    cloudArtworkAspect = cloudCandidate.artworkAspect.coerceIn(0.35f, 3.0f)
                    hasGaussianCloud = true
                    uploadedCloudVersion = cloudVer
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

        currentArtworkAspect = mesh.artworkAspect.coerceIn(0.35f, 3.0f)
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

        // Try OpenGL ES 3.0+ context first; fall back cleanly to ES 2.0 on older GPUs.
        var requestedEs3 = true
        val es3Attribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL14.EGL_NONE
        )
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, es3Attribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) {
            requestedEs3 = false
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

        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false

        glEsMajor = if (requestedEs3) 3 else 2
        if (requestedEs3) {
            val maj = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_MAJOR_VERSION, maj, 0)
            if (GLES20.glGetError() == GLES20.GL_NO_ERROR && maj[0] >= 2) {
                glEsMajor = maj[0]
            }
        }
        return true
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

        waterSplatProgramId = createProgram(
            DepthMaterialShaders.WATER_SPLAT_VERTEX_SHADER,
            DepthMaterialShaders.WATER_SPLAT_FRAGMENT_SHADER
        )
        if (waterSplatProgramId != 0) {
            watSplPtSizeLoc = GLES20.glGetUniformLocation(waterSplatProgramId, "uPointSize")
            watSplAttrParticle = GLES20.glGetAttribLocation(waterSplatProgramId, "aParticle")
        }

        waterBlurProgramId = createProgram(
            DepthMaterialShaders.WATER_BLUR_VERTEX_SHADER,
            DepthMaterialShaders.WATER_BLUR_FRAGMENT_SHADER
        )
        if (waterBlurProgramId != 0) {
            watBlurTexLoc = GLES20.glGetUniformLocation(waterBlurProgramId, "uSourceTex")
            watBlurStepLoc = GLES20.glGetUniformLocation(waterBlurProgramId, "uTexelStep")
            watBlurAttrQuad = GLES20.glGetAttribLocation(waterBlurProgramId, "aQuadPos")
        }

        waterProgramId = createProgram(
            DepthMaterialShaders.WATER_COMPOSITE_VERTEX_SHADER,
            DepthMaterialShaders.WATER_COMPOSITE_FRAGMENT_SHADER
        )
        if (waterProgramId != 0) {
            watMvpLoc = GLES20.glGetUniformLocation(waterProgramId, "uMvp")
            watDepthLoc = GLES20.glGetUniformLocation(waterProgramId, "uDepthStrength")
            watScaleLoc = GLES20.glGetUniformLocation(waterProgramId, "uPlaneScale")
            watWaterTexLoc = GLES20.glGetUniformLocation(waterProgramId, "uWaterTex")
            watImageTexLoc = GLES20.glGetUniformLocation(waterProgramId, "uImageTex")
            watTexelSizeLoc = GLES20.glGetUniformLocation(waterProgramId, "uTexelSize")
            watOpacityLoc = GLES20.glGetUniformLocation(waterProgramId, "uOpacity")
            watRefractionLoc = GLES20.glGetUniformLocation(waterProgramId, "uRefractionEnabled")
            watPhaseLoc = GLES20.glGetUniformLocation(waterProgramId, "uPhase")
            watHatLoc = GLES20.glGetUniformLocation(waterProgramId, "uHat")
            watSnareLoc = GLES20.glGetUniformLocation(waterProgramId, "uSnare")
            watPrimaryLoc = GLES20.glGetUniformLocation(waterProgramId, "uPrimary")
            watSecondaryLoc = GLES20.glGetUniformLocation(waterProgramId, "uSecondary")
            watAttrPos = GLES20.glGetAttribLocation(waterProgramId, "aGridPos")
            watAttrUv = GLES20.glGetAttribLocation(waterProgramId, "aTexCoord")
            watAttrDepth = GLES20.glGetAttribLocation(waterProgramId, "aDepth")
        }

        fireProgramId = createProgram(
            DepthMaterialShaders.FLUID_QUAD_VERTEX_SHADER,
            DepthMaterialShaders.FLUID_FIRE_FRAGMENT_SHADER
        )
        if (fireProgramId != 0) {
            frMvpLoc = GLES20.glGetUniformLocation(fireProgramId, "uMvp")
            frLayerZLoc = GLES20.glGetUniformLocation(fireProgramId, "uLayerZ")
            frQuadExtentLoc = GLES20.glGetUniformLocation(fireProgramId, "uQuadExtent")
            frFluidTexLoc = GLES20.glGetUniformLocation(fireProgramId, "uFluidTex")
            frOpacityLoc = GLES20.glGetUniformLocation(fireProgramId, "uOpacity")
            frRedBoostLoc = GLES20.glGetUniformLocation(fireProgramId, "uFireRedBoost")
            frBlueBoostLoc = GLES20.glGetUniformLocation(fireProgramId, "uFireBlueBoost")
            frAttrQuadPos = GLES20.glGetAttribLocation(fireProgramId, "aQuadPos")
        }

        sparkProgramId = createProgram(
            DepthMaterialShaders.SPARK_VERTEX_SHADER,
            DepthMaterialShaders.SPARK_FRAGMENT_SHADER
        )
        if (sparkProgramId != 0) {
            spMvpLoc = GLES20.glGetUniformLocation(sparkProgramId, "uMvp")
            spPlaneScaleLoc = GLES20.glGetUniformLocation(sparkProgramId, "uPlaneScale")
            spPointScaleLoc = GLES20.glGetUniformLocation(sparkProgramId, "uPointSizeScale")
            spAlphaLoc = GLES20.glGetUniformLocation(sparkProgramId, "uAlpha")
            spAttrPos = GLES20.glGetAttribLocation(sparkProgramId, "aSparkPos")
            spAttrLife = GLES20.glGetAttribLocation(sparkProgramId, "aSparkLife")
            spAttrSize = GLES20.glGetAttribLocation(sparkProgramId, "aSparkSize")
        }

        smokeProgramId = createProgram(
            DepthMaterialShaders.FLUID_QUAD_VERTEX_SHADER,
            DepthMaterialShaders.FLUID_SMOKE_FRAGMENT_SHADER
        )
        if (smokeProgramId != 0) {
            smMvpLoc = GLES20.glGetUniformLocation(smokeProgramId, "uMvp")
            smLayerZLoc = GLES20.glGetUniformLocation(smokeProgramId, "uLayerZ")
            smQuadExtentLoc = GLES20.glGetUniformLocation(smokeProgramId, "uQuadExtent")
            smFluidTexLoc = GLES20.glGetUniformLocation(smokeProgramId, "uFluidTex")
            smTexelSizeLoc = GLES20.glGetUniformLocation(smokeProgramId, "uTexelSize")
            smOpacityLoc = GLES20.glGetUniformLocation(smokeProgramId, "uOpacity")
            smPrimaryLoc = GLES20.glGetUniformLocation(smokeProgramId, "uPrimary")
            smSecondaryLoc = GLES20.glGetUniformLocation(smokeProgramId, "uSecondary")
            smHatLoc = GLES20.glGetUniformLocation(smokeProgramId, "uHat")
            smAttrQuadPos = GLES20.glGetAttribLocation(smokeProgramId, "aQuadPos")
        }

        // Shared fullscreen/layer quad & spark VBO
        val bufs = IntArray(2)
        GLES20.glGenBuffers(2, bufs, 0)
        quadVboId = bufs[0]
        sparkVboId = bufs[1]

        val quadVerts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val quadBuf: FloatBuffer = ByteBuffer.allocateDirect(quadVerts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(quadVerts)
        quadBuf.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, quadVerts.size * 4, quadBuf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        initWaterFbos()
        initFluidTexture()

        gaussianSplatRenderer.init(isEs3)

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
                setPaused(true)
                start()
            }
        }

        // Initialize dual-backend Water PBF solver: ES 3.1+ GPU compute (4k particles) or background CPU thread fallback
        usingGpuWater = waterGpuSimulator.init()
        if (!usingGpuWater) {
            val wBuf = IntArray(1)
            GLES20.glGenBuffers(1, wBuf, 0)
            waterVboId = wBuf[0]
            waterCpuWorker = DepthWaterCpuWorker(WaterPbfSimulation.DEFAULT_WATER_PARTICLES).apply {
                setPaused(true)
                start()
            }
        }

        // Initialize 128x256 Stable Fluids worker for Fire & Smoke
        fireSmokeWorker = DepthFireSmokeWorker(
            width = StableFluidSolver2D.DEFAULT_GRID_WIDTH,
            height = StableFluidSolver2D.DEFAULT_GRID_HEIGHT
        ).apply {
            setPaused(true)
            start()
        }
    }

    private fun initWaterFbos() {
        val fbos = IntArray(3)
        val texs = IntArray(3)
        GLES20.glGenFramebuffers(3, fbos, 0)
        GLES20.glGenTextures(3, texs, 0)
        waterSplatFboId = fbos[0]
        waterBlurTempFboId = fbos[1]
        waterBlurFboId = fbos[2]
        waterSplatTexId = texs[0]
        waterBlurTempTexId = texs[1]
        waterBlurTexId = texs[2]

        for (i in 0 until 3) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texs[i])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA,
                waterFboSize, waterFboSize, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null
            )
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbos[i])
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texs[i], 0
            )
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun initFluidTexture() {
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        fluidTexId = tex[0]
        if (fluidTexId != 0) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fluidTexId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                StableFluidSolver2D.DEFAULT_GRID_WIDTH,
                StableFluidSolver2D.DEFAULT_GRID_HEIGHT,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                null
            )
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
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
            pendingKickForWater = maxOf(pendingKickForWater, 0.95f)
            kickRingRadius = 0f
            kickRingEnv = 1f
            fireRedShift = 1f
            smokeBillow = 1f
            if (state.depthMaterial == DepthMaterial.FIRE || state.depthMaterial == DepthMaterial.SMOKE) {
                fireSmokeWorker?.enqueueKick(0.95f)
            }
        }
        if (snareHit) {
            pendingSnareForSand = maxOf(pendingSnareForSand, 0.95f)
            pendingSnareForWater = maxOf(pendingSnareForWater, 0.95f)
            snareRingRadius = 0f
            snareRingEnv = 1f
            fireBlueShift = 1f
            smokeSwirl = 1f
            if (state.depthMaterial == DepthMaterial.FIRE || state.depthMaterial == DepthMaterial.SMOKE) {
                fireSmokeWorker?.enqueueSnare(0.95f)
            }
        }
        if (hatHit) {
            hatFlashEnv = 1f
            smokeHatWisp = 1f
            pendingHatForWater = maxOf(pendingHatForWater, 0.90f)
            if (state.depthMaterial == DepthMaterial.FIRE) {
                sparkSystem.spawnBurst(
                    count = 20,
                    depthStrength = state.depthStrength,
                    intensity = state.intensity,
                    tiltLeanX = fireTiltLeanX
                )
            } else if (state.depthMaterial == DepthMaterial.SMOKE) {
                fireSmokeWorker?.enqueueHat(0.90f)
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
        val (planeScaleX, planeScaleY) = DepthFieldProcessor.computeUncroppedPlaneDims(
            artworkAspect = currentArtworkAspect,
            viewportAspect = viewportAspect,
            depthStrength = effDepth,
            camDist = camDist
        )

        val rawGx = calGravity.gx + DepthTiltController.dragTiltX * 1.15f
        val rawGy = calGravity.gy + DepthTiltController.dragTiltY * 1.15f
        val rawGz = calGravity.gz
        val gLen = sqrt(rawGx * rawGx + rawGy * rawGy + rawGz * rawGz).coerceAtLeast(1e-4f)
        val gNormX = rawGx / gLen
        val gNormY = rawGy / gLen
        val gNormZ = (rawGz / gLen).coerceIn(-1f, -0.05f)

        // Advance ONLY the active material simulation solver; keep inactive workers paused
        val activeMat = if (state.isGaussianSplat) DepthMaterial.NONE else state.depthMaterial
        if (activeMat == DepthMaterial.SAND) {
            val sandParams = SandPhysicsParams(
                depthStrength = effDepth,
                planeScale = planeScaleX,
                planeScaleY = planeScaleY,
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

        if (activeMat == DepthMaterial.WATER) {
            val watCfg = state.waterPhysics
            val refillSpeedEff = computeAudioModulatedRefillSpeed(
                baseRefillSpeed = watCfg.refillSpeed,
                driver = watCfg.refillAudioDriver,
                bass = state.bass,
                snare = state.snare,
                hat = state.hat
            )
            val waterParams = WaterPhysicsParams(
                gravityX = gNormX,
                gravityY = gNormY,
                gravityZ = gNormZ,
                amount = watCfg.amount,
                weight = watCfg.weight,
                thickness = watCfg.thickness,
                refillSpeed = refillSpeedEff,
                intensity = state.intensity
            )
            if (usingGpuWater) {
                waterPhysicsStepper.advance(dtSec) { fixedDt ->
                    val k = pendingKickForWater
                    val s = pendingSnareForWater
                    val h = pendingHatForWater
                    pendingKickForWater = 0f
                    pendingSnareForWater = 0f
                    pendingHatForWater = 0f
                    waterGpuSimulator.stepFixed(
                        dtSec = fixedDt,
                        params = waterParams,
                        kickStrength = k,
                        snareStrength = s,
                        hatStrength = h
                    )
                }
            } else {
                waterCpuWorker?.let { worker ->
                    worker.setPaused(paused)
                    worker.updateParams(waterParams)
                    if (pendingKickForWater > 0.01f) {
                        worker.enqueueKick(pendingKickForWater)
                        pendingKickForWater = 0f
                    }
                    if (pendingSnareForWater > 0.01f) {
                        worker.enqueueSnare(pendingSnareForWater)
                        pendingSnareForWater = 0f
                    }
                    if (pendingHatForWater > 0.01f) {
                        worker.enqueueHat(pendingHatForWater)
                        pendingHatForWater = 0f
                    }
                    worker.readLatestSnapshot { buf, count, ver ->
                        if (ver != latestWaterSnapshotVersion && waterVboId != 0) {
                            latestWaterSnapshotVersion = ver
                            cpuWaterRenderCount = count
                            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, waterVboId)
                            GLES20.glBufferData(
                                GLES20.GL_ARRAY_BUFFER,
                                count * WaterPbfSimulation.BYTES_PER_PARTICLE,
                                buf,
                                GLES20.GL_DYNAMIC_DRAW
                            )
                            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                        }
                    }
                }
            }
        } else {
            pendingKickForWater = 0f
            pendingSnareForWater = 0f
            pendingHatForWater = 0f
            waterPhysicsStepper.reset()
            waterCpuWorker?.setPaused(true)
        }

        if (activeMat == DepthMaterial.FIRE || activeMat == DepthMaterial.SMOKE) {
            val mode = if (activeMat == DepthMaterial.FIRE) FluidSolverMode.FIRE else FluidSolverMode.SMOKE
            lastFluidMode = mode
            val cfg = if (mode == FluidSolverMode.FIRE) state.firePhysics else state.smokePhysics
            val modulatedRefill = computeAudioModulatedRefillSpeed(
                baseRefillSpeed = cfg.refillSpeed,
                driver = cfg.refillAudioDriver,
                bass = state.bass,
                snare = state.snare,
                hat = state.hat
            )
            val fluidParams = FireSmokeParams(
                mode = mode,
                gravityX = gNormX,
                gravityY = gNormY,
                tiltVelX = DepthTiltController.tiltVelocityX,
                tiltVelY = DepthTiltController.tiltVelocityY,
                amount = cfg.amount,
                weight = cfg.weight,
                thickness = cfg.thickness,
                refillSpeed = modulatedRefill,
                intensity = state.intensity
            )
            fireSmokeWorker?.let { worker ->
                worker.setPaused(paused)
                worker.updateParams(fluidParams)
                worker.readLatestSnapshot { byteBuf, ver ->
                    if (ver != latestFluidSnapshotVersion && fluidTexId != 0) {
                        latestFluidSnapshotVersion = ver
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fluidTexId)
                        GLES20.glTexSubImage2D(
                            GLES20.GL_TEXTURE_2D,
                            0,
                            0,
                            0,
                            worker.width,
                            worker.height,
                            GLES20.GL_RGBA,
                            GLES20.GL_UNSIGNED_BYTE,
                            byteBuf
                        )
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                    }
                }
            }
        } else {
            fireSmokeWorker?.setPaused(true)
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
        // LAYER 1 (BOTTOM): GAUSSIAN 3D SPLAT OR SHARP ALBUM-ART DEPTH MESH
        // =====================================================================
        val minDim = minOf(surfaceWidth, surfaceHeight).coerceAtLeast(200).toFloat()
        if (state.isGaussianSplat && hasGaussianCloud) {
            val (splatScaleX, splatScaleY) = DepthFieldProcessor.computeUncroppedPlaneDims(
                artworkAspect = cloudArtworkAspect,
                viewportAspect = viewportAspect,
                depthStrength = effDepth,
                camDist = camDist
            )
            gaussianSplatRenderer.draw(
                mvpMatrix = mvpMatrix,
                planeScaleX = splatScaleX,
                planeScaleY = splatScaleY,
                depthStrength = effDepth,
                densityFraction = state.gaussianSplatDensity,
                brightness = state.brightness,
                alpha = state.transparency,
                bass = state.bass,
                beat = state.beatIntensity,
                hat = maxOf(state.hat, hatFlashEnv),
                phase = phase,
                tiltYaw = camYaw,
                tiltPitch = camPitch,
                minViewportDimPx = minDim
            )
            return
        }

        GLES20.glUseProgram(imageProgramId)
        GLES20.glUniformMatrix4fv(imgMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(imgDepthLoc, effDepth)
        GLES20.glUniform2f(imgScaleLoc, planeScaleX, planeScaleY)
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
        if (state.isGaussianSplat || state.depthMaterial == DepthMaterial.NONE || materialOpacity <= 0.01f) {
            return
        }

        val effKick = maxOf(state.kick, kickRingEnv).coerceIn(0f, 1f)
        val effSnare = maxOf(state.snare, snareRingEnv).coerceIn(0f, 1f)
        val effHat = maxOf(state.hat, hatFlashEnv).coerceIn(0f, 1f)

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
                    val pointScale = (minDim * (0.48f + maxOf(planeScaleX, planeScaleY) * 0.42f)).coerceAtLeast(150f)

                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, activeVbo)

                    if (sandShadowProgramId != 0) {
                        GLES20.glUseProgram(sandShadowProgramId)
                        GLES20.glUniformMatrix4fv(sndShMvpLoc, 1, false, mvpMatrix, 0)
                        GLES20.glUniform2f(sndShScaleLoc, planeScaleX, planeScaleY)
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

                    if (sandProgramId != 0) {
                        GLES20.glUseProgram(sandProgramId)
                        GLES20.glUniformMatrix4fv(sndMvpLoc, 1, false, mvpMatrix, 0)
                        GLES20.glUniform2f(sndScaleLoc, planeScaleX, planeScaleY)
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
                val activeWaterVbo = if (usingGpuWater) waterGpuSimulator.particleSsboId else waterVboId
                val drawCount = if (usingGpuWater) {
                    (waterGpuSimulator.maxParticles * (state.waterPhysics.amount / 1.35f).coerceIn(0.15f, 1.0f))
                        .toInt()
                        .coerceIn(128, waterGpuSimulator.maxParticles)
                } else {
                    cpuWaterRenderCount
                }
                if (activeWaterVbo != 0 && drawCount > 0 &&
                    waterSplatProgramId != 0 && waterBlurProgramId != 0 && waterProgramId != 0 &&
                    waterSplatFboId != 0 && waterBlurTempFboId != 0 && waterBlurFboId != 0
                ) {
                    // Pass 1: Splat PBF water particles into offscreen FBO (additive density field)
                    GLES20.glDisable(GLES20.GL_DEPTH_TEST)
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, waterSplatFboId)
                    GLES20.glViewport(0, 0, waterFboSize, waterFboSize)
                    GLES20.glClearColor(0f, 0f, 0f, 0f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)

                    val splatPointSize = if (usingGpuWater) {
                        (waterFboSize * 0.044f).coerceIn(10f, 24f)
                    } else {
                        (waterFboSize * 0.068f).coerceIn(14f, 34f)
                    }
                    GLES20.glUseProgram(waterSplatProgramId)
                    GLES20.glUniform1f(watSplPtSizeLoc, splatPointSize)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, activeWaterVbo)
                    GLES20.glEnableVertexAttribArray(watSplAttrParticle)
                    GLES20.glVertexAttribPointer(
                        watSplAttrParticle,
                        4,
                        GLES20.GL_FLOAT,
                        false,
                        WaterPbfSimulation.BYTES_PER_PARTICLE,
                        0
                    )
                    GLES20.glDrawArrays(GLES20.GL_POINTS, 0, drawCount)
                    GLES20.glDisableVertexAttribArray(watSplAttrParticle)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

                    // Pass 2 & 3: Separable Gaussian Blur on offscreen buffer -> smooth continuous metaball field
                    GLES20.glDisable(GLES20.GL_BLEND)
                    GLES20.glUseProgram(waterBlurProgramId)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
                    GLES20.glEnableVertexAttribArray(watBlurAttrQuad)
                    GLES20.glVertexAttribPointer(watBlurAttrQuad, 2, GLES20.GL_FLOAT, false, 2 * 4, 0)
                    val invFbo = 1.15f / waterFboSize.toFloat()

                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, waterBlurTempFboId)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, waterSplatTexId)
                    GLES20.glUniform1i(watBlurTexLoc, 0)
                    GLES20.glUniform2f(watBlurStepLoc, invFbo, 0f)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, waterBlurFboId)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, waterBlurTempTexId)
                    GLES20.glUniform2f(watBlurStepLoc, 0f, invFbo)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                    GLES20.glDisableVertexAttribArray(watBlurAttrQuad)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

                    // Pass 4: Composite thresholded metaball surface onto main 3D scene with highlights & optional refraction
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                    GLES20.glViewport(0, 0, surfaceWidth.coerceAtLeast(1), surfaceHeight.coerceAtLeast(1))
                    GLES20.glEnable(GLES20.GL_DEPTH_TEST)
                    GLES20.glEnable(GLES20.GL_BLEND)
                    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

                    GLES20.glUseProgram(waterProgramId)
                    GLES20.glUniformMatrix4fv(watMvpLoc, 1, false, mvpMatrix, 0)
                    GLES20.glUniform1f(watDepthLoc, effDepth)
                    GLES20.glUniform2f(watScaleLoc, planeScaleX, planeScaleY)
                    GLES20.glUniform2f(watTexelSizeLoc, 1f / waterFboSize, 1f / waterFboSize)
                    GLES20.glUniform1f(watOpacityLoc, materialOpacity)
                    GLES20.glUniform1f(watRefractionLoc, if (state.waterRefractionEnabled) 1f else 0f)
                    GLES20.glUniform1f(watPhaseLoc, phase)
                    GLES20.glUniform1f(watHatLoc, effHat)
                    GLES20.glUniform1f(watSnareLoc, effSnare)
                    GLES20.glUniform3f(watPrimaryLoc, state.primaryRed, state.primaryGreen, state.primaryBlue)
                    GLES20.glUniform3f(watSecondaryLoc, state.secondaryRed, state.secondaryGreen, state.secondaryBlue)

                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, imageTextureId)
                    GLES20.glUniform1i(watImageTexLoc, 0)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, waterBlurTexId)
                    GLES20.glUniform1i(watWaterTexLoc, 1)

                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, imageVboId)
                    GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, imageIboId)
                    GLES20.glEnableVertexAttribArray(watAttrPos)
                    GLES20.glVertexAttribPointer(watAttrPos, 2, GLES20.GL_FLOAT, false, imgStride, 0)
                    GLES20.glEnableVertexAttribArray(watAttrUv)
                    GLES20.glVertexAttribPointer(watAttrUv, 2, GLES20.GL_FLOAT, false, imgStride, 2 * 4)
                    GLES20.glEnableVertexAttribArray(watAttrDepth)
                    GLES20.glVertexAttribPointer(watAttrDepth, 1, GLES20.GL_FLOAT, false, imgStride, 4 * 4)

                    GLES20.glDrawElements(GLES20.GL_TRIANGLES, imageIndexCount, GLES20.GL_UNSIGNED_SHORT, 0)

                    GLES20.glDisableVertexAttribArray(watAttrPos)
                    GLES20.glDisableVertexAttribArray(watAttrUv)
                    GLES20.glDisableVertexAttribArray(watAttrDepth)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                    GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                }
            }

            DepthMaterial.FIRE -> {
                if (fireProgramId != 0 && quadVboId != 0 && fluidTexId != 0) {
                    val layerDepthSpan = effDepth.coerceAtLeast(0.32f)
                    GLES20.glUseProgram(fireProgramId)
                    GLES20.glUniformMatrix4fv(frMvpLoc, 1, false, mvpMatrix, 0)
                    GLES20.glUniform2f(frQuadExtentLoc, planeScaleX, planeScaleY)
                    GLES20.glUniform1f(frLayerZLoc, 0.24f + 0.34f * layerDepthSpan)
                    GLES20.glUniform1f(frOpacityLoc, materialOpacity)
                    GLES20.glUniform1f(frRedBoostLoc, maxOf(fireRedShift, effKick * 0.75f).coerceIn(0f, 1f))
                    GLES20.glUniform1f(frBlueBoostLoc, maxOf(fireBlueShift, effSnare * 0.85f).coerceIn(0f, 1f))

                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fluidTexId)
                    GLES20.glUniform1i(frFluidTexLoc, 0)

                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
                    GLES20.glEnableVertexAttribArray(frAttrQuadPos)
                    GLES20.glVertexAttribPointer(frAttrQuadPos, 2, GLES20.GL_FLOAT, false, 2 * 4, 0)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                    GLES20.glDisableVertexAttribArray(frAttrQuadPos)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                }

                if (sparkProgramId != 0 && sparkVboId != 0) {
                    val activeSparks = sparkSystem.stepAndBuildBuffer(
                        dtSec = dtSec,
                        phase = phase,
                        gravityX = gNormX,
                        gravityY = gNormY,
                        weight = state.firePhysics.weight,
                        thickness = state.firePhysics.thickness
                    )
                    if (activeSparks > 0) {
                        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
                        GLES20.glUseProgram(sparkProgramId)
                        GLES20.glUniformMatrix4fv(spMvpLoc, 1, false, mvpMatrix, 0)
                        GLES20.glUniform2f(spPlaneScaleLoc, planeScaleX, planeScaleY)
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
                if (smokeProgramId != 0 && quadVboId != 0 && fluidTexId != 0) {
                    val layerDepthSpan = effDepth.coerceAtLeast(0.32f)
                    GLES20.glUseProgram(smokeProgramId)
                    GLES20.glUniformMatrix4fv(smMvpLoc, 1, false, mvpMatrix, 0)
                    GLES20.glUniform2f(smQuadExtentLoc, planeScaleX, planeScaleY)
                    GLES20.glUniform1f(smLayerZLoc, 0.22f + 0.32f * layerDepthSpan)
                    GLES20.glUniform2f(
                        smTexelSizeLoc,
                        1f / StableFluidSolver2D.DEFAULT_GRID_WIDTH,
                        1f / StableFluidSolver2D.DEFAULT_GRID_HEIGHT
                    )
                    GLES20.glUniform1f(smOpacityLoc, materialOpacity)
                    GLES20.glUniform3f(smPrimaryLoc, state.primaryRed, state.primaryGreen, state.primaryBlue)
                    GLES20.glUniform3f(smSecondaryLoc, state.secondaryRed, state.secondaryGreen, state.secondaryBlue)
                    GLES20.glUniform1f(smHatLoc, maxOf(smokeHatWisp, effHat).coerceIn(0f, 1f))

                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fluidTexId)
                    GLES20.glUniform1i(smFluidTexLoc, 0)

                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
                    GLES20.glEnableVertexAttribArray(smAttrQuadPos)
                    GLES20.glVertexAttribPointer(smAttrQuadPos, 2, GLES20.GL_FLOAT, false, 2 * 4, 0)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                    GLES20.glDisableVertexAttribArray(smAttrQuadPos)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                }
            }

            DepthMaterial.NONE -> Unit
        }

        GLES20.glDepthMask(true)
    }

    private fun cleanupGlScene() {
        gaussianSplatRenderer.release()
        hasGaussianCloud = false

        sandCpuWorker?.stop()
        sandCpuWorker = null
        if (usingGpuSand) {
            sandGpuSimulator.release()
            usingGpuSand = false
        }

        waterCpuWorker?.stop()
        waterCpuWorker = null
        if (usingGpuWater) {
            waterGpuSimulator.release()
            usingGpuWater = false
        }

        fireSmokeWorker?.stop()
        fireSmokeWorker = null

        val bufs = intArrayOf(imageVboId, imageIboId, sandVboId, waterVboId, quadVboId, sparkVboId)
            .filter { it != 0 }
            .toIntArray()
        if (bufs.isNotEmpty()) {
            GLES20.glDeleteBuffers(bufs.size, bufs, 0)
        }
        imageVboId = 0
        imageIboId = 0
        sandVboId = 0
        waterVboId = 0
        quadVboId = 0
        sparkVboId = 0

        val fbos = intArrayOf(waterSplatFboId, waterBlurTempFboId, waterBlurFboId)
            .filter { it != 0 }
            .toIntArray()
        if (fbos.isNotEmpty()) {
            GLES20.glDeleteFramebuffers(fbos.size, fbos, 0)
        }
        waterSplatFboId = 0
        waterBlurTempFboId = 0
        waterBlurFboId = 0

        val texs = intArrayOf(imageTextureId, waterSplatTexId, waterBlurTempTexId, waterBlurTexId, fluidTexId)
            .filter { it != 0 }
            .toIntArray()
        if (texs.isNotEmpty()) {
            GLES20.glDeleteTextures(texs.size, texs, 0)
        }
        imageTextureId = 0
        waterSplatTexId = 0
        waterBlurTempTexId = 0
        waterBlurTexId = 0
        fluidTexId = 0

        intArrayOf(
            imageProgramId,
            sandShadowProgramId,
            sandProgramId,
            waterSplatProgramId,
            waterBlurProgramId,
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
        waterSplatProgramId = 0
        waterBlurProgramId = 0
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
        if (isEs3) {
            val es3Prog = linkProgramInternal(
                DepthMaterialShaders.toEs3Vertex(vertexSrc),
                DepthMaterialShaders.toEs3Fragment(fragmentSrc)
            )
            if (es3Prog != 0) return es3Prog
        }
        return linkProgramInternal(vertexSrc, fragmentSrc)
    }

    private fun linkProgramInternal(vertexSrc: String, fragmentSrc: String): Int {
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        if (vShader == 0 || fShader == 0) {
            if (vShader != 0) GLES20.glDeleteShader(vShader)
            if (fShader != 0) GLES20.glDeleteShader(fShader)
            return 0
        }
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
