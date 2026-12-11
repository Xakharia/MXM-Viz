package com.example.ui.visualizer

import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLES31
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * OpenGL ES 3.1+ Compute Shader PBD Sand simulator (~20,000 grains on GPU).
 * Uses SSBOs for particles + lock-free atomic spatial-hash linked grid + Jacobi PBD solver
 * with heightfield support, static/dynamic Coulomb friction (30-35 deg repose),
 * edge spill-out, thin top refill stream, Kick bounce, and Snare shockwave ring.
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
    private var activeCountSsboId: Int = 0
    private var heightTexId: Int = 0

    private var clearGridProgram = 0
    private var integrateProgram = 0
    private var buildGridProgram = 0
    private var collideProgram = 0
    private var applyPbdProgram = 0

    private var heightFieldSide = 128
    private var activeGrainEstimate = (maxGrains * 0.90f).toInt()
    private var snareWaveRadius = -1f
    private var snareWaveStrength = 0f
    private var refillPhaseCounter = 1
    private var simInitSeeded = false

    private val countScratch = IntArray(1)
    private val zeroCountBuf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer()

    fun init(initialDepthField: FloatArray?, fieldSide: Int): Boolean {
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

        val ssbos = IntArray(6)
        GLES20.glGenBuffers(6, ssbos, 0)
        grainSsboId = ssbos[0]
        prevPosSsboId = ssbos[1]
        corrSsboId = ssbos[2]
        gridCellSsboId = ssbos[3]
        nextGrainSsboId = ssbos[4]
        activeCountSsboId = ssbos[5]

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

        val depthArr = initialDepthField ?: FloatArray(fieldSide * fieldSide) { 0.5f }
        uploadHeightField(depthArr, fieldSide)

        // Seed initial ~90% field using the deterministic SandPbdSimulation initializer
        val seedSim = SandPbdSimulation(maxGrains = maxGrains)
        seedSim.setHeightField(DepthHeightField(fieldSide, depthArr))
        seedSim.initializeSeedField(SandPhysicsParams(), fillRatio = 0.90f)
        activeGrainEstimate = seedSim.activeOnStageCount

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

        zeroCountBuf.put(0, activeGrainEstimate)
        zeroCountBuf.position(0)
        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, activeCountSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, 4, zeroCountBuf, GLES20.GL_DYNAMIC_DRAW)
        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, 0)

        simInitSeeded = true
        isInitialized = GLES20.glGetError() == GLES20.GL_NO_ERROR
        if (!isInitialized) {
            release()
        }
        return isInitialized
    }

    fun uploadHeightField(heights: FloatArray, side: Int) {
        if (heightTexId == 0 || side <= 1 || heights.size < side * side) return
        heightFieldSide = side
        val rgba = ByteBuffer.allocateDirect(side * side * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until side * side) {
            val v16 = (heights[i].coerceIn(0f, 1f) * 65535f).toInt().coerceIn(0, 65535)
            rgba.put(((v16 ushr 8) and 0xFF).toByte())
            rgba.put((v16 and 0xFF).toByte())
            rgba.put(0)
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
        activeBudgetRatio: Float,
        kickStrength: Float
    ) {
        if (!isInitialized) return
        val dt = dtSec.coerceIn(0.004f, 0.025f)
        val simLimit = (maxGrains * activeBudgetRatio.coerceIn(0.15f, 1.0f)).toInt().coerceIn(512, maxGrains)
        val targetGrains = (simLimit * (params.amount.coerceIn(0.1f, 1.5f) / 1.15f).coerceIn(0.08f, 1.0f))
            .toInt()
            .coerceIn(64, simLimit)

        val needCount = (targetGrains - activeGrainEstimate).coerceAtLeast(0)
        val spawnPerSec = (simLimit * 0.036f) * params.refillSpeed.coerceIn(0f, 6f)
        val poolCount = (simLimit - activeGrainEstimate).coerceAtLeast(1)
        val spawnProb = if (needCount > 0 && params.refillSpeed > 0.001f) {
            ((spawnPerSec * dt) / poolCount.toFloat()).coerceIn(0f, 0.35f)
        } else 0f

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

        // Bind SSBOs across bindings 0..5
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 0, grainSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 1, prevPosSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 2, corrSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 3, gridCellSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 4, nextGrainSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 5, activeCountSsboId)

        // Reset GPU atomic active counter before integrate pass
        zeroCountBuf.put(0, 0)
        zeroCountBuf.position(0)
        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, activeCountSsboId)
        GLES20.glBufferSubData(GLES31.GL_SHADER_STORAGE_BUFFER, 0, 4, zeroCountBuf)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, heightTexId)

        val grainGroups = (maxGrains + WORKGROUP_SIZE - 1) / WORKGROUP_SIZE
        val gridGroups = (GRID_CELL_COUNT + WORKGROUP_SIZE - 1) / WORKGROUP_SIZE

        refillPhaseCounter++

        // 1. Integrate + refill + floor surface friction + edge spill
        GLES20.glUseProgram(integrateProgram)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uDt"), dt)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uDepthStrength"), params.depthStrength)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uPlaneScale"), params.planeScale)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(integrateProgram, "uBounds"), params.boundX, params.boundY)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(integrateProgram, "uGravity"), params.gravityX, params.gravityY, params.gravityZ)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uWeight"), params.weight)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uThickness"), params.thickness)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(integrateProgram, "uSimLimit"), simLimit)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(integrateProgram, "uMaxGrains"), maxGrains)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(integrateProgram, "uHeightSide"), heightFieldSide)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(integrateProgram, "uHeightTex"), 1)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uSpawnProb"), spawnProb)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(integrateProgram, "uStepSeed"), refillPhaseCounter)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uKickImpulse"), kickStrength * params.intensity)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uSnareRingR"), activeRingR)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(integrateProgram, "uSnareStrength"), activeRingStrength)
        GLES31.glDispatchCompute(grainGroups, 1, 1)
        GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)

        // Estimate active grain count without stalling every step (every 8th step or approx)
        if (refillPhaseCounter % 8 == 0) {
            val mapped = GLES30.glMapBufferRange(
                GLES31.GL_SHADER_STORAGE_BUFFER,
                0,
                4,
                GLES30.GL_MAP_READ_BIT
            ) as? ByteBuffer
            if (mapped != null) {
                activeGrainEstimate = mapped.order(ByteOrder.nativeOrder()).getInt(0).coerceIn(0, maxGrains)
                GLES30.glUnmapBuffer(GLES31.GL_SHADER_STORAGE_BUFFER)
            }
        }
        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, 0)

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
            GLES20.glUniform1f(GLES20.glGetUniformLocation(collideProgram, "uPlaneScale"), params.planeScale)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(collideProgram, "uThickness"), params.thickness)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(collideProgram, "uMaxGrains"), maxGrains)
            GLES31.glDispatchCompute(grainGroups, 1, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)

            GLES20.glUseProgram(applyPbdProgram)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(applyPbdProgram, "uDt"), dt)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(applyPbdProgram, "uDepthStrength"), params.depthStrength)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(applyPbdProgram, "uPlaneScale"), params.planeScale)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(applyPbdProgram, "uMaxGrains"), maxGrains)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(applyPbdProgram, "uHeightSide"), heightFieldSide)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(applyPbdProgram, "uHeightTex"), 1)
            GLES31.glDispatchCompute(grainGroups, 1, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT or GLES31.GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT)
        }

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    fun release() {
        isInitialized = false
        val bufs = intArrayOf(grainSsboId, prevPosSsboId, corrSsboId, gridCellSsboId, nextGrainSsboId, activeCountSsboId)
            .filter { it != 0 }.toIntArray()
        if (bufs.isNotEmpty()) GLES20.glDeleteBuffers(bufs.size, bufs, 0)
        grainSsboId = 0
        prevPosSsboId = 0
        corrSsboId = 0
        gridCellSsboId = 0
        nextGrainSsboId = 0
        activeCountSsboId = 0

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
            float sampleHeight16(sampler2D tex, int side, float nx, float ny) {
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
                float h00 = (c00.r * 255.0 + c00.g) / 256.0;
                float h10 = (c10.r * 255.0 + c10.g) / 256.0;
                float h01 = (c01.r * 255.0 + c01.g) / 256.0;
                float h11 = (c11.r * 255.0 + c11.g) / 256.0;
                float top = mix(h00, h10, tx);
                float bot = mix(h01, h11, tx);
                return mix(top, bot, ty);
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
            layout(std430, binding = 5) buffer ActiveCount { int activeCounter[]; };

            uniform float uDt;
            uniform float uDepthStrength;
            uniform float uPlaneScale;
            uniform vec2 uBounds;
            uniform vec3 uGravity;
            uniform float uWeight;
            uniform float uThickness;
            uniform int uSimLimit;
            uniform int uMaxGrains;
            uniform int uHeightSide;
            uniform sampler2D uHeightTex;
            uniform float uSpawnProb;
            uniform int uStepSeed;
            uniform float uKickImpulse;
            uniform float uSnareRingR;
            uniform float uSnareStrength;

            $HEIGHT_SAMPLER_GLSL

            float rand01(uint id, int salt) {
                uint n = id * 374761393u + uint(salt) * 668265263u;
                n = (n ^ (n >> 13u)) * 1274126177u;
                n = n ^ (n >> 16u);
                return float((n >> 8u) & 0xFFFFFFu) / 16777215.0;
            }

            void main() {
                uint idx = gl_GlobalInvocationID.x;
                if (idx >= uint(uMaxGrains)) return;

                Grain g = grains[idx];
                float state = g.meta.z;
                if (int(idx) >= uSimLimit) {
                    if (abs(state) > 0.5) {
                        g.meta.z = 0.0;
                        grains[idx] = g;
                    }
                    return;
                }

                float invPlane = 1.0 / max(1.0, uPlaneScale);
                float gravAccel = 3.25 * uWeight;

                if (abs(state) < 0.5) {
                    // Pooled grain: maybe spawn into thin top stream
                    if (uSpawnProb > 0.0) {
                        float rSpawn = rand01(idx, uStepSeed * 3 + 7);
                        if (rSpawn < uSpawnProb) {
                            float rx = (rand01(idx, uStepSeed * 5 + 13) - 0.5) * 2.0 * max(0.025, uBounds.x * 0.075);
                            float ry = uBounds.y * (0.93 + (rand01(idx, uStepSeed * 7 + 19) - 0.5) * 0.04);
                            float gz = sampleHeight16(uHeightTex, uHeightSide, rx, ry) * uDepthStrength * 0.58;
                            float rad = g.posRadius.w;
                            g.posRadius = vec4(rx, ry, gz + rad + 0.035 + rand01(idx, uStepSeed + 3) * 0.025, rad);
                            prevPos[idx] = g.posRadius;
                            g.velGlow = vec4((rand01(idx, uStepSeed + 11) - 0.5) * 0.04, -0.11 - rand01(idx, uStepSeed + 29) * 0.06, -0.02, 0.0);
                            g.meta.z = 1.0;
                            g.meta.w = gz;
                            grains[idx] = g;
                            atomicAdd(activeCounter[0], 1);
                        }
                    }
                    return;
                }

                prevPos[idx] = g.posRadius;
                g.velGlow.w = max(0.0, g.velGlow.w - uDt * 2.8);

                if (state > 0.5) {
                    atomicAdd(activeCounter[0], 1);
                    vec3 vel = g.velGlow.xyz * 0.986 + uGravity * gravAccel * uDt;

                    if (uKickImpulse > 0.01) {
                        float angle = g.meta.x * 6.283185;
                        float variance = 0.65 + g.meta.y * 0.70;
                        vel.z += 0.68 * uKickImpulse * variance;
                        vel.x += cos(angle) * 0.14 * uKickImpulse;
                        vel.y += sin(angle) * 0.14 * uKickImpulse;
                    }

                    if (uSnareRingR > 0.0 && uSnareStrength > 0.01) {
                        vec2 wxy = g.posRadius.xy * uPlaneScale;
                        float dist = max(0.0001, length(wxy));
                        float dR = abs(dist - uSnareRingR);
                        if (dR < 0.12) {
                            float band = 1.0 - dR / 0.12;
                            float shock = band * uSnareStrength * 0.85;
                            vel.xy += (wxy / dist) * shock * 0.45;
                            vel.z += shock * 0.42;
                            g.velGlow.w = max(g.velGlow.w, band);
                        }
                    }

                    float eps = 2.0 / float(max(16, uHeightSide));
                    float hL = sampleHeight16(uHeightTex, uHeightSide, g.posRadius.x - eps, g.posRadius.y) * uDepthStrength * 0.58;
                    float hR = sampleHeight16(uHeightTex, uHeightSide, g.posRadius.x + eps, g.posRadius.y) * uDepthStrength * 0.58;
                    float hD = sampleHeight16(uHeightTex, uHeightSide, g.posRadius.x, g.posRadius.y - eps) * uDepthStrength * 0.58;
                    float hU = sampleHeight16(uHeightTex, uHeightSide, g.posRadius.x, g.posRadius.y + eps) * uDepthStrength * 0.58;
                    float wStep = max(0.0001, 2.0 * eps * uPlaneScale);
                    vec3 surfN = normalize(vec3(-(hR - hL) / wStep, -(hU - hD) / wStep, 1.0));
                    float surfZ = sampleHeight16(uHeightTex, uHeightSide, g.posRadius.x, g.posRadius.y) * uDepthStrength * 0.58;
                    g.meta.w = surfZ;

                    g.posRadius.x += vel.x * invPlane * uDt;
                    g.posRadius.y += vel.y * invPlane * uDt;
                    g.posRadius.z += vel.z * uDt;

                    float minZ = surfZ + g.posRadius.w;
                    if (g.posRadius.z <= minZ) {
                        float predZ = prevPos[idx].z + vel.z * uDt;
                        g.posRadius.z = minZ;
                        vec3 deltaW = vec3(
                            (g.posRadius.x - prevPos[idx].x) * uPlaneScale,
                            (g.posRadius.y - prevPos[idx].y) * uPlaneScale,
                            g.posRadius.z - prevPos[idx].z
                        );
                        vec3 tanD = deltaW - dot(deltaW, surfN) * surfN;
                        float tanMag = length(tanD.xy);

                        float normalGrav = max(0.05, -dot(uGravity * gravAccel, surfN));
                        float normalDisp = normalGrav * uDt * uDt * 1.15 + max(0.0, minZ - predZ);
                        float muS = clamp(0.65 * uThickness, 0.14, 1.35);
                        float muD = clamp(0.45 * uThickness, 0.09, 1.05);

                        if (tanMag > 1e-6) {
                            if (tanMag <= muS * normalDisp) {
                                g.posRadius.xy = prevPos[idx].xy;
                            } else {
                                float slipScale = max(0.0, 1.0 - (muD * normalDisp) / tanMag);
                                g.posRadius.xy = prevPos[idx].xy + tanD.xy * slipScale * invPlane;
                            }
                        }
                    }

                    if (abs(g.posRadius.x) > uBounds.x || abs(g.posRadius.y) > uBounds.y) {
                        g.meta.z = -1.0;
                    }
                } else {
                    // Falling off edge out of view
                    vec3 vel = g.velGlow.xyz * 0.992 + vec3(uGravity.x * gravAccel * 1.2, uGravity.y * gravAccel * 1.2, -gravAccel * 1.45) * uDt;
                    g.posRadius.x += vel.x * invPlane * uDt;
                    g.posRadius.y += vel.y * invPlane * uDt;
                    g.posRadius.z += vel.z * uDt;
                    g.meta.w -= 1.2 * uDt;

                    if (g.posRadius.z < -1.15 || dot(g.posRadius.xy, g.posRadius.xy) > 2.6) {
                        g.meta.z = 0.0;
                        g.posRadius.z = -2.0;
                        vel = vec3(0.0);
                    }
                    g.velGlow.xyz = vel;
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
                if (g.meta.z <= 0.5) {
                    nextGrain[idx] = -1;
                    return;
                }
                int cx = clamp(int((g.posRadius.x + 1.2) * (64.0 / 2.4)), 0, 63);
                int cy = clamp(int((g.posRadius.y + 1.2) * (64.0 / 2.4)), 0, 63);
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

            uniform float uPlaneScale;
            uniform float uThickness;
            uniform int uMaxGrains;

            void main() {
                uint idx = gl_GlobalInvocationID.x;
                if (idx >= uint(uMaxGrains)) return;
                Grain g = grains[idx];
                if (g.meta.z <= 0.5) {
                    corr[idx] = vec4(0.0);
                    return;
                }

                float invPlane = 1.0 / max(1.0, uPlaneScale);
                float muS = clamp(0.65 * uThickness, 0.14, 1.35);
                float muD = clamp(0.45 * uThickness, 0.09, 1.05);

                int cx = clamp(int((g.posRadius.x + 1.2) * (64.0 / 2.4)), 0, 63);
                int cy = clamp(int((g.posRadius.y + 1.2) * (64.0 / 2.4)), 0, 63);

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
                                        (g.posRadius.x - o.posRadius.x) * uPlaneScale,
                                        (g.posRadius.y - o.posRadius.y) * uPlaneScale,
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
                                            ((g.posRadius.x - pPrev.x) - (o.posRadius.x - oPrev.x)) * uPlaneScale,
                                            ((g.posRadius.y - pPrev.y) - (o.posRadius.y - oPrev.y)) * uPlaneScale,
                                            (g.posRadius.z - pPrev.z) - (o.posRadius.z - oPrev.z)
                                        );
                                        vec3 tanD = rel - dot(rel, n) * n;
                                        float tanLen = length(tanD);
                                        if (tanLen > 1e-6) {
                                            float fric = (tanLen <= muS * pen)
                                                ? 0.44
                                                : min(0.40, (muD * pen) / tanLen);
                                            push -= tanD * fric;
                                        }

                                        totalCorr += vec3(push.x * invPlane, push.y * invPlane, push.z);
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
            uniform float uPlaneScale;
            uniform int uMaxGrains;
            uniform int uHeightSide;
            uniform sampler2D uHeightTex;

            $HEIGHT_SAMPLER_GLSL

            void main() {
                uint idx = gl_GlobalInvocationID.x;
                if (idx >= uint(uMaxGrains)) return;
                Grain g = grains[idx];
                if (g.meta.z <= 0.5) return;

                g.posRadius.xyz += corr[idx].xyz;
                float surfZ = sampleHeight16(uHeightTex, uHeightSide, g.posRadius.x, g.posRadius.y) * uDepthStrength * 0.58;
                g.meta.w = surfZ;
                float minZ = surfZ + g.posRadius.w;
                if (g.posRadius.z < minZ) {
                    g.posRadius.z = minZ;
                }

                float invDt = 1.0 / max(0.004, uDt);
                vec3 pPrev = prevPos[idx].xyz;
                vec3 newVel = vec3(
                    (g.posRadius.x - pPrev.x) * uPlaneScale * invDt,
                    (g.posRadius.y - pPrev.y) * uPlaneScale * invDt,
                    (g.posRadius.z - pPrev.z) * invDt
                );
                g.velGlow.xyz = clamp(newVel, vec3(-4.5), vec3(4.5));
                grains[idx] = g;
            }
        """
    }
}
