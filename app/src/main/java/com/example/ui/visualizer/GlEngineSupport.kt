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

    private val defaultPortedStyles: Set<VisualizerStyle> = setOf(
        VisualizerStyle.CLASSIC_BARS,
        VisualizerStyle.MIRROR_SPECTRUM,
        VisualizerStyle.LIQUID_CONTOUR,
        VisualizerStyle.OSCILLOSCOPE,
        VisualizerStyle.RIBBON_FLOW,
        VisualizerStyle.PARTICLE_CONSTELLATION,
        VisualizerStyle.PSYCHEDELIC_PLASMA,
        VisualizerStyle.WINAMP_PEAK,
        VisualizerStyle.CRT_PHOSPHOR,
        VisualizerStyle.PIXEL_MATRIX,
        VisualizerStyle.AUTO_MINIMAL,
        VisualizerStyle.STEREO_LED_VERTICAL,
        VisualizerStyle.STEREO_LED_HORIZONTAL,
        VisualizerStyle.VFD_STEREO_VU,
        VisualizerStyle.GOLD_WATTS_VU,
        VisualizerStyle.DEPTH_STAGE,
        VisualizerStyle.GAUSSIAN_3D_SPLAT,
        VisualizerStyle.STEREO_NEON_DOTS,
        VisualizerStyle.STEREO_VFD_TAPE,
        VisualizerStyle.STEREO_CONSOLE_GREEN,
        VisualizerStyle.RADIAL_FUME,
        VisualizerStyle.SAPPHIRE_WISP
    )

    private val portedStyles: MutableSet<VisualizerStyle> =
        Collections.synchronizedSet(defaultPortedStyles.toMutableSet())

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
            portedStyles.add(VisualizerStyle.GAUSSIAN_3D_SPLAT)
        }
    }

    fun restoreDefaultPortedStylesForTest() {
        synchronized(portedStyles) {
            portedStyles.clear()
            portedStyles.addAll(defaultPortedStyles)
        }
    }

    fun isStylePortedToOpenGl(style: VisualizerStyle): Boolean {
        return style.isDepthFamily || portedStyles.contains(style)
    }

    /**
     * Resolves the actual rendering backend used for a given frame/stage.
     * Depth Family always uses OpenGL regardless of the global engine toggle.
     */
    fun resolveEffectiveEngine(
        config: VisualizerConfig,
        glStartupFailed: Boolean = false
    ): RenderEngineMode {
        val style = config.activeStyle
        if (style.isDepthFamily) {
            return if (glStartupFailed) RenderEngineMode.STANDARD else RenderEngineMode.OPENGL
        }
        if (glStartupFailed || config.renderEngineMode == RenderEngineMode.STANDARD) {
            return RenderEngineMode.STANDARD
        }
        return if (isStylePortedToOpenGl(style)) RenderEngineMode.OPENGL else RenderEngineMode.STANDARD
    }
}

data class GlCapabilities(
    val esMajor: Int,
    val esMinor: Int,
    val hasEs3: Boolean,
    val hasCompute: Boolean
)

/**
 * Lightweight, offscreen EGL14 OpenGL ES 3.0+ / ES 2.0 availability probe.
 * Tries OpenGL ES 3.0 first and falls back cleanly to ES 2.0 if needed.
 */
object GlCapabilityProbe {
    @Volatile
    private var cachedCapabilities: Result<GlCapabilities>? = null

    fun probeOpenGlEs(): Result<GlCapabilities> {
        cachedCapabilities?.let { return it }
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
                "No compatible OpenGL ES EGLConfig found."
            }

            var requestedEs3 = true
            var context = EGL14.eglCreateContext(
                display,
                configs[0],
                EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE),
                0
            )
            if (context == EGL14.EGL_NO_CONTEXT) {
                requestedEs3 = false
                context = EGL14.eglCreateContext(
                    display,
                    configs[0],
                    EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
                    0
                )
            }
            check(context != EGL14.EGL_NO_CONTEXT) {
                "OpenGL ES context creation failed."
            }

            val pbufferAttribs = intArrayOf(
                EGL14.EGL_WIDTH, 16,
                EGL14.EGL_HEIGHT, 16,
                EGL14.EGL_NONE
            )
            val surface = EGL14.eglCreatePbufferSurface(display, configs[0], pbufferAttribs, 0)
            var major = if (requestedEs3) 3 else 2
            var minor = 0
            if (surface != EGL14.EGL_NO_SURFACE) {
                if (EGL14.eglMakeCurrent(display, surface, surface, context)) {
                    if (requestedEs3) {
                        val majArr = IntArray(1)
                        val minArr = IntArray(1)
                        android.opengl.GLES30.glGetIntegerv(android.opengl.GLES30.GL_MAJOR_VERSION, majArr, 0)
                        android.opengl.GLES30.glGetIntegerv(android.opengl.GLES30.GL_MINOR_VERSION, minArr, 0)
                        if (android.opengl.GLES20.glGetError() == android.opengl.GLES20.GL_NO_ERROR && majArr[0] >= 2) {
                            major = majArr[0]
                            minor = minArr[0]
                        }
                    }
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                }
                EGL14.eglDestroySurface(display, surface)
            }
            EGL14.eglDestroyContext(display, context)
            GlCapabilities(
                esMajor = major,
                esMinor = minor,
                hasEs3 = major >= 3,
                hasCompute = major > 3 || (major == 3 && minor >= 1)
            )
        }
        cachedCapabilities = result
        return result
    }

    fun probeOpenGlEs2(): Result<Unit> = probeOpenGlEs().map { }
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
