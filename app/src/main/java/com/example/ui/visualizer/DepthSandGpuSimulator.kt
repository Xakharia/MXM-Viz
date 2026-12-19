package com.example.ui.visualizer

import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLES31
import com.example.model.SandBassPulseMode
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * OpenGL ES 3.1+ Compute Shader PBD Sand simulator (20,000 grains on GPU).
 * Uses SSBOs for particles + lock-free atomic spatial-hash linked grid + Jacobi PBD solver
 * with detailed height-field & cavity support, 3D surface-normal collision resolution,
 * ~20 deg Coulomb repose, solid [-0.98, 0.98] walls, vertical-only Kick hop, and vertical-lift Snare ripple.
 *
 * Returns `false` from [init] whenever ES 3.1 compute shaders or SSBOs are unsupported
 * or fail to link, allowing [DepthVisualizerSurface] to fall back cleanly to the CPU worker.
 */
internal class DepthSandGpuSimulator(
    val maxGrains: Int = DEFAULT_GPU_GRAINS
) {
    var isInitialized = false
        private set

    var grainSsboId: Int = 0
        private set
    private var prevPosSsboId: Int = 0
    private var corrSsboId: Int = 0
    private var gridCellSsboId: Int = 0
    private var nextGrainSsboId: Int = 0
    private var heightTexId: Int = 0

    private var clearGridProgram = 0
    private var integrateProgram = 0
    private var buildGridProgram = 0
    private var collideProgram = 0
    private var applyPbdProgram = 0

    private var heightFieldSide = 128
    private var snareWaveRadius = -1f
    private var snareWaveStrength = 0f
    private var bassWaveDir = 1f

    fun init(initialHeights: FloatArray?, initialCavities: FloatArray?, fieldSide: Int): Boolean {
        if (!isComputeSupported()) return false

        clearGridProgram = createComputeProgram(CLEAR_GRID_COMPUTE_SHADER)
        integrateProgram = createComputeProgram(INTEGRATE_COMPUTE_SHADER)
        buildGridProgram = createComputeProgram(BUILD_GRID_COMPUTE_SHADER)
        collideProgram = createComputeProgram(COLLIDE_PBD_COMPUTE_SHADER)
        applyPbdProgram = createComputeProgram(APPLY_PBD_COMPUTE_SHADER)

        if (clearGridProgram == 0 ||
            integrateProgram == 0 ||
            buildGridProgram == 0 ||
            collideProgram == 0 ||
            applyPbdProgram == 0
        ) {
            release()
            return false
        }

        val ssbos = IntArray(5)
        GLES20.glGenBuffers(5, ssbos, 0)
        grainSsboId = ssbos[0]
        prevPosSsboId = ssbos[1]
        corrSsboId = ssbos[2]
        gridCellSsboId = ssbos[3]
        nextGrainSsboId = ssbos[4]

        if (ssbos.any { it == 0 }) {
            release()
            return false
        }

        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        heightTexId = tex[0]
        if (heightTexId == 0) {
            release()
            return false
        }

        val depthArr = initialHeights ?: FloatArray(fieldSide * fieldSide) { 0.5f }
        val cavityArr = initialCavities ?: FloatArray(fieldSide * fieldSide)
        uploadHeightField(depthArr, cavityArr, fieldSide)

        // Scatter all grains evenly over the entire image at startup
        val seedSim = SandPbdSimulation(maxGrains = maxGrains)
        seedSim.setHeightField(DepthHeightField(fieldSide, depthArr, cavityArr))
        seedSim.initializeSeedField(SandPhysicsParams(), fillRatio = 1.0f)

        val initFloatArr = FloatArray(maxGrains * SandPbdSimulation.FLOATS_PER_GRAIN)
        val initBuf = ByteBuffer.allocateDirect(initFloatArr.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        seedSim.packRenderBuffer(initFloatArr, initBuf)

        val grainBytes = maxGrains * SandPbdSimulation.BYTES_PER_GRAIN
        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, grainSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, grainBytes, initBuf, GLES20.GL_DYNAMIC_DRAW)

        val vec4Bytes = maxGrains * 16
        val prevBuf = ByteBuffer.allocateDirect(vec4Bytes).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in 0 until maxGrains) {
            prevBuf.put(seedSim.posX[i])
            prevBuf.put(seedSim.posY[i])
            prevBuf.put(seedSim.posZ[i])
            prevBuf.put(seedSim.radius[i])
        }
        prevBuf.position(0)
        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, prevPosSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, vec4Bytes, prevBuf, GLES20.GL_DYNAMIC_DRAW)

        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, corrSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, vec4Bytes, null, GLES20.GL_DYNAMIC_DRAW)

        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, gridCellSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, GRID_CELL_COUNT * 4, null, GLES20.GL_DYNAMIC_DRAW)

        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, nextGrainSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, maxGrains * 4, null, GLES20.GL_DYNAMIC_DRAW)
        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, 0)

        isInitialized = GLES20.glGetError() == GLES20.GL_NO_ERROR
        if (!isInitialized) {
            release()
        }
        return isInitialized
    }

    fun resetSand(
        params: SandPhysicsParams,
        heights: FloatArray?,
        cavities: FloatArray?,
        fieldSide: Int
    ) {
        if (!isInitialized || grainSsboId == 0 || prevPosSsboId == 0) return
        snareWaveRadius = -1f
        snareWaveStrength = 0f

        val safeSide = fieldSide.coerceAtLeast(16)
        val depthArr = heights ?: FloatArray(safeSide * safeSide) { 0.5f }
        val cavityArr = cavities ?: FloatArray(safeSide * safeSide)

        val seedSim = SandPbdSimulation(maxGrains = maxGrains)
        seedSim.setHeightField(DepthHeightField(safeSide, depthArr, cavityArr))
        seedSim.initializeSeedField(params, fillRatio = 1.0f)

        val initFloatArr = FloatArray(maxGrains * SandPbdSimulation.FLOATS_PER_GRAIN)
        val initBuf = ByteBuffer.allocateDirect(initFloatArr.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        seedSim.packRenderBuffer(initFloatArr, initBuf)

        val vec4Bytes = maxGrains * 16
        val prevBuf = ByteBuffer.allocateDirect(vec4Bytes).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in 0 until maxGrains) {
            prevBuf.put(seedSim.posX[i])
            prevBuf.put(seedSim.posY[i])
            prevBuf.put(seedSim.posZ[i])
            prevBuf.put(seedSim.radius[i])
        }
        prevBuf.position(0)

        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, grainSsboId)
        GLES20.glBufferSubData(GLES31.GL_SHADER_STORAGE_BUFFER, 0, maxGrains * SandPbdSimulation.BYTES_PER_GRAIN, initBuf)
        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, prevPosSsboId)
        GLES20.glBufferSubData(GLES31.GL_SHADER_STORAGE_BUFFER, 0, vec4Bytes, prevBuf)
        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, 0)
    }

    fun uploadHeightField(heights: FloatArray, cavities: FloatArray, side: Int) {
        if (heightTexId == 0 || side <= 1 || heights.size < side * side) return
        heightFieldSide = side
        val rgba = ByteBuffer.allocateDirect(side * side * 4).order(ByteOrder.nativeOrder())
        val hasCavities = cavities.size >= side * side
        for (i in 0 until side * side) {
            val v16 = (heights[i].coerceIn(0f, 1f) * 65535f).toInt().coerceIn(0, 65535)
            val cav8 = if (hasCavities) (cavities[i].coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255) else 0
            rgba.put(((v16 ushr 8) and 0xFF).toByte())
            rgba.put((v16 and 0xFF).toByte())
            rgba.put(cav8.toByte())
            rgba.put(0xFF.toByte())
        }
        rgba.position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, heightTexId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, side, side, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, rgba)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    fun triggerSnareShockwave(strength: Float, intensity: Float) {
        snareWaveRadius = 0.01f
        snareWaveStrength = (strength * intensity).coerceIn(0f, 2.5f)
    }

    fun stepFixed(
        dtSec: Float,
        params: SandPhysicsParams,
        kickStrength: Float
    ) {
        if (!isInitialized) return
        val dt = dtSec.coerceIn(0.004f, 0.025f)

        var activeRingR = -1f
        var activeRingStrength = 0f
        if (snareWaveRadius > 0f && snareWaveStrength > 0.01f) {
            activeRingR = snareWaveRadius
            activeRingStrength = snareWaveStrength
            snareWaveRadius += dt * 1.85f
            snareWaveStrength *= 0.94f
            if (snareWaveRadius > 1.75f || snareWaveStrength <= 0.02f) {
                snareWaveRadius = -1f
                snareWaveStrength = 0f
            }
        }

        // Bind SSBOs across bindings 0..4
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 0, grainSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 1, prevPosSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 2, corrSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 3, gridCellSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 4, nextGrainSsboId)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, heightTexId)

        val grainGroups = (maxGrains + WORKGROUP_SIZE - 1) / WORKGROUP_SIZE
        val gridGroups = (GRID_CELL_COUNT + WORKGROUP_SIZE - 1) / WORKGROUP_SIZE

        val kickActive = kickStrength * params.intensity
        val waveDirNow = bassWaveDir
        if (kickActive > 0.01f && params.bassPulseEnabled && params.bassPulseMode == SandBassPulseMode.WAVE) {
            bassWaveDir = -bassWaveDir
        }

        // 1. Integrate + cavity shielding + 3D surface normal collision + solid walls or side outflow
        GLES20.glUseProgram(integrateProgram)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uDt"), dt)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uDepthStrength"), params.depthStrength)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(integrateProgram, "uPlaneScale"), params.planeScale, params.planeScaleY)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(integrateProgram, "uGravity"), params.gravityX, params.gravityY, params.gravityZ)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uWeight"), params.weight)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uThickness"), params.thickness)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(integrateProgram, "uMaxGrains"), maxGrains)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(integrateProgram, "uHeightSide"), heightFieldSide)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(integrateProgram, "uHeightTex"), 1)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uKickImpulse"), kickActive)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uSnareRingR"), activeRingR)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uSnareStrength"), activeRingStrength)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(integrateProgram, "uSideEmissionOnly"), if (params.sideEmissionOnly) 1 else 0)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(integrateProgram, "uBassPulseEnabled"), if (params.bassPulseEnabled) 1 else 0)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(integrateProgram, "uBassPulseMode"), params.bassPulseMode.ordinal)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uBassPulseStrength"), params.bassPulseStrength.coerceIn(0.2f, 2.0f))
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uBassWaveDir"), waveDirNow)
        GLES31.glDispatchCompute(grainGroups, 1, 1)
        GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)

        // 2. PBD Spatial-Hash Neighbor Collision iterations (2 Jacobi iterations)
        repeat(2) {
            GLES20.glUseProgram(clearGridProgram)
            GLES31.glDispatchCompute(gridGroups, 1, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)

            GLES20.glUseProgram(buildGridProgram)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(buildGridProgram, "uMaxGrains"), maxGrains)
            GLES31.glDispatchCompute(grainGroups, 1, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)

            GLES20.glUseProgram(collideProgram)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(collideProgram, "uPlaneScale"), params.planeScale, params.planeScaleY)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(collideProgram, "uThickness"), params.thickness)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(collideProgram, "uMaxGrains"), maxGrains)
            GLES31.glDispatchCompute(grainGroups, 1, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)

            GLES20.glUseProgram(applyPbdProgram)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(applyPbdProgram, "uDt"), dt)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(applyPbdProgram, "uDepthStrength"), params.depthStrength)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(applyPbdProgram, "uPlaneScale"), params.planeScale, params.planeScaleY)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(applyPbdProgram, "uMaxGrains"), maxGrains)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(applyPbdProgram, "uHeightSide"), heightFieldSide)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(applyPbdProgram, "uHeightTex"), 1)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(applyPbdProgram, "uSideEmissionOnly"), if (params.sideEmissionOnly) 1 else 0)
            GLES31.glDispatchCompute(grainGroups, 1, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT or GLES31.GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT)
        }

        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    fun release() {
        isInitialized = false
        val bufs = intArrayOf(grainSsboId, prevPosSsboId, corrSsboId, gridCellSsboId, nextGrainSsboId)
            .filter { it != 0 }.toIntArray()
        if (bufs.isNotEmpty()) GLES20.glDeleteBuffers(bufs.size, bufs, 0)
        grainSsboId = 0
        prevPosSsboId = 0
        corrSsboId = 0
        gridCellSsboId = 0
        nextGrainSsboId = 0

        if (heightTexId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(heightTexId), 0)
            heightTexId = 0
        }

        intArrayOf(clearGridProgram, integrateProgram, buildGridProgram, collideProgram, applyPbdProgram)
            .filter { it != 0 }
            .forEach { GLES20.glDeleteProgram(it) }
        clearGridProgram = 0
        integrateProgram = 0
        buildGridProgram = 0
        collideProgram = 0
        applyPbdProgram = 0
    }

    private fun isComputeSupported(): Boolean {
        val major = IntArray(1)
        val minor = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAJOR_VERSION, major, 0)
        GLES30.glGetIntegerv(GLES30.GL_MINOR_VERSION, minor, 0)
        if (GLES20.glGetError() != GLES20.GL_NO_ERROR) return false
        return major[0] > 3 || (major[0] == 3 && minor[0] >= 1)
    }

    private fun createComputeProgram(source: String): Int {
        val cs = GLES20.glCreateShader(GLES31.GL_COMPUTE_SHADER)
        if (cs == 0) return 0
        GLES20.glShaderSource(cs, source)
        GLES20.glCompileShader(cs)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(cs, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            GLES20.glDeleteShader(cs)
            return 0
        }
        val prog = GLES20.glCreateProgram()
        if (prog == 0) {
            GLES20.glDeleteShader(cs)
            return 0
        }
        GLES20.glAttachShader(prog, cs)
        GLES20.glLinkProgram(prog)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0)
        GLES20.glDeleteShader(cs)
        if (linked[0] == 0) {
            GLES20.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    companion object {
        const val DEFAULT_GPU_GRAINS = 20_000
        private const val WORKGROUP_SIZE = 128
        private const val GRID_DIM = 64
        private const val GRID_CELL_COUNT = GRID_DIM * GRID_DIM

        private const val HEIGHT_SAMPLER_GLSL = """
            vec2 sampleHeightAndCavity(sampler2D tex, int side, float nx, float ny) {
                float u = clamp(nx * 0.5 + 0.5, 0.0, 1.0);
                float v = clamp(0.5 - ny * 0.5, 0.0, 1.0);
                float fx = u * float(side - 1);
                float fy = v * float(side - 1);
                int x0 = clamp(int(fx), 0, side - 1);
                int y0 = clamp(int(fy), 0, side - 1);
                int x1 = min(x0 + 1, side - 1);
                int y1 = min(y0 + 1, side - 1);
                float tx = fx - float(x0);
                float ty = fy - float(y0);

                vec4 c00 = texelFetch(tex, ivec2(x0, y0), 0);
                vec4 c10 = texelFetch(tex, ivec2(x1, y0), 0);
                vec4 c01 = texelFetch(tex, ivec2(x0, y1), 0);
                vec4 c11 = texelFetch(tex, ivec2(x1, y1), 0);
                float h00 = (c00.r * 65280.0 + c00.g * 255.0) / 65535.0;
                float h10 = (c10.r * 65280.0 + c10.g * 255.0) / 65535.0;
                float h01 = (c01.r * 65280.0 + c01.g * 255.0) / 65535.0;
                float h11 = (c11.r * 65280.0 + c11.g * 255.0) / 65535.0;
                float hTop = mix(h00, h10, tx);
                float hBot = mix(h01, h11, tx);
                float h = mix(hTop, hBot, ty);

                float cavTop = mix(c00.b, c10.b, tx);
                float cavBot = mix(c01.b, c11.b, tx);
                float cav = clamp(mix(cavTop, cavBot, ty), 0.0, 1.0);
                return vec2(h, cav);
            }
        """

        private const val CLEAR_GRID_COMPUTE_SHADER = """#version 310 es
            layout(local_size_x = 128) in;
            layout(std430, binding = 3) buffer CellHeads { int cellHead[]; };
            void main() {
                uint idx = gl_GlobalInvocationID.x;
                if (idx < 4096u) {
                    cellHead[idx] = -1;
                }
            }
        """

        private const val INTEGRATE_COMPUTE_SHADER = """#version 310 es
            layout(local_size_x = 128) in;
            struct Grain {
                vec4 posRadius;
                vec4 velGlow;
                vec4 meta;
            };
            layout(std430, binding = 0) buffer Grains { Grain grains[]; };
            layout(std430, binding = 1) buffer PrevPos { vec4 prevPos[]; };

            uniform float uDt;
            uniform float uDepthStrength;
            uniform vec2 uPlaneScale;
            uniform vec3 uGravity;
            uniform float uWeight;
            uniform float uThickness;
            uniform int uMaxGrains;
            uniform int uHeightSide;
            uniform sampler2D uHeightTex;
            uniform float uKickImpulse;
            uniform float uSnareRingR;
            uniform float uSnareStrength;
            uniform int uSideEmissionOnly;
            uniform int uBassPulseEnabled;
            uniform int uBassPulseMode;
            uniform float uBassPulseStrength;
            uniform float uBassWaveDir;

            $HEIGHT_SAMPLER_GLSL

            void main() {
                uint idx = gl_GlobalInvocationID.x;
                if (idx >= uint(uMaxGrains)) return;

                Grain g = grains[idx];
                if (g.meta.z < 0.5) return;

                vec2 effPlane = max(vec2(0.1), uPlaneScale);
                vec2 invPlane = 1.0 / effPlane;
                float gravAccel = 3.25 * uWeight;

                prevPos[idx] = g.posRadius;
                g.velGlow.w = max(0.0, g.velGlow.w - uDt * 2.8);

                bool sideMode = (uSideEmissionOnly > 0);
                bool detachedSide = sideMode && abs(g.posRadius.x) >= 0.99;
                float sideSign = (g.posRadius.x < 0.0) ? -1.0 : 1.0;

                vec2 hc = sampleHeightAndCavity(
                    uHeightTex,
                    uHeightSide,
                    clamp(g.posRadius.x, -1.0, 1.0),
                    clamp(g.posRadius.y, -1.0, 1.0)
                );
                float surfZ = hc.x * uDepthStrength * 0.58;
                float cavity = detachedSide ? 0.0 : hc.y;
                g.meta.w = surfZ;

                float tiltShield = 1.0 - cavity * 0.82;
                vec3 effGrav = detachedSide
                    ? vec3(uGravity.x * 0.35, uGravity.y * 0.35, uGravity.z * 0.10) * gravAccel
                    : vec3(uGravity.x * tiltShield, uGravity.y * tiltShield, uGravity.z) * gravAccel;

                float damp = detachedSide ? 0.968 : 0.986;
                vec3 vel = g.velGlow.xyz * damp + effGrav * uDt;

                if (sideMode) {
                    float sepAccel = (0.48 + 0.38 * g.meta.x) * uWeight;
                    vel.x += sideSign * sepAccel * uDt;
                    vel.y += sin(g.posRadius.y * 4.5 + g.meta.y * 6.2831) * 0.14 * uDt;
                }

                if (uKickImpulse > 0.01) {
                    float cavityScale = clamp((1.0 - cavity * 0.84) + max(0.0, uKickImpulse - 0.85) * 0.35, 0.10, 1.0);
                    float variance = 0.72 + g.meta.y * 0.56;
                    if (uBassPulseEnabled == 0) {
                        // Default kick: small hop straight up, zero sideways push
                        vel.z += 0.34 * uKickImpulse * variance * cavityScale;
                    } else {
                        float pulse = clamp(uKickImpulse * uBassPulseStrength, 0.0, 3.0);
                        float dist = max(0.04, length(g.posRadius.xy));
                        vec2 dir = g.posRadius.xy / dist;
                        if (uBassPulseMode == 0) {
                            // Ripple: outward radial burst from center
                            float falloff = clamp(1.15 - dist * 0.42, 0.45, 1.15);
                            float push = 0.92 * pulse * falloff * variance * cavityScale;
                            vel.x += dir.x * push;
                            vel.y += dir.y * push;
                            vel.z += 0.38 * pulse * variance * cavityScale;
                            g.velGlow.w = max(g.velGlow.w, clamp(0.65 * falloff, 0.0, 1.0));
                        } else if (uBassPulseMode == 1) {
                            // Wave: alternating horizontal surge wave across image
                            float crest = 0.75 + 0.35 * sin(g.posRadius.y * 4.5 + g.meta.x * 3.14159);
                            vel.x += uBassWaveDir * 1.12 * pulse * crest * cavityScale;
                            vel.y += 0.22 * cos(g.posRadius.x * 4.0 + g.meta.y * 2.5) * pulse * cavityScale;
                            vel.z += 0.30 * pulse * variance * cavityScale;
                            g.velGlow.w = max(g.velGlow.w, clamp(0.50 * crest, 0.0, 1.0));
                        } else {
                            // Swirl: tangential vortex + scatter + hop
                            vec2 tangent = vec2(-dir.y, dir.x);
                            float scatter = 0.52 * pulse * variance * cavityScale;
                            vel.x += tangent.x * 0.98 * pulse * cavityScale + (g.meta.x - 0.5) * scatter;
                            vel.y += tangent.y * 0.98 * pulse * cavityScale + (g.meta.y - 0.5) * scatter;
                            vel.z += 0.50 * pulse * variance * cavityScale;
                            g.velGlow.w = max(g.velGlow.w, 0.72);
                        }
                    }
                }

                if (uSnareRingR > 0.0 && uSnareStrength > 0.01) {
                    vec2 wxy = g.posRadius.xy * effPlane;
                    float dist = max(0.0001, length(wxy));
                    float dR = abs(dist - uSnareRingR);
                    if (dR < 0.12) {
                        float band = 1.0 - dR / 0.12;
                        float snareCavityScale = clamp(1.0 - cavity * 0.86, 0.10, 1.0);
                        float shock = band * uSnareStrength * 0.80 * snareCavityScale;
                        // Snare: ripple lifts grains upward without pushing them outward
                        vel.z += shock * 0.34;
                        g.velGlow.w = max(g.velGlow.w, band * snareCavityScale);
                    }
                }

                float eps = 2.0 / float(max(16, uHeightSide));
                float clampedPx = clamp(g.posRadius.x, -1.0, 1.0);
                float clampedPy = clamp(g.posRadius.y, -1.0, 1.0);
                float hL = sampleHeightAndCavity(uHeightTex, uHeightSide, clampedPx - eps, clampedPy).x * uDepthStrength * 0.58;
                float hR = sampleHeightAndCavity(uHeightTex, uHeightSide, clampedPx + eps, clampedPy).x * uDepthStrength * 0.58;
                float hD = sampleHeightAndCavity(uHeightTex, uHeightSide, clampedPx, clampedPy - eps).x * uDepthStrength * 0.58;
                float hU = sampleHeightAndCavity(uHeightTex, uHeightSide, clampedPx, clampedPy + eps).x * uDepthStrength * 0.58;
                vec2 wStep = max(vec2(0.0001), 2.0 * eps * effPlane);
                vec3 surfN = normalize(vec3(-(hR - hL) / wStep.x, -(hU - hD) / wStep.y, 1.0));

                g.posRadius.x += vel.x * invPlane.x * uDt;
                g.posRadius.y += vel.y * invPlane.y * uDt;
                g.posRadius.z += vel.z * uDt;

                if (!detachedSide) {
                    // Resolve surface collision along 3D surface normal N
                    float signedDist = (g.posRadius.z - surfZ) * surfN.z;
                    if (signedDist <= g.posRadius.w) {
                        float pen = g.posRadius.w - signedDist;
                        g.posRadius.x += surfN.x * pen * invPlane.x;
                        g.posRadius.y += surfN.y * pen * invPlane.y;
                        g.posRadius.z += surfN.z * pen;

                        vec3 deltaW = vec3(
                            (g.posRadius.x - prevPos[idx].x) * effPlane.x,
                            (g.posRadius.y - prevPos[idx].y) * effPlane.y,
                            g.posRadius.z - prevPos[idx].z
                        );
                        vec3 tanD = deltaW - dot(deltaW, surfN) * surfN;
                        float tanMag = length(tanD);

                        float normalGrav = max(0.05, -dot(effGrav, surfN));
                        float normalDisp = max(normalGrav * uDt * uDt, pen);
                        float muS = clamp(0.36 * uThickness, 0.08, 1.05) * (1.0 + cavity * 2.8);
                        float muD = clamp(0.22 * uThickness, 0.05, 0.80) * (1.0 + cavity * 2.4);

                        if (tanMag > 1e-6) {
                            if (!sideMode && tanMag <= muS * normalDisp) {
                                g.posRadius.xyz = prevPos[idx].xyz;
                                float prevSigned = (g.posRadius.z - surfZ) * surfN.z;
                                if (prevSigned < g.posRadius.w) {
                                    g.posRadius.z = surfZ + g.posRadius.w / max(0.25, surfN.z);
                                }
                            } else {
                                float slipScale = max(0.0, 1.0 - (muD * normalDisp) / tanMag);
                                g.posRadius.x = prevPos[idx].x + tanD.x * slipScale * invPlane.x;
                                g.posRadius.y = prevPos[idx].y + tanD.y * slipScale * invPlane.y;
                                g.posRadius.z = prevPos[idx].z + tanD.z * slipScale;
                            }
                        }
                    }
                }

                if (!sideMode) {
                    // Solid walls at [-0.98, 0.98]
                    g.posRadius.xy = clamp(g.posRadius.xy, vec2(-0.98), vec2(0.98));
                }
                grains[idx] = g;
            }
        """

        private const val BUILD_GRID_COMPUTE_SHADER = """#version 310 es
            layout(local_size_x = 128) in;
            struct Grain {
                vec4 posRadius;
                vec4 velGlow;
                vec4 meta;
            };
            layout(std430, binding = 0) buffer Grains { Grain grains[]; };
            layout(std430, binding = 3) buffer CellHeads { int cellHead[]; };
            layout(std430, binding = 4) buffer NextGrain { int nextGrain[]; };

            uniform int uMaxGrains;

            void main() {
                uint idx = gl_GlobalInvocationID.x;
                if (idx >= uint(uMaxGrains)) return;
                Grain g = grains[idx];
                if (g.meta.z < 0.5) {
                    nextGrain[idx] = -1;
                    return;
                }
                int cx = clamp(int((g.posRadius.x + 1.65) * (64.0 / 3.3)), 0, 63);
                int cy = clamp(int((g.posRadius.y + 1.65) * (64.0 / 3.3)), 0, 63);
                int cell = cy * 64 + cx;
                nextGrain[idx] = atomicExchange(cellHead[cell], int(idx));
            }
        """

        private const val COLLIDE_PBD_COMPUTE_SHADER = """#version 310 es
            layout(local_size_x = 128) in;
            struct Grain {
                vec4 posRadius;
                vec4 velGlow;
                vec4 meta;
            };
            layout(std430, binding = 0) buffer Grains { Grain grains[]; };
            layout(std430, binding = 1) buffer PrevPos { vec4 prevPos[]; };
            layout(std430, binding = 2) buffer Corrections { vec4 corr[]; };
            layout(std430, binding = 3) buffer CellHeads { int cellHead[]; };
            layout(std430, binding = 4) buffer NextGrain { int nextGrain[]; };

            uniform vec2 uPlaneScale;
            uniform float uThickness;
            uniform int uMaxGrains;

            void main() {
                uint idx = gl_GlobalInvocationID.x;
                if (idx >= uint(uMaxGrains)) return;
                Grain g = grains[idx];
                if (g.meta.z < 0.5) {
                    corr[idx] = vec4(0.0);
                    return;
                }

                vec2 effPlane = max(vec2(0.1), uPlaneScale);
                vec2 invPlane = 1.0 / effPlane;
                float muS = clamp(0.36 * uThickness, 0.08, 1.05);
                float muD = clamp(0.22 * uThickness, 0.05, 0.80);

                int cx = clamp(int((g.posRadius.x + 1.65) * (64.0 / 3.3)), 0, 63);
                int cy = clamp(int((g.posRadius.y + 1.65) * (64.0 / 3.3)), 0, 63);

                vec3 totalCorr = vec3(0.0);
                float count = 0.0;
                vec3 pPrev = prevPos[idx].xyz;

                for (int dy = -1; dy <= 1; dy++) {
                    int ny = cy + dy;
                    if (ny < 0 || ny >= 64) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = cx + dx;
                        if (nx < 0 || nx >= 64) continue;
                        int j = cellHead[ny * 64 + nx];
                        int visited = 0;
                        while (j >= 0 && visited < 16) {
                            visited++;
                            if (uint(j) != idx) {
                                Grain o = grains[j];
                                if (o.meta.z > 0.5) {
                                    vec3 dW = vec3(
                                        (g.posRadius.x - o.posRadius.x) * effPlane.x,
                                        (g.posRadius.y - o.posRadius.y) * effPlane.y,
                                        g.posRadius.z - o.posRadius.z
                                    );
                                    float minD = g.posRadius.w + o.posRadius.w;
                                    float distSq = dot(dW, dW);
                                    if (distSq < minD * minD) {
                                        float dist = sqrt(distSq);
                                        vec3 n = dist > 1e-5
                                            ? dW / dist
                                            : normalize(vec3(g.meta.x - 0.5, g.meta.y - 0.5, 0.8));
                                        float pen = dist > 1e-5 ? (minD - dist) : (minD * 0.5);
                                        vec3 push = n * (pen * 0.42);

                                        vec3 oPrev = prevPos[j].xyz;
                                        vec3 rel = vec3(
                                            ((g.posRadius.x - pPrev.x) - (o.posRadius.x - oPrev.x)) * effPlane.x,
                                            ((g.posRadius.y - pPrev.y) - (o.posRadius.y - oPrev.y)) * effPlane.y,
                                            (g.posRadius.z - pPrev.z) - (o.posRadius.z - oPrev.z)
                                        );
                                        vec3 tanD = rel - dot(rel, n) * n;
                                        float tanLen = length(tanD);
                                        if (tanLen > 1e-6) {
                                            float fric = (tanLen <= muS * pen)
                                                ? 0.42
                                                : min(0.38, (muD * pen) / tanLen);
                                            push -= tanD * fric;
                                        }

                                        totalCorr += vec3(push.x * invPlane.x, push.y * invPlane.y, push.z);
                                        count += 1.0;
                                    }
                                }
                            }
                            j = nextGrain[j];
                        }
                    }
                }

                corr[idx] = count > 0.5 ? vec4(totalCorr / min(count, 4.0), 0.0) : vec4(0.0);
            }
        """

        private const val APPLY_PBD_COMPUTE_SHADER = """#version 310 es
            layout(local_size_x = 128) in;
            struct Grain {
                vec4 posRadius;
                vec4 velGlow;
                vec4 meta;
            };
            layout(std430, binding = 0) buffer Grains { Grain grains[]; };
            layout(std430, binding = 1) buffer PrevPos { vec4 prevPos[]; };
            layout(std430, binding = 2) buffer Corrections { vec4 corr[]; };

            uniform float uDt;
            uniform float uDepthStrength;
            uniform vec2 uPlaneScale;
            uniform int uMaxGrains;
            uniform int uHeightSide;
            uniform sampler2D uHeightTex;
            uniform int uSideEmissionOnly;

            $HEIGHT_SAMPLER_GLSL

            void main() {
                uint idx = gl_GlobalInvocationID.x;
                if (idx >= uint(uMaxGrains)) return;
                Grain g = grains[idx];
                if (g.meta.z < 0.5) return;

                vec2 effPlane = max(vec2(0.1), uPlaneScale);
                g.posRadius.xyz += corr[idx].xyz;

                if (uSideEmissionOnly > 0) {
                    float sideSign = (g.posRadius.x < 0.0) ? -1.0 : 1.0;
                    if (abs(g.posRadius.x) > 1.62 || abs(g.posRadius.y) > 1.25 || g.posRadius.z < -0.5 || g.posRadius.z > 1.8) {
                        float rx = sideSign * (0.86 + g.meta.x * 0.14);
                        float ry = (fract(sin(float(idx) * 12.9898 + g.meta.y * 78.233) * 43758.5453) * 2.0 - 1.0) * 0.96;
                        float gz = sampleHeightAndCavity(uHeightTex, uHeightSide, clamp(rx, -1.0, 1.0), ry).x * uDepthStrength * 0.58;
                        g.posRadius.x = rx;
                        g.posRadius.y = ry;
                        g.posRadius.z = gz + g.posRadius.w;
                        g.meta.w = gz;
                        g.velGlow.xyz = vec3(sideSign * (0.05 + g.meta.y * 0.06), 0.0, 0.0);
                        prevPos[idx] = g.posRadius;
                        grains[idx] = g;
                        return;
                    }
                    if (abs(g.posRadius.x) < 0.99) {
                        float surfZ = sampleHeightAndCavity(uHeightTex, uHeightSide, clamp(g.posRadius.x, -1.0, 1.0), clamp(g.posRadius.y, -1.0, 1.0)).x * uDepthStrength * 0.58;
                        g.meta.w = surfZ;
                        float minZ = surfZ + g.posRadius.w;
                        if (g.posRadius.z < minZ) {
                            g.posRadius.z = minZ;
                        }
                    }
                    float invDt = 1.0 / max(0.004, uDt);
                    vec3 pPrev = prevPos[idx].xyz;
                    vec3 newVel = vec3(
                        (g.posRadius.x - pPrev.x) * effPlane.x * invDt,
                        (g.posRadius.y - pPrev.y) * effPlane.y * invDt,
                        (g.posRadius.z - pPrev.z) * invDt
                    );
                    g.velGlow.xyz = clamp(newVel, vec3(-4.5), vec3(4.5));
                    grains[idx] = g;
                    return;
                }

                g.posRadius.xy = clamp(g.posRadius.xy, vec2(-0.98), vec2(0.98));

                float surfZ = sampleHeightAndCavity(uHeightTex, uHeightSide, g.posRadius.x, g.posRadius.y).x * uDepthStrength * 0.58;
                g.meta.w = surfZ;
                float minZ = surfZ + g.posRadius.w;
                if (g.posRadius.z < minZ) {
                    g.posRadius.z = minZ;
                }

                float invDt = 1.0 / max(0.004, uDt);
                vec3 pPrev = prevPos[idx].xyz;
                vec3 newVel = vec3(
                    (g.posRadius.x - pPrev.x) * effPlane.x * invDt,
                    (g.posRadius.y - pPrev.y) * effPlane.y * invDt,
                    (g.posRadius.z - pPrev.z) * invDt
                );
                float wallEps = 0.00005;
                if (g.posRadius.x <= -0.98 + wallEps && newVel.x < 0.0) newVel.x = 0.0;
                if (g.posRadius.x >= 0.98 - wallEps && newVel.x > 0.0) newVel.x = 0.0;
                if (g.posRadius.y <= -0.98 + wallEps && newVel.y < 0.0) newVel.y = 0.0;
                if (g.posRadius.y >= 0.98 - wallEps && newVel.y > 0.0) newVel.y = 0.0;

                g.velGlow.xyz = clamp(newVel, vec3(-4.5), vec3(4.5));
                grains[idx] = g;
            }
        """
    }
}
