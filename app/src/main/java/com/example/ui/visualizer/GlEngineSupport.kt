package com.example.ui.visualizer

import android.opengl.EGL14
import android.opengl.EGLConfig
import com.example.model.RenderEngineMode
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections

/**
 * Coordinates render engine routing, ported OpenGL style registry, and
 * single-active-stage pause arbitration across background stages and menu previews.
 */
object GlEngineRouting {

    private val portedStyles: MutableSet<VisualizerStyle> =
        Collections.synchronizedSet(mutableSetOf(VisualizerStyle.DEPTH_STAGE))

    fun registerPortedStyle(style: VisualizerStyle) {
        portedStyles.add(style)
    }

    fun registerAllPortedStyles(styles: Iterable<VisualizerStyle>) {
        portedStyles.addAll(styles)
    }

    fun clearNonDepthPortedStylesForTest() {
        synchronized(portedStyles) {
            portedStyles.clear()
            portedStyles.add(VisualizerStyle.DEPTH_STAGE)
        }
    }

    fun isStylePortedToOpenGl(style: VisualizerStyle): Boolean {
        return style == VisualizerStyle.DEPTH_STAGE || portedStyles.contains(style)
    }

    /**
     * Resolves the actual rendering backend used for a given frame/stage.
     * Depth Stage always uses OpenGL regardless of the global engine toggle.
     */
    fun resolveEffectiveEngine(
        config: VisualizerConfig,
        glStartupFailed: Boolean = false
    ): RenderEngineMode {
        val style = config.activeStyle
        if (style.isDepthStage) {
            return if (glStartupFailed) RenderEngineMode.STANDARD else RenderEngineMode.OPENGL
        }
        if (glStartupFailed || config.renderEngineMode == RenderEngineMode.STANDARD) {
            return RenderEngineMode.STANDARD
        }
        return if (isStylePortedToOpenGl(style)) RenderEngineMode.OPENGL else RenderEngineMode.STANDARD
    }
}

/**
 * Lightweight, offscreen EGL14 OpenGL ES 2.0 availability probe.
 * Guarantees that if the GPU/driver cannot create an ES 2.0 context we detect it
 * immediately on startup and fall back cleanly to Standard Canvas.
 */
object GlCapabilityProbe {
    @Volatile
    private var cachedProbeResult: Result<Unit>? = null

    fun probeOpenGlEs2(): Result<Unit> {
        cachedProbeResult?.let { return it }
        val result = runCatching {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "EGL default display unavailable." }

            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1)) {
                "EGL initialization failed (code 0x${Integer.toHexString(EGL14.eglGetError())})."
            }

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            check(
                EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) &&
                    numConfigs[0] > 0 &&
                    configs[0] != null
            ) {
                "No compatible OpenGL ES 2.0 EGLConfig found."
            }

            val ctxAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE
            )
            val context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            check(context != EGL14.EGL_NO_CONTEXT) {
                "OpenGL ES 2.0 context creation failed."
            }

            val pbufferAttribs = intArrayOf(
                EGL14.EGL_WIDTH, 16,
                EGL14.EGL_HEIGHT, 16,
                EGL14.EGL_NONE
            )
            val surface = EGL14.eglCreatePbufferSurface(display, configs[0], pbufferAttribs, 0)
            if (surface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(display, surface)
            }
            EGL14.eglDestroyContext(display, context)
            Unit
        }
        cachedProbeResult = result
        return result
    }
}

/**
 * Arbitration registry so only one live preview/menu stage runs at full speed at a time.
 * While any settings preview token is active, background visualizers pause cleanly.
 */
object StagePreviewArbitrator {
    private val activeTokens = linkedSetOf<String>()
    private val _hasActivePreview = MutableStateFlow(false)
    val hasActivePreview: StateFlow<Boolean> = _hasActivePreview.asStateFlow()

    @Synchronized
    fun acquire(token: String) {
        activeTokens.add(token)
        _hasActivePreview.value = activeTokens.isNotEmpty()
    }

    @Synchronized
    fun release(token: String) {
        activeTokens.remove(token)
        _hasActivePreview.value = activeTokens.isNotEmpty()
    }

    @Synchronized
    fun clearAllForTest() {
        activeTokens.clear()
        _hasActivePreview.value = false
    }
}
