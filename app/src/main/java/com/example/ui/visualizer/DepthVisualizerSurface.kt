package com.example.ui.visualizer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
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
import com.example.model.VisualizerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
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
    val depthMaterial: DepthMaterial = DepthMaterial.SAND,
    val smokeDensity: Float = 0.72f,
    val brightness: Float = 1.0f,
    val transparency: Float = 0.95f,
    val bass: Float = 0f,
    val mid: Float = 0f,
    val treble: Float = 0f,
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentFrameProvider by rememberUpdatedState(frameProvider)
    val controller = remember { DepthSurfaceController() }
    val sensorTracker = remember(context) { DepthRotationSensorTracker(context) }

    val bgColor = if (config.useOledBlackBg) Color.Black else Color(config.backgroundHex)
    val palette = resolveVisualizerPalette(config, albumColors.first, albumColors.second)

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
            depthMaterial = config.depthMaterial,
            smokeDensity = config.smokeDensity.coerceIn(0.0f, 1.5f),
            brightness = config.brightness.coerceIn(0.2f, 1.0f),
            transparency = config.transparency.coerceIn(0.2f, 1.0f)
        )
    )
    controller.frameProvider = { currentFrameProvider() }
    controller.sensorTiltProvider = { sensorTracker.tiltX to sensorTracker.tiltY }

    // Rebuild the 250x250 particle grid & blurred-luma depth map asynchronously when album art or fallback palette changes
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
            DepthFieldProcessor.buildParticleMesh(
                albumBitmap = albumBitmap,
                primaryRgb = primaryArr,
                secondaryRgb = secondaryArr,
                gridSide = DepthFieldProcessor.DEFAULT_GRID_SIDE
            )
        }
        controller.updateMesh(mesh)
    }

    LaunchedEffect(config.targetFps, config.styleIndex) {
        controller.setActive(true)
    }

    DisposableEffect(lifecycleOwner, sensorTracker) {
        val started = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        controller.setLifecycleActive(started)
        if (started) {
            sensorTracker.start()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START,
                Lifecycle.Event.ON_RESUME -> {
                    controller.setLifecycleActive(true)
                    sensorTracker.start()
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
                    if (visible) sensorTracker.start() else sensorTracker.stop()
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

private class DepthRotationSensorTracker(context: Context) : SensorEventListener {
    private val sensorManager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationSensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val rotMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private var hasBaseline = false
    private var baseAzimuth = 0f
    private var basePitch = 0f
    private var baseRoll = 0f
    private var registered = false

    @Volatile
    var tiltX: Float = 0f
        private set

    @Volatile
    var tiltY: Float = 0f
        private set

    fun start() {
        val mgr = sensorManager ?: return
        val sensor = rotationSensor ?: return
        if (registered) return
        hasBaseline = false
        registered = runCatching {
            mgr.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }.getOrDefault(false)
    }

    fun stop() {
        if (!registered) return
        runCatching { sensorManager?.unregisterListener(this) }
        registered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        runCatching {
            SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
            SensorManager.getOrientation(rotMatrix, orientation)
        }.onFailure { return }

        val az = orientation[0]
        val pitch = orientation[1]
        val roll = orientation[2]

        if (!hasBaseline) {
            baseAzimuth = az
            basePitch = pitch
            baseRoll = roll
            hasBaseline = true
            return
        }

        val dAz = wrapAngleDelta(az - baseAzimuth)
        val dPitch = pitch - basePitch
        val dRoll = wrapAngleDelta(roll - baseRoll)

        val targetX = ((dRoll * 0.75f + dAz * 0.35f)).coerceIn(-0.55f, 0.55f)
        val targetY = (dPitch * 0.85f).coerceIn(-0.48f, 0.48f)

        tiltX += (targetX - tiltX) * 0.16f
        tiltY += (targetY - tiltY) * 0.16f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun wrapAngleDelta(delta: Float): Float {
        var d = delta
        while (d > PI.toFloat()) d -= (2f * PI.toFloat())
        while (d < -PI.toFloat()) d += (2f * PI.toFloat())
        return d
    }
}

private class DepthSurfaceController {
    @Volatile
    var renderState = DepthRenderState()

    @Volatile
    var frameProvider: () -> AudioAnalysisFrame = { AudioAnalysisFrame() }

    @Volatile
    var sensorTiltProvider: () -> Pair<Float, Float> = { 0f to 0f }

    @Volatile
    private var latestMesh: DepthParticleMesh? = null

    @Volatile
    private var meshVersion: Long = 0L

    private var lifecycleActive = true
    private var viewVisible = true
    private var active = true
    private var renderThread: DepthGlRenderThread? = null

    @Synchronized
    fun updateState(state: DepthRenderState) {
        renderState = state
        renderThread?.notifyStateChanged()
    }

    @Synchronized
    fun updateMesh(mesh: DepthParticleMesh) {
        latestMesh = mesh
        meshVersion++
        renderThread?.submitMesh(mesh, meshVersion)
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
                    mid = f.mid,
                    treble = f.treble,
                    kick = f.kick,
                    snare = f.snare,
                    hat = f.hat,
                    kickCount = f.kickCount,
                    snareCount = f.snareCount,
                    hatCount = f.hatCount
                )
            },
            sensorTiltProvider = { sensorTiltProvider() }
        )
        latestMesh?.let { thread.submitMesh(it, meshVersion) }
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
    fun shutdown() {
        detachSurface()
    }

    private fun shouldRenderLocked(): Boolean = lifecycleActive && viewVisible && active
}

private class DepthGlRenderThread(
    private val surfaceTexture: SurfaceTexture,
    private var surfaceWidth: Int,
    private var surfaceHeight: Int,
    private val stateProvider: () -> DepthRenderState,
    private val sensorTiltProvider: () -> Pair<Float, Float>
) : Thread("DepthGlRenderThread") {

    private val pauseLock = Object()

    @Volatile
    private var running = true

    @Volatile
    private var paused = false

    @Volatile
    private var sizeDirty = true

    @Volatile
    private var pendingMesh: DepthParticleMesh? = null

    @Volatile
    private var pendingMeshVersion: Long = -1L

    private var uploadedMeshVersion: Long = -1L

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var particleProgramId = 0
    private var sparkProgramId = 0
    private var smokeProgramId = 0
    private var vboId = 0
    private var quadVboId = 0
    private var sparkVboId = 0
    private var totalParticleCount = 0
    private var viewportAspect = 1f

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    // Drum & material simulation states on GL render thread
    private var prevKickCount = -1
    private var prevSnareCount = -1
    private var prevHatCount = -1
    private var sandShake = 0f
    private var kickRingRadius = 0f
    private var kickRingEnv = 0f
    private var snareRingRadius = 0f
    private var snareRingEnv = 0f
    private var hatFlashEnv = 0f
    private var fireRedShift = 0f
    private var fireBlueShift = 0f
    private var smokeBillow = 0f
    private var smokeSwirl = 0f
    private var smokeHatWisp = 0f

    // Tilt motion tracking for depth-layered smoke drift & reveal
    private var hasPrevUserTilt = false
    private var prevUserTiltX = 0f
    private var prevUserTiltY = 0f
    private var stillTimerSec = 0f
    private var smokeDriftX = 0f
    private var smokeDriftY = 0f
    private var smokeThinning = 0f

    private val sparkSystem = FireSparkSystem(maxSparks = 180)
    private val adaptiveQuality = DepthAdaptiveQuality()

    // Cached particle shader handles
    private var pMvpLoc = -1
    private var pDepthStrengthLoc = -1
    private var pPointSizeBaseLoc = -1
    private var pPlaneScaleLoc = -1
    private var pPhaseLoc = -1
    private var pIntensityLoc = -1
    private var pBassLoc = -1
    private var pKickLoc = -1
    private var pSnareLoc = -1
    private var pHatLoc = -1
    private var pKickRingLoc = -1
    private var pSnareRingLoc = -1
    private var pSandShakeLoc = -1
    private var pMaterialModeLoc = -1
    private var pBrightnessLoc = -1
    private var pAlphaLoc = -1
    private var pFireRedLoc = -1
    private var pFireBlueLoc = -1
    private var pAttrPos = -1
    private var pAttrCol = -1
    private var pAttrDepth = -1
    private var pAttrSeed = -1

    // Cached spark shader handles
    private var spMvpLoc = -1
    private var spPointScaleLoc = -1
    private var spAlphaLoc = -1
    private var spAttrPos = -1
    private var spAttrLife = -1
    private var spAttrSize = -1

    // Cached smoke shader handles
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
        synchronized(pauseLock) {
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            sizeDirty = true
            pauseLock.notifyAll()
        }
    }

    fun submitMesh(mesh: DepthParticleMesh, version: Long) {
        synchronized(pauseLock) {
            pendingMesh = mesh
            pendingMeshVersion = version
            pauseLock.notifyAll()
        }
    }

    fun setPaused(pause: Boolean) {
        synchronized(pauseLock) {
            paused = pause
            pauseLock.notifyAll()
        }
    }

    fun notifyStateChanged() {
        synchronized(pauseLock) {
            pauseLock.notifyAll()
        }
    }

    fun requestStop() {
        running = false
        synchronized(pauseLock) {
            paused = false
            pauseLock.notifyAll()
        }
        runCatching { join(500L) }
    }

    override fun run() {
        if (!initEgl()) {
            cleanupEgl()
            return
        }
        initGlScene()

        var phaseRad = 0f
        var lastTickNs = System.nanoTime()
        var lastPresentNs = 0L

        try {
            while (running) {
                synchronized(pauseLock) {
                    var wasPaused = false
                    while (running && paused) {
                        wasPaused = true
                        runCatching { pauseLock.wait() }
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
                    Matrix.perspectiveM(projMatrix, 0, 46f, viewportAspect, 0.1f, 32f)
                    sizeDirty = false
                }

                val meshCandidate = pendingMesh
                val meshVer = pendingMeshVersion
                if (meshCandidate != null && meshVer != uploadedMeshVersion) {
                    uploadMeshVbo(meshCandidate)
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

    private fun uploadMeshVbo(mesh: DepthParticleMesh) {
        if (vboId == 0) {
            val buffers = IntArray(1)
            GLES20.glGenBuffers(1, buffers, 0)
            vboId = buffers[0]
        }
        totalParticleCount = mesh.particleCount
        mesh.vertexBuffer.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            mesh.particleCount * mesh.floatsPerVertex * 4,
            mesh.vertexBuffer,
            GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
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

        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
            EGL14.EGL_NONE
        )
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) return false

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surfaceTexture, surfaceAttribs, 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) return false

        return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
    }

    private fun initGlScene() {
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        particleProgramId = createProgram(
            DepthMaterialShaders.PARTICLE_VERTEX_SHADER,
            DepthMaterialShaders.PARTICLE_FRAGMENT_SHADER
        )
        if (particleProgramId != 0) {
            pMvpLoc = GLES20.glGetUniformLocation(particleProgramId, "uMvp")
            pDepthStrengthLoc = GLES20.glGetUniformLocation(particleProgramId, "uDepthStrength")
            pPointSizeBaseLoc = GLES20.glGetUniformLocation(particleProgramId, "uPointSizeBase")
            pPlaneScaleLoc = GLES20.glGetUniformLocation(particleProgramId, "uPlaneScale")
            pPhaseLoc = GLES20.glGetUniformLocation(particleProgramId, "uPhase")
            pIntensityLoc = GLES20.glGetUniformLocation(particleProgramId, "uIntensity")
            pBassLoc = GLES20.glGetUniformLocation(particleProgramId, "uBass")
            pKickLoc = GLES20.glGetUniformLocation(particleProgramId, "uKick")
            pSnareLoc = GLES20.glGetUniformLocation(particleProgramId, "uSnare")
            pHatLoc = GLES20.glGetUniformLocation(particleProgramId, "uHat")
            pKickRingLoc = GLES20.glGetUniformLocation(particleProgramId, "uKickRingRadius")
            pSnareRingLoc = GLES20.glGetUniformLocation(particleProgramId, "uSnareRingRadius")
            pSandShakeLoc = GLES20.glGetUniformLocation(particleProgramId, "uSandShake")
            pMaterialModeLoc = GLES20.glGetUniformLocation(particleProgramId, "uMaterialMode")
            pBrightnessLoc = GLES20.glGetUniformLocation(particleProgramId, "uBrightness")
            pAlphaLoc = GLES20.glGetUniformLocation(particleProgramId, "uAlpha")
            pFireRedLoc = GLES20.glGetUniformLocation(particleProgramId, "uFireRedShift")
            pFireBlueLoc = GLES20.glGetUniformLocation(particleProgramId, "uFireBlueShift")
            pAttrPos = GLES20.glGetAttribLocation(particleProgramId, "aGridPos")
            pAttrCol = GLES20.glGetAttribLocation(particleProgramId, "aColor")
            pAttrDepth = GLES20.glGetAttribLocation(particleProgramId, "aDepth")
            pAttrSeed = GLES20.glGetAttribLocation(particleProgramId, "aSeed")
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

        val extraVbos = IntArray(2)
        GLES20.glGenBuffers(2, extraVbos, 0)
        quadVboId = extraVbos[0]
        sparkVboId = extraVbos[1]

        val quadVerts = floatArrayOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f
        )
        val quadBuf: FloatBuffer = ByteBuffer.allocateDirect(quadVerts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(quadVerts)
        quadBuf.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, quadVerts.size * 4, quadBuf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        // Upload initial fallback gradient grid immediately so first frame is never blank
        val fallback = DepthFieldProcessor.buildParticleMesh(
            albumBitmap = null,
            primaryRgb = floatArrayOf(0f, 0.90f, 1.0f),
            secondaryRgb = floatArrayOf(0.49f, 0.30f, 1.0f),
            gridSide = DepthFieldProcessor.DEFAULT_GRID_SIDE
        )
        uploadMeshVbo(fallback)
    }

    private fun updateDrumAndMaterialSimulation(
        state: DepthRenderState,
        userTiltX: Float,
        userTiltY: Float,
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
            kickRingRadius = 0f
            kickRingEnv = 1f
            fireRedShift = 1f
            smokeBillow = 1f
        }
        if (snareHit) {
            snareRingRadius = 0f
            snareRingEnv = 1f
            fireBlueShift = 1f
            smokeSwirl = 1f
        }
        if (hatHit) {
            hatFlashEnv = 1f
            smokeHatWisp = 1f
            if (state.depthMaterial == DepthMaterial.FIRE) {
                sparkSystem.spawnBurst(count = 18, depthStrength = state.depthStrength, intensity = state.intensity)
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
        hatFlashEnv *= exp((-dtSec * 11.5f).toDouble()).toFloat()
        fireRedShift *= exp((-dtSec * 4.4f).toDouble()).toFloat()
        fireBlueShift *= exp((-dtSec * 4.1f).toDouble()).toFloat()
        smokeBillow *= exp((-dtSec * 3.1f).toDouble()).toFloat()
        smokeSwirl *= exp((-dtSec * 3.4f).toDouble()).toFloat()
        smokeHatWisp *= exp((-dtSec * 8.0f).toDouble()).toFloat()

        // Tilt motion tracking for Smoke material: tilts drift toward the low side & thin out;
        // once still again, smoke slowly settles back over the image.
        if (!hasPrevUserTilt) {
            prevUserTiltX = userTiltX
            prevUserTiltY = userTiltY
            hasPrevUserTilt = true
        }
        val dTiltX = userTiltX - prevUserTiltX
        val dTiltY = userTiltY - prevUserTiltY
        prevUserTiltX = userTiltX
        prevUserTiltY = userTiltY
        val tiltSpeed = sqrt(dTiltX * dTiltX + dTiltY * dTiltY) / dtSec

        if (tiltSpeed > 0.11f) {
            stillTimerSec = 0f
            val targetDriftX = (userTiltX * 0.62f).coerceIn(-0.55f, 0.55f)
            val targetDriftY = (userTiltY * 0.62f).coerceIn(-0.55f, 0.55f)
            val followAlpha = (dtSec * 4.8f).coerceAtMost(1f)
            smokeDriftX += (targetDriftX - smokeDriftX) * followAlpha
            smokeDriftY += (targetDriftY - smokeDriftY) * followAlpha

            val tiltMag = sqrt(userTiltX * userTiltX + userTiltY * userTiltY)
            val targetThin = (tiltMag * 1.1f + tiltSpeed * 0.24f).coerceIn(0.18f, 0.88f)
            smokeThinning += (targetThin - smokeThinning) * (dtSec * 3.6f).coerceAtMost(1f)
        } else {
            stillTimerSec += dtSec
            if (stillTimerSec > 0.30f) {
                smokeThinning *= exp((-dtSec * 0.68f).toDouble()).toFloat()
                smokeDriftX *= exp((-dtSec * 0.52f).toDouble()).toFloat()
                smokeDriftY *= exp((-dtSec * 0.52f).toDouble()).toFloat()
            }
        }
    }

    private fun drawFrame(state: DepthRenderState, phase: Float, dtSec: Float) {
        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glClearColor(state.bgRed, state.bgGreen, state.bgBlue, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (particleProgramId == 0 || vboId == 0 || totalParticleCount <= 0) return

        val (sensorX, sensorY) = sensorTiltProvider()
        val dragX = DepthTiltController.dragTiltX
        val dragY = DepthTiltController.dragTiltY
        val userTiltX = (sensorX + dragX).coerceIn(-0.85f, 0.85f)
        val userTiltY = (sensorY + dragY).coerceIn(-0.72f, 0.72f)
        val swayX = sin(phase * 0.42f) * 0.09f
        val swayY = cos(phase * 0.31f) * 0.06f

        val totalYaw = (userTiltX + swayX).coerceIn(-0.85f, 0.85f)
        val totalPitch = (userTiltY + swayY).coerceIn(-0.72f, 0.72f)

        updateDrumAndMaterialSimulation(state, userTiltX, userTiltY, dtSec)

        val camDist = if (viewportAspect < 0.85f) {
            2.45f / viewportAspect.coerceAtLeast(0.56f)
        } else {
            2.52f
        }
        val targetZ = 0.25f * state.depthStrength.coerceIn(0f, 2f)
        val eyeX = sin(totalYaw) * camDist
        val eyeY = sin(totalPitch) * camDist * 0.82f
        val eyeZ = targetZ + cos(totalYaw) * cos(totalPitch) * camDist

        Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, 0f, 0f, targetZ, 0f, 1f, 0f)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        val minDim = minOf(surfaceWidth, surfaceHeight).coerceAtLeast(200).toFloat()
        val pointSizeBase = (minDim / 245f).coerceIn(2.0f, 6.2f) * adaptiveQuality.pointSizeMultiplier
        val activeParticleCount = adaptiveQuality.activeParticleCount(totalParticleCount)

        val effKick = maxOf(state.kick, kickRingEnv).coerceIn(0f, 1f)
        val effSnare = maxOf(state.snare, snareRingEnv).coerceIn(0f, 1f)
        val effHat = maxOf(state.hat, hatFlashEnv).coerceIn(0f, 1f)
        val effSandShake = maxOf(sandShake, state.kick).coerceIn(0f, 1f)

        // 1. Primary 250x250 particle stage pass (writes to depth buffer so Smoke interleaves accurately)
        GLES20.glUseProgram(particleProgramId)
        GLES20.glUniformMatrix4fv(pMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(pDepthStrengthLoc, state.depthStrength)
        GLES20.glUniform1f(pPointSizeBaseLoc, pointSizeBase)
        GLES20.glUniform1f(pPlaneScaleLoc, 1.08f)
        GLES20.glUniform1f(pPhaseLoc, phase)
        GLES20.glUniform1f(pIntensityLoc, state.intensity)
        GLES20.glUniform1f(pBassLoc, state.bass)
        GLES20.glUniform1f(pKickLoc, effKick)
        GLES20.glUniform1f(pSnareLoc, effSnare)
        GLES20.glUniform1f(pHatLoc, effHat)
        GLES20.glUniform1f(pKickRingLoc, kickRingRadius)
        GLES20.glUniform1f(pSnareRingLoc, snareRingRadius)
        GLES20.glUniform1f(pSandShakeLoc, effSandShake)
        GLES20.glUniform1i(pMaterialModeLoc, state.depthMaterial.ordinal)
        GLES20.glUniform1f(pBrightnessLoc, state.brightness)
        GLES20.glUniform1f(pAlphaLoc, state.transparency)
        GLES20.glUniform1f(pFireRedLoc, maxOf(fireRedShift, state.kick * 0.85f).coerceIn(0f, 1f))
        GLES20.glUniform1f(pFireBlueLoc, maxOf(fireBlueShift, state.snare * 0.9f).coerceIn(0f, 1f))

        val strideBytes = DepthFieldProcessor.FLOATS_PER_VERTEX * 4
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glEnableVertexAttribArray(pAttrPos)
        GLES20.glVertexAttribPointer(pAttrPos, 2, GLES20.GL_FLOAT, false, strideBytes, 0)

        GLES20.glEnableVertexAttribArray(pAttrCol)
        GLES20.glVertexAttribPointer(pAttrCol, 3, GLES20.GL_FLOAT, false, strideBytes, 2 * 4)

        GLES20.glEnableVertexAttribArray(pAttrDepth)
        GLES20.glVertexAttribPointer(pAttrDepth, 1, GLES20.GL_FLOAT, false, strideBytes, 5 * 4)

        if (pAttrSeed >= 0) {
            GLES20.glEnableVertexAttribArray(pAttrSeed)
            GLES20.glVertexAttribPointer(pAttrSeed, 1, GLES20.GL_FLOAT, false, strideBytes, 6 * 4)
        }

        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, activeParticleCount)

        GLES20.glDisableVertexAttribArray(pAttrPos)
        GLES20.glDisableVertexAttribArray(pAttrCol)
        GLES20.glDisableVertexAttribArray(pAttrDepth)
        if (pAttrSeed >= 0) GLES20.glDisableVertexAttribArray(pAttrSeed)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        // 2. Fire material glowing coal sparks on hi-hat
        if (state.depthMaterial == DepthMaterial.FIRE && sparkProgramId != 0 && sparkVboId != 0) {
            val activeSparks = sparkSystem.stepAndBuildBuffer(dtSec, phase)
            if (activeSparks > 0) {
                GLES20.glDepthMask(false)
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
                GLES20.glUseProgram(sparkProgramId)
                GLES20.glUniformMatrix4fv(spMvpLoc, 1, false, mvpMatrix, 0)
                GLES20.glUniform1f(spPointScaleLoc, (minDim / 280f).coerceIn(1.2f, 3.2f))
                GLES20.glUniform1f(spAlphaLoc, state.transparency)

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
                GLES20.glDepthMask(true)
            }
        }

        // 3. Smoke material: depth-tested semi-transparent animated noise planes interleaved with particle depth (scales down automatically if FPS drops)
        if (state.depthMaterial == DepthMaterial.SMOKE && smokeProgramId != 0 && quadVboId != 0 && state.smokeDensity > 0.01f) {
            val smokeLayers = adaptiveQuality.activeSmokeLayers.coerceAtLeast(2)
            val effDepth = state.depthStrength.coerceIn(0.30f, 2.0f)
            GLES20.glDepthMask(false)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glUseProgram(smokeProgramId)
            GLES20.glUniformMatrix4fv(smMvpLoc, 1, false, mvpMatrix, 0)
            GLES20.glUniform1f(smQuadExtentLoc, 1.14f)
            GLES20.glUniform1f(smPhaseLoc, phase)
            GLES20.glUniform1f(smDensityLoc, state.smokeDensity)
            GLES20.glUniform1f(smThinningLoc, smokeThinning)
            GLES20.glUniform2f(smDriftLoc, smokeDriftX, smokeDriftY)
            GLES20.glUniform1f(smBillowLoc, maxOf(smokeBillow, state.kick * 0.8f).coerceIn(0f, 1f))
            GLES20.glUniform1f(smSwirlLoc, maxOf(smokeSwirl, state.snare * 0.8f).coerceIn(0f, 1f))
            GLES20.glUniform1f(smWispLoc, maxOf(smokeHatWisp, state.hat).coerceIn(0f, 1f))
            GLES20.glUniform3f(smPrimaryLoc, state.primaryRed, state.primaryGreen, state.primaryBlue)
            GLES20.glUniform3f(smSecondaryLoc, state.secondaryRed, state.secondaryGreen, state.secondaryBlue)
            GLES20.glUniform1f(smAlphaLoc, state.transparency)

            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
            GLES20.glEnableVertexAttribArray(smAttrQuadPos)
            GLES20.glVertexAttribPointer(smAttrQuadPos, 2, GLES20.GL_FLOAT, false, 2 * 4, 0)

            for (layer in 0 until smokeLayers) {
                val layerNorm = layer / (smokeLayers - 1f).coerceAtLeast(1f)
                val layerZ = (0.06f + layerNorm * 0.54f) * effDepth
                val layerSpeed = 0.45f + layerNorm * 1.35f
                GLES20.glUniform1f(smLayerZLoc, layerZ)
                GLES20.glUniform1f(smLayerNormLoc, layerNorm)
                GLES20.glUniform1f(smLayerSpeedLoc, layerSpeed)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            }

            GLES20.glDisableVertexAttribArray(smAttrQuadPos)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            GLES20.glDepthMask(true)
        }
    }

    private fun cleanupGlScene() {
        val bufs = intArrayOf(vboId, quadVboId, sparkVboId).filter { it != 0 }.toIntArray()
        if (bufs.isNotEmpty()) {
            GLES20.glDeleteBuffers(bufs.size, bufs, 0)
        }
        vboId = 0
        quadVboId = 0
        sparkVboId = 0

        if (particleProgramId != 0) {
            GLES20.glDeleteProgram(particleProgramId)
            particleProgramId = 0
        }
        if (sparkProgramId != 0) {
            GLES20.glDeleteProgram(sparkProgramId)
            sparkProgramId = 0
        }
        if (smokeProgramId != 0) {
            GLES20.glDeleteProgram(smokeProgramId)
            smokeProgramId = 0
        }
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
