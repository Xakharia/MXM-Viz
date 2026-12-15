package com.example.ui.visualizer

import android.opengl.GLES20
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.sqrt

/**
 * OpenGL ES 3.0+ instanced 3D Gaussian Splatting renderer (50,000 volumetric ellipsoids)
 * with clean ES 2.0 point-sprite fallback on legacy devices.
 *
 * Shares the exact uncropped `(planeScaleX, planeScaleY)` and `uMvp` fluid camera tilt as Depth Stage
 * so album art fits completely inside the viewport with all 4 edges visible while tilting.
 */
internal class GaussianSplatRenderer {

    private var instancedProgramId = 0
    private var legacyPointProgramId = 0
    private var quadVboId = 0
    private var instanceVboId = 0
    private var vaoId = 0
    private var uploadedSplatCount = 0
    private var useInstancedEs3 = false

    // Uniform locations (instanced ES3)
    private var uMvpLoc = -1
    private var uPlaneScaleLoc = -1
    private var uDepthStrengthLoc = -1
    private var uDensityCutoffLoc = -1
    private var uDensityScaleBoostLoc = -1
    private var uBrightnessLoc = -1
    private var uAlphaLoc = -1
    private var uBassLoc = -1
    private var uBeatLoc = -1
    private var uHatLoc = -1
    private var uPhaseLoc = -1
    private var uTiltDirLoc = -1

    // Legacy ES2 fallback locations
    private var legMvpLoc = -1
    private var legPlaneScaleLoc = -1
    private var legDepthStrengthLoc = -1
    private var legDensityCutoffLoc = -1
    private var legPointScaleLoc = -1
    private var legBrightnessLoc = -1
    private var legAlphaLoc = -1
    private var legBassLoc = -1
    private var legBeatLoc = -1
    private var legAttrPosScale = -1
    private var legAttrSizeOpacity = -1
    private var legAttrColorSeed = -1

    fun init(isEs3: Boolean) {
        useInstancedEs3 = isEs3
        if (quadVboId == 0 || instanceVboId == 0) {
            val bufs = IntArray(2)
            GLES20.glGenBuffers(2, bufs, 0)
            quadVboId = bufs[0]
            instanceVboId = bufs[1]

            val quad = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            val quadBuf = ByteBuffer.allocateDirect(quad.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .put(quad)
            quadBuf.position(0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, quad.size * 4, quadBuf, GLES20.GL_STATIC_DRAW)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        }

        if (isEs3 && instancedProgramId == 0) {
            instancedProgramId = GlUtils.createProgram(SPLAT_INSTANCED_VS_ES3, SPLAT_INSTANCED_FS_ES3)
            if (instancedProgramId != 0) {
                uMvpLoc = GLES20.glGetUniformLocation(instancedProgramId, "uMvp")
                uPlaneScaleLoc = GLES20.glGetUniformLocation(instancedProgramId, "uPlaneScale")
                uDepthStrengthLoc = GLES20.glGetUniformLocation(instancedProgramId, "uDepthStrength")
                uDensityCutoffLoc = GLES20.glGetUniformLocation(instancedProgramId, "uDensityCutoff")
                uDensityScaleBoostLoc = GLES20.glGetUniformLocation(instancedProgramId, "uDensityScaleBoost")
                uBrightnessLoc = GLES20.glGetUniformLocation(instancedProgramId, "uBrightness")
                uAlphaLoc = GLES20.glGetUniformLocation(instancedProgramId, "uAlpha")
                uBassLoc = GLES20.glGetUniformLocation(instancedProgramId, "uBass")
                uBeatLoc = GLES20.glGetUniformLocation(instancedProgramId, "uBeat")
                uHatLoc = GLES20.glGetUniformLocation(instancedProgramId, "uHat")
                uPhaseLoc = GLES20.glGetUniformLocation(instancedProgramId, "uPhase")
                uTiltDirLoc = GLES20.glGetUniformLocation(instancedProgramId, "uTiltDir")

                setupInstancedVao()
            } else {
                useInstancedEs3 = false
            }
        }

        if (!useInstancedEs3 && legacyPointProgramId == 0) {
            legacyPointProgramId = GlUtils.createProgram(SPLAT_POINT_VS_ES2, SPLAT_POINT_FS_ES2)
            if (legacyPointProgramId != 0) {
                legMvpLoc = GLES20.glGetUniformLocation(legacyPointProgramId, "uMvp")
                legPlaneScaleLoc = GLES20.glGetUniformLocation(legacyPointProgramId, "uPlaneScale")
                legDepthStrengthLoc = GLES20.glGetUniformLocation(legacyPointProgramId, "uDepthStrength")
                legDensityCutoffLoc = GLES20.glGetUniformLocation(legacyPointProgramId, "uDensityCutoff")
                legPointScaleLoc = GLES20.glGetUniformLocation(legacyPointProgramId, "uPointScale")
                legBrightnessLoc = GLES20.glGetUniformLocation(legacyPointProgramId, "uBrightness")
                legAlphaLoc = GLES20.glGetUniformLocation(legacyPointProgramId, "uAlpha")
                legBassLoc = GLES20.glGetUniformLocation(legacyPointProgramId, "uBass")
                legBeatLoc = GLES20.glGetUniformLocation(legacyPointProgramId, "uBeat")
                legAttrPosScale = GLES20.glGetAttribLocation(legacyPointProgramId, "aPosDepthRot")
                legAttrSizeOpacity = GLES20.glGetAttribLocation(legacyPointProgramId, "aSizeOpacityEdge")
                legAttrColorSeed = GLES20.glGetAttribLocation(legacyPointProgramId, "aColorSeed")
            }
        }
    }

    private fun setupInstancedVao() {
        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        vaoId = vaos[0]
        if (vaoId == 0) {
            useInstancedEs3 = false
            return
        }

        val stride = GaussianSplatGenerator.BYTES_PER_SPLAT
        GLES30.glBindVertexArray(vaoId)

        // Location 0: billboard quad corner (per-vertex)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES30.glVertexAttribDivisor(0, 0)

        // Locations 1..3: instanced Gaussian splat attributes (per-instance)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, instanceVboId)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 4, GLES20.GL_FLOAT, false, stride, 0)
        GLES30.glVertexAttribDivisor(1, 1)

        GLES20.glEnableVertexAttribArray(2)
        GLES20.glVertexAttribPointer(2, 4, GLES20.GL_FLOAT, false, stride, 16)
        GLES30.glVertexAttribDivisor(2, 1)

        GLES20.glEnableVertexAttribArray(3)
        GLES20.glVertexAttribPointer(3, 4, GLES20.GL_FLOAT, false, stride, 32)
        GLES30.glVertexAttribDivisor(3, 1)

        GLES30.glBindVertexArray(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    fun uploadCloud(cloud: GaussianSplatCloudData) {
        if (instanceVboId == 0 || cloud.splatCount <= 0) return
        val buf: FloatBuffer = GaussianSplatGenerator.toDirectFloatBuffer(cloud)
        buf.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, instanceVboId)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            cloud.splatCount * GaussianSplatGenerator.BYTES_PER_SPLAT,
            buf,
            GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        uploadedSplatCount = cloud.splatCount
    }

    fun draw(
        mvpMatrix: FloatArray,
        planeScaleX: Float,
        planeScaleY: Float,
        depthStrength: Float,
        densityFraction: Float,
        brightness: Float,
        alpha: Float,
        bass: Float,
        beat: Float,
        hat: Float,
        phase: Float,
        tiltYaw: Float,
        tiltPitch: Float,
        minViewportDimPx: Float
    ) {
        if (uploadedSplatCount <= 0 || alpha <= 0.01f) return
        val safeDensity = densityFraction.coerceIn(0.60f, 1.40f)
        val cloudMaxDensity = (uploadedSplatCount.toFloat() / GaussianSplatGenerator.DEFAULT_SPLAT_COUNT.toFloat())
            .coerceAtLeast(1.0f)
        val densityCutoff = (safeDensity / cloudMaxDensity).coerceIn(0.40f, 1.0f)
        // Compensate Gaussian footprint gently across 60%..140% density so coverage remains seamless without smearing
        val densityScaleBoost = (1f / sqrt(safeDensity)).coerceIn(0.84f, 1.32f)

        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        if (useInstancedEs3 && instancedProgramId != 0 && vaoId != 0) {
            GLES20.glUseProgram(instancedProgramId)
            GLES20.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
            GLES20.glUniform2f(uPlaneScaleLoc, planeScaleX, planeScaleY)
            GLES20.glUniform1f(uDepthStrengthLoc, depthStrength)
            GLES20.glUniform1f(uDensityCutoffLoc, densityCutoff)
            GLES20.glUniform1f(uDensityScaleBoostLoc, densityScaleBoost)
            GLES20.glUniform1f(uBrightnessLoc, brightness)
            GLES20.glUniform1f(uAlphaLoc, alpha)
            GLES20.glUniform1f(uBassLoc, bass.coerceIn(0f, 1.2f))
            GLES20.glUniform1f(uBeatLoc, beat.coerceIn(0f, 1.2f))
            GLES20.glUniform1f(uHatLoc, 0f)
            GLES20.glUniform1f(uPhaseLoc, phase)
            GLES20.glUniform2f(uTiltDirLoc, tiltYaw, tiltPitch)

            GLES30.glBindVertexArray(vaoId)
            GLES30.glDrawArraysInstanced(GLES20.GL_TRIANGLE_STRIP, 0, 4, uploadedSplatCount)
            GLES30.glBindVertexArray(0)
        } else if (legacyPointProgramId != 0 && instanceVboId != 0) {
            GLES20.glUseProgram(legacyPointProgramId)
            GLES20.glUniformMatrix4fv(legMvpLoc, 1, false, mvpMatrix, 0)
            GLES20.glUniform2f(legPlaneScaleLoc, planeScaleX, planeScaleY)
            GLES20.glUniform1f(legDepthStrengthLoc, depthStrength)
            GLES20.glUniform1f(legDensityCutoffLoc, densityCutoff)
            GLES20.glUniform1f(legPointScaleLoc, minViewportDimPx * max(planeScaleX, planeScaleY) * densityScaleBoost)
            GLES20.glUniform1f(legBrightnessLoc, brightness)
            GLES20.glUniform1f(legAlphaLoc, alpha)
            GLES20.glUniform1f(legBassLoc, bass.coerceIn(0f, 1.2f))
            GLES20.glUniform1f(legBeatLoc, beat.coerceIn(0f, 1.2f))

            val stride = GaussianSplatGenerator.BYTES_PER_SPLAT
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, instanceVboId)
            GLES20.glEnableVertexAttribArray(legAttrPosScale)
            GLES20.glVertexAttribPointer(legAttrPosScale, 4, GLES20.GL_FLOAT, false, stride, 0)
            GLES20.glEnableVertexAttribArray(legAttrSizeOpacity)
            GLES20.glVertexAttribPointer(legAttrSizeOpacity, 4, GLES20.GL_FLOAT, false, stride, 16)
            GLES20.glEnableVertexAttribArray(legAttrColorSeed)
            GLES20.glVertexAttribPointer(legAttrColorSeed, 4, GLES20.GL_FLOAT, false, stride, 32)

            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, uploadedSplatCount)

            GLES20.glDisableVertexAttribArray(legAttrPosScale)
            GLES20.glDisableVertexAttribArray(legAttrSizeOpacity)
            GLES20.glDisableVertexAttribArray(legAttrColorSeed)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        }

        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    fun release() {
        if (vaoId != 0) {
            GlUtils.deleteVao(vaoId)
            vaoId = 0
        }
        val bufs = intArrayOf(quadVboId, instanceVboId).filter { it != 0 }.toIntArray()
        if (bufs.isNotEmpty()) GLES20.glDeleteBuffers(bufs.size, bufs, 0)
        quadVboId = 0
        instanceVboId = 0
        uploadedSplatCount = 0

        if (instancedProgramId != 0) {
            GLES20.glDeleteProgram(instancedProgramId)
            instancedProgramId = 0
        }
        if (legacyPointProgramId != 0) {
            GLES20.glDeleteProgram(legacyPointProgramId)
            legacyPointProgramId = 0
        }
    }

    private companion object {
        const val SPLAT_INSTANCED_VS_ES3 = """#version 300 es
            layout(location = 0) in vec2 aQuadCorner;
            layout(location = 1) in vec4 aPosDepthRot;      // nx, ny, depth01, rotRad
            layout(location = 2) in vec4 aSizeOpacityEdge;  // scaleX, scaleY, opacity, bevelWeight
            layout(location = 3) in vec4 aColorSeed;        // r, g, b, seed01

            uniform mat4 uMvp;
            uniform vec2 uPlaneScale;
            uniform float uDepthStrength;
            uniform float uDensityCutoff;
            uniform float uDensityScaleBoost;
            uniform float uBass;
            uniform float uBeat;
            uniform float uHat;
            uniform float uPhase;
            uniform vec2 uTiltDir;

            out vec2 vQuad;
            out vec3 vColor;
            out float vOpacity;
            out float vBevelHighlight;
            out float vEdgeWeight;

            void main() {
                if (aColorSeed.w > uDensityCutoff) {
                    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
                    vQuad = vec2(0.0);
                    vColor = vec3(0.0);
                    vOpacity = 0.0;
                    vBevelHighlight = 0.0;
                    vEdgeWeight = 0.0;
                    return;
                }

                float depth01 = aPosDepthRot.z;
                float bevelWeight = aSizeOpacityEdge.w;
                float worldZ = depth01 * uDepthStrength * 0.56;

                // Rotate local 2D Gaussian footprint smoothly in XY artwork plane with zero jitter
                float cs = cos(aPosDepthRot.w);
                float sn = sin(aPosDepthRot.w);
                vec2 scaledCorner = aQuadCorner * aSizeOpacityEdge.xy * uDensityScaleBoost;
                vec2 rotOffset = vec2(
                    scaledCorner.x * cs - scaledCorner.y * sn,
                    scaledCorner.x * sn + scaledCorner.y * cs
                );

                vec3 centerWorld = vec3(
                    aPosDepthRot.x * uPlaneScale.x + rotOffset.x * max(uPlaneScale.x, uPlaneScale.y),
                    aPosDepthRot.y * uPlaneScale.y + rotOffset.y * max(uPlaneScale.x, uPlaneScale.y),
                    worldZ
                );

                gl_Position = uMvp * vec4(centerWorld, 1.0);
                vQuad = aQuadCorner * 1.28;
                vColor = aColorSeed.rgb;
                vOpacity = aSizeOpacityEdge.z;
                vEdgeWeight = bevelWeight;

                // Soft tilt-responsive bevel rim highlight strictly on beveled strokes (no audio flash/distortion)
                float tiltCatch = clamp((uTiltDir.x * 0.35 + uTiltDir.y * 0.25) + 0.30, 0.0, 0.65);
                vBevelHighlight = clamp(bevelWeight * tiltCatch * 0.16 * clamp(uDepthStrength, 0.0, 1.5), 0.0, 0.18);
            }
        """

        const val SPLAT_INSTANCED_FS_ES3 = """#version 300 es
            precision mediump float;

            in vec2 vQuad;
            in vec3 vColor;
            in float vOpacity;
            in float vBevelHighlight;
            in float vEdgeWeight;

            uniform float uBrightness;
            uniform float uAlpha;

            out vec4 fragColor;

            void main() {
                if (vOpacity <= 0.01) discard;
                float r2 = dot(vQuad, vQuad);
                if (r2 > 2.15) discard;

                // Smooth velvety Gaussian kernel on image body; tight sharp falloff on crisp beveled text strokes
                float falloffK = mix(2.45, 4.10, vEdgeWeight);
                float gaussian = exp(-r2 * falloffK) * smoothstep(2.15, 0.55, r2);
                float alpha = clamp(gaussian * vOpacity * uAlpha, 0.0, 1.0);
                if (alpha < 0.008) discard;

                vec3 col = (vColor + vec3(vBevelHighlight * gaussian)) * uBrightness;
                fragColor = vec4(clamp(col, 0.0, 1.0), alpha);
            }
        """

        const val SPLAT_POINT_VS_ES2 = """
            attribute vec4 aPosDepthRot;
            attribute vec4 aSizeOpacityEdge;
            attribute vec4 aColorSeed;

            uniform mat4 uMvp;
            uniform vec2 uPlaneScale;
            uniform float uDepthStrength;
            uniform float uDensityCutoff;
            uniform float uPointScale;
            uniform float uBass;
            uniform float uBeat;

            varying vec3 vColor;
            varying float vOpacity;
            varying float vEdgeWeight;

            void main() {
                if (aColorSeed.w > uDensityCutoff) {
                    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
                    gl_PointSize = 0.0;
                    vColor = vec3(0.0);
                    vOpacity = 0.0;
                    vEdgeWeight = 0.0;
                    return;
                }
                float z = aPosDepthRot.z * uDepthStrength * 0.56;
                vec3 worldPos = vec3(aPosDepthRot.x * uPlaneScale.x, aPosDepthRot.y * uPlaneScale.y, z);
                gl_Position = uMvp * vec4(worldPos, 1.0);
                float avgSize = (aSizeOpacityEdge.x + aSizeOpacityEdge.y) * 0.5;
                gl_PointSize = clamp((avgSize * uPointScale) / max(0.35, gl_Position.w), 1.5, 22.0);
                vColor = aColorSeed.rgb;
                vOpacity = aSizeOpacityEdge.z;
                vEdgeWeight = aSizeOpacityEdge.w;
            }
        """

        const val SPLAT_POINT_FS_ES2 = """
            precision mediump float;
            varying vec3 vColor;
            varying float vOpacity;
            varying float vEdgeWeight;
            uniform float uBrightness;
            uniform float uAlpha;

            void main() {
                if (vOpacity <= 0.01) discard;
                vec2 p = (gl_PointCoord - vec2(0.5)) * 2.15;
                float r2 = dot(p, p);
                if (r2 > 2.15) discard;
                float k = mix(2.45, 4.10, vEdgeWeight);
                float g = exp(-r2 * k);
                float a = clamp(g * vOpacity * uAlpha, 0.0, 1.0);
                if (a < 0.01) discard;
                gl_FragColor = vec4(clamp(vColor * uBrightness, 0.0, 1.0), a);
            }
        """
    }
}
