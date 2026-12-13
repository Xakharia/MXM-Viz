package com.example.ui.visualizer

import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLES31
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * OpenGL ES 3.1+ Compute Shader 2D Position Based Fluids (PBF) Water simulator (4,000 particles on GPU).
 * Uses SSBOs + lock-free atomic spatial-hash linked list + Poly6 density & Spiky gradient lambda constraint
 * solver + tensile-instability surface tension (S_corr) + XSPH viscosity + edge pour/drain & audio refill stream.
 *
 * Returns `false` from [init] if ES 3.1 compute shaders are unavailable, so [DepthVisualizerSurface]
 * falls back cleanly to [DepthWaterCpuWorker].
 */
internal class DepthWaterGpuSimulator(
    val maxParticles: Int = DEFAULT_GPU_WATER_PARTICLES
) {
    var isInitialized = false
        private set

    var particleSsboId: Int = 0
        private set
    private var stateSsboId: Int = 0
    private var prevPosSsboId: Int = 0
    private var lambdaCorrSsboId: Int = 0
    private var gridCellSsboId: Int = 0
    private var nextParticleSsboId: Int = 0

    private var clearGridProgram = 0
    private var predictProgram = 0
    private var buildGridProgram = 0
    private var lambdaProgram = 0
    private var deltaApplyProgram = 0
    private var finalizeProgram = 0

    private var simClockSec = 0f

    fun init(): Boolean {
        if (!isComputeSupported()) return false

        clearGridProgram = createComputeProgram(CLEAR_GRID_COMPUTE_SHADER)
        predictProgram = createComputeProgram(PREDICT_COMPUTE_SHADER)
        buildGridProgram = createComputeProgram(BUILD_GRID_COMPUTE_SHADER)
        lambdaProgram = createComputeProgram(PBF_LAMBDA_COMPUTE_SHADER)
        deltaApplyProgram = createComputeProgram(PBF_DELTA_COMPUTE_SHADER)
        finalizeProgram = createComputeProgram(FINALIZE_COMPUTE_SHADER)

        if (clearGridProgram == 0 ||
            predictProgram == 0 ||
            buildGridProgram == 0 ||
            lambdaProgram == 0 ||
            deltaApplyProgram == 0 ||
            finalizeProgram == 0
        ) {
            release()
            return false
        }

        val ssbos = IntArray(6)
        GLES20.glGenBuffers(6, ssbos, 0)
        particleSsboId = ssbos[0]
        stateSsboId = ssbos[1]
        prevPosSsboId = ssbos[2]
        lambdaCorrSsboId = ssbos[3]
        gridCellSsboId = ssbos[4]
        nextParticleSsboId = ssbos[5]

        if (ssbos.any { it == 0 }) {
            release()
            return false
        }

        val seedSim = WaterPbfSimulation(maxParticles = maxParticles)
        seedSim.reset(WaterPhysicsParams())

        val renderArr = FloatArray(maxParticles * WaterPbfSimulation.FLOATS_PER_PARTICLE)
        val renderBuf = ByteBuffer.allocateDirect(renderArr.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        for (i in 0 until maxParticles) {
            renderArr[i * 4] = seedSim.posX[i]
            renderArr[i * 4 + 1] = seedSim.posY[i]
            renderArr[i * 4 + 2] = 0f
            renderArr[i * 4 + 3] = seedSim.energy[i]
        }
        renderBuf.put(renderArr).position(0)

        // stateSsbo: vx, vy, stateFloat, seedFloat
        val stateBuf = ByteBuffer.allocateDirect(maxParticles * 16).order(ByteOrder.nativeOrder()).asFloatBuffer()
        // prevPosSsbo: prevX, prevY, dx, dy
        val prevBuf = ByteBuffer.allocateDirect(maxParticles * 16).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in 0 until maxParticles) {
            stateBuf.put(0f)
            stateBuf.put(0f)
            stateBuf.put(seedSim.state[i].toFloat())
            stateBuf.put(((i * 2654435761L and 0xFFFFL) / 65535f))

            prevBuf.put(seedSim.posX[i])
            prevBuf.put(seedSim.posY[i])
            prevBuf.put(0f)
            prevBuf.put(0f)
        }
        stateBuf.position(0)
        prevBuf.position(0)

        val vec4Bytes = maxParticles * 16
        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, particleSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, vec4Bytes, renderBuf, GLES20.GL_DYNAMIC_DRAW)

        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, stateSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, vec4Bytes, stateBuf, GLES20.GL_DYNAMIC_DRAW)

        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, prevPosSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, vec4Bytes, prevBuf, GLES20.GL_DYNAMIC_DRAW)

        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, lambdaCorrSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, vec4Bytes, null, GLES20.GL_DYNAMIC_DRAW)

        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, gridCellSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, GRID_CELL_COUNT * 4, null, GLES20.GL_DYNAMIC_DRAW)

        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, nextParticleSsboId)
        GLES20.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, maxParticles * 4, null, GLES20.GL_DYNAMIC_DRAW)
        GLES20.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, 0)

        isInitialized = GLES20.glGetError() == GLES20.GL_NO_ERROR
        if (!isInitialized) release()
        return isInitialized
    }

    fun stepFixed(
        dtSec: Float,
        params: WaterPhysicsParams,
        kickStrength: Float,
        snareStrength: Float,
        hatStrength: Float
    ) {
        if (!isInitialized) return
        val dt = dtSec.coerceIn(0.004f, 0.025f)
        simClockSec += dt

        val targetActive = ((maxParticles * (params.amount / 1.35f).coerceIn(0.15f, 1.0f)).toInt())
            .coerceIn(128, maxParticles)

        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 0, particleSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 1, stateSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 2, prevPosSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 3, lambdaCorrSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 4, gridCellSsboId)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 5, nextParticleSsboId)

        val particleGroups = (maxParticles + WORKGROUP_SIZE - 1) / WORKGROUP_SIZE
        val gridGroups = (GRID_CELL_COUNT + WORKGROUP_SIZE - 1) / WORKGROUP_SIZE

        // 1. Predict + audio impulses + edge drain + top stream refill
        GLES20.glUseProgram(predictProgram)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(predictProgram, "uDt"), dt)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(predictProgram, "uClock"), simClockSec)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(predictProgram, "uGravity"), params.gravityX, params.gravityY)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(predictProgram, "uWeight"), params.weight)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(predictProgram, "uRefill"), params.refillSpeed)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(predictProgram, "uKick"), kickStrength * params.intensity)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(predictProgram, "uSnare"), snareStrength * params.intensity)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(predictProgram, "uHat"), hatStrength)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(predictProgram, "uMaxParticles"), maxParticles)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(predictProgram, "uTargetActive"), targetActive)
        GLES31.glDispatchCompute(particleGroups, 1, 1)
        GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)

        // 2. Two Jacobi PBF density & surface-tension iterations
        repeat(2) {
            GLES20.glUseProgram(clearGridProgram)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(clearGridProgram, "uCellCount"), GRID_CELL_COUNT)
            GLES31.glDispatchCompute(gridGroups, 1, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)

            GLES20.glUseProgram(buildGridProgram)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(buildGridProgram, "uMaxParticles"), maxParticles)
            GLES31.glDispatchCompute(particleGroups, 1, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)

            GLES20.glUseProgram(lambdaProgram)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(lambdaProgram, "uMaxParticles"), maxParticles)
            GLES31.glDispatchCompute(particleGroups, 1, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)

            GLES20.glUseProgram(deltaApplyProgram)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(deltaApplyProgram, "uMaxParticles"), maxParticles)
            GLES31.glDispatchCompute(particleGroups, 1, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)
        }

        // 3. Finalize velocity, XSPH viscosity, and wall bounds
        GLES20.glUseProgram(finalizeProgram)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(finalizeProgram, "uDt"), dt)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(finalizeProgram, "uGravity"), params.gravityX, params.gravityY)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(finalizeProgram, "uThickness"), params.thickness)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(finalizeProgram, "uMaxParticles"), maxParticles)
        GLES31.glDispatchCompute(particleGroups, 1, 1)
        GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT or GLES31.GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT)

        GLES20.glUseProgram(0)
    }

    fun release() {
        val bufs = intArrayOf(
            particleSsboId,
            stateSsboId,
            prevPosSsboId,
            lambdaCorrSsboId,
            gridCellSsboId,
            nextParticleSsboId
        ).filter { it != 0 }.toIntArray()
        if (bufs.isNotEmpty()) GLES20.glDeleteBuffers(bufs.size, bufs, 0)
        particleSsboId = 0
        stateSsboId = 0
        prevPosSsboId = 0
        lambdaCorrSsboId = 0
        gridCellSsboId = 0
        nextParticleSsboId = 0

        intArrayOf(
            clearGridProgram,
            predictProgram,
            buildGridProgram,
            lambdaProgram,
            deltaApplyProgram,
            finalizeProgram
        ).filter { it != 0 }.forEach { GLES20.glDeleteProgram(it) }
        clearGridProgram = 0
        predictProgram = 0
        buildGridProgram = 0
        lambdaProgram = 0
        deltaApplyProgram = 0
        finalizeProgram = 0
        isInitialized = false
    }

    private fun isComputeSupported(): Boolean {
        val major = IntArray(1)
        val minor = IntArray(1)
        GLES20.glGetIntegerv(GLES30.GL_MAJOR_VERSION, major, 0)
        GLES20.glGetIntegerv(GLES30.GL_MINOR_VERSION, minor, 0)
        if (GLES20.glGetError() != GLES20.GL_NO_ERROR) return false
        return major[0] > 3 || (major[0] == 3 && minor[0] >= 1)
    }

    private fun createComputeProgram(src: String): Int {
        val shader = GLES20.glCreateShader(GLES31.GL_COMPUTE_SHADER)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, shader)
        GLES20.glLinkProgram(prog)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0)
        GLES20.glDeleteShader(shader)
        return if (linked[0] != 0) prog else {
            GLES20.glDeleteProgram(prog)
            0
        }
    }

    companion object {
        const val DEFAULT_GPU_WATER_PARTICLES = 4000
        private const val WORKGROUP_SIZE = 128
        private const val GRID_DIM = 40
        private const val GRID_CELL_COUNT = GRID_DIM * GRID_DIM

        private val CLEAR_GRID_COMPUTE_SHADER = """
            #version 310 es
            layout(local_size_x = 128, local_size_y = 1, local_size_z = 1) in;
            layout(std430, binding = 4) buffer GridCells { int gridHead[]; };
            uniform int uCellCount;
            void main() {
                uint idx = gl_GlobalInvocationID.x;
                if (int(idx) >= uCellCount) return;
                gridHead[idx] = -1;
            }
        """.trimIndent()

        private val PREDICT_COMPUTE_SHADER = """
            #version 310 es
            layout(local_size_x = 128, local_size_y = 1, local_size_z = 1) in;
            layout(std430, binding = 0) buffer RenderParticles { vec4 particles[]; }; // x, y, speed, energy
            layout(std430, binding = 1) buffer SimStates { vec4 states[]; };         // vx, vy, stateFlag, seed
            layout(std430, binding = 2) buffer PrevPositions { vec4 prevPos[]; };    // prevX, prevY, dx, dy

            uniform float uDt;
            uniform float uClock;
            uniform vec2 uGravity;
            uniform float uWeight;
            uniform float uRefill;
            uniform float uKick;
            uniform float uSnare;
            uniform float uHat;
            uniform int uMaxParticles;
            uniform int uTargetActive;

            float hash01(uint id, float salt) {
                return fract(sin(float(id) * 12.9898 + salt * 78.233) * 43758.5453);
            }

            void main() {
                uint id = gl_GlobalInvocationID.x;
                if (int(id) >= uMaxParticles) return;

                vec4 p = particles[id];
                vec4 st = states[id];
                int stateFlag = int(st.z + 0.5);
                float seed = st.w;

                float gx = (uGravity.x * 3.1) * clamp(uWeight, 0.2, 2.5);
                float gy = (-0.95 + uGravity.y * 2.9) * clamp(uWeight, 0.2, 2.5);
                float tiltMag = length(uGravity);
                bool allowDrain = tiltMag > 0.24;

                if (stateFlag == 0) {
                    if (int(id) < uTargetActive && uRefill > 0.01) {
                        float spawnProb = clamp(uRefill * uDt * 1.4, 0.0, 0.25);
                        if (hash01(id, uClock * 17.0) < spawnProb) {
                            float jit = (hash01(id, uClock * 31.0) - 0.5) * 0.22;
                            float sx = clamp(sin(uClock * 2.1) * 0.14 + jit, -0.45, 0.45);
                            float sy = 0.94 - seed * 0.05;
                            p = vec4(sx, sy, 0.8, 0.30);
                            st = vec4(jit * 0.4, -0.78 - seed * 0.32, 1.0, seed);
                            prevPos[id] = vec4(sx, sy, 0.0, 0.0);
                            particles[id] = p;
                            states[id] = st;
                        }
                    }
                    return;
                }

                if (stateFlag == 2) {
                    st.x += gx * uDt * 1.4;
                    st.y += (gy - 1.5) * uDt;
                    p.xy += st.xy * uDt;
                    if (abs(p.x) > 1.38 || abs(p.y) > 1.38) {
                        st.z = 0.0;
                        p = vec4(0.0, 1.28, 0.0, 0.0);
                    }
                    particles[id] = p;
                    states[id] = st;
                    return;
                }

                prevPos[id].xy = p.xy;
                p.w = max(0.0, p.w - uDt * 1.65);

                if (uKick > 0.02) {
                    float d = max(0.02, length(p.xy));
                    float cb = max(0.18, 1.15 - d * 0.65);
                    float swirl = (seed - 0.5) * 0.55;
                    st.x += ((p.x / d) * 0.65 + swirl) * uKick * cb;
                    st.y += (0.85 + seed * 0.55) * uKick * cb;
                    p.w = max(p.w, (0.55 + 0.45 * cb) * min(1.0, uKick));
                }

                if (uSnare > 0.02) {
                    float d = max(0.01, length(p.xy));
                    float wave = sin(d * 20.0 - uClock * 8.0);
                    float ripple = cos(d * 18.0) * 0.48 * uSnare;
                    st.x += (p.x / d) * ripple * 0.42;
                    st.y += wave * 0.52 * uSnare;
                    p.w = max(p.w, abs(wave) * 0.78 * min(1.0, uSnare));
                }

                if (uHat > 0.05) {
                    float glint = fract(seed * 17.3 + uClock * 9.0);
                    if (glint > 0.72) {
                        p.w = max(p.w, 0.65 * min(1.2, uHat));
                    }
                }

                st.x = st.x * 0.994 + gx * uDt;
                st.y = st.y * 0.994 + gy * uDt;
                p.xy += st.xy * uDt;

                if (allowDrain) {
                    bool outX = (p.x > 0.99 && uGravity.x > 0.24) || (p.x < -0.99 && uGravity.x < -0.24);
                    bool outY = (p.y < -0.99 && uGravity.y < -0.18) || (p.y > 0.99 && uGravity.y > 0.35);
                    if (outX || outY) {
                        st.z = 2.0;
                        particles[id] = p;
                        states[id] = st;
                        return;
                    }
                }

                if (p.x < -0.96) { p.x = -0.96; if (st.x < 0.0) st.x *= -0.18; }
                if (p.x > 0.96)  { p.x = 0.96;  if (st.x > 0.0) st.x *= -0.18; }
                if (p.y < -0.96) { p.y = -0.96; if (st.y < 0.0) st.y *= -0.18; }
                if (p.y > 0.96)  { p.y = 0.96;  if (st.y > 0.0) st.y *= -0.18; }

                particles[id] = p;
                states[id] = st;
            }
        """.trimIndent()

        private val BUILD_GRID_COMPUTE_SHADER = """
            #version 310 es
            layout(local_size_x = 128, local_size_y = 1, local_size_z = 1) in;
            layout(std430, binding = 0) buffer RenderParticles { vec4 particles[]; };
            layout(std430, binding = 1) buffer SimStates { vec4 states[]; };
            layout(std430, binding = 4) buffer GridCells { int gridHead[]; };
            layout(std430, binding = 5) buffer NextLinks { int nextParticle[]; };

            uniform int uMaxParticles;

            void main() {
                uint id = gl_GlobalInvocationID.x;
                if (int(id) >= uMaxParticles) return;
                if (int(states[id].z + 0.5) != 1) {
                    nextParticle[id] = -1;
                    return;
                }
                vec2 pos = particles[id].xy;
                int cx = clamp(int((pos.x + 1.25) * (40.0 / 2.5)), 0, 39);
                int cy = clamp(int((pos.y + 1.25) * (40.0 / 2.5)), 0, 39);
                int cell = cy * 40 + cx;
                nextParticle[id] = atomicExchange(gridHead[cell], int(id));
            }
        """.trimIndent()

        private val PBF_LAMBDA_COMPUTE_SHADER = """
            #version 310 es
            layout(local_size_x = 128, local_size_y = 1, local_size_z = 1) in;
            layout(std430, binding = 0) buffer RenderParticles { vec4 particles[]; };
            layout(std430, binding = 1) buffer SimStates { vec4 states[]; };
            layout(std430, binding = 3) buffer Lambdas { vec4 lambdaCorr[]; }; // x=lambda
            layout(std430, binding = 4) buffer GridCells { int gridHead[]; };
            layout(std430, binding = 5) buffer NextLinks { int nextParticle[]; };

            uniform int uMaxParticles;

            void main() {
                uint id = gl_GlobalInvocationID.x;
                if (int(id) >= uMaxParticles) return;
                if (int(states[id].z + 0.5) != 1) {
                    lambdaCorr[id].x = 0.0;
                    return;
                }
                const float H = 0.068;
                const float H2 = H * H;
                const float POLY6 = 4.0 / (3.14159265 * H2 * H2 * H2 * H2);
                const float SPIKY = -30.0 / (3.14159265 * H2 * H2 * H);
                const float REST_INV = 1.0 / 620.0;

                vec2 pos = particles[id].xy;
                int cx = clamp(int((pos.x + 1.25) * (40.0 / 2.5)), 0, 39);
                int cy = clamp(int((pos.y + 1.25) * (40.0 / 2.5)), 0, 39);

                float rho = POLY6 * H2 * H2 * H2;
                float sumGradSq = 0.0;
                vec2 gradSelf = vec2(0.0);

                for (int dy = -1; dy <= 1; dy++) {
                    int ny = cy + dy;
                    if (ny < 0 || ny >= 40) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = cx + dx;
                        if (nx < 0 || nx >= 40) continue;
                        int j = gridHead[ny * 40 + nx];
                        int visited = 0;
                        while (j != -1 && visited < 24) {
                            visited++;
                            if (j != int(id) && int(states[j].z + 0.5) == 1) {
                                vec2 r = pos - particles[j].xy;
                                float r2 = dot(r, r);
                                if (r2 < H2 && r2 > 1e-8) {
                                    float diff = H2 - r2;
                                    rho += POLY6 * diff * diff * diff;
                                    float dist = sqrt(r2);
                                    float hr = H - dist;
                                    vec2 g = (SPIKY * hr * hr / dist * REST_INV) * r;
                                    gradSelf += g;
                                    sumGradSq += dot(g, g);
                                }
                            }
                            j = nextParticle[j];
                        }
                    }
                }
                sumGradSq += dot(gradSelf, gradSelf);
                float c = max(0.0, rho * REST_INV - 1.0);
                lambdaCorr[id].x = -c / (sumGradSq + 260.0);
            }
        """.trimIndent()

        private val PBF_DELTA_COMPUTE_SHADER = """
            #version 310 es
            layout(local_size_x = 128, local_size_y = 1, local_size_z = 1) in;
            layout(std430, binding = 0) buffer RenderParticles { vec4 particles[]; };
            layout(std430, binding = 1) buffer SimStates { vec4 states[]; };
            layout(std430, binding = 3) buffer Lambdas { vec4 lambdaCorr[]; };
            layout(std430, binding = 4) buffer GridCells { int gridHead[]; };
            layout(std430, binding = 5) buffer NextLinks { int nextParticle[]; };

            uniform int uMaxParticles;

            void main() {
                uint id = gl_GlobalInvocationID.x;
                if (int(id) >= uMaxParticles) return;
                if (int(states[id].z + 0.5) != 1) return;

                const float H = 0.068;
                const float H2 = H * H;
                const float POLY6 = 4.0 / (3.14159265 * H2 * H2 * H2 * H2);
                const float SPIKY = -30.0 / (3.14159265 * H2 * H2 * H);
                const float REST_INV = 1.0 / 620.0;
                const float QD = 0.25 * H;
                const float WQ = POLY6 * (H2 - QD * QD) * (H2 - QD * QD) * (H2 - QD * QD);

                vec2 pos = particles[id].xy;
                float li = lambdaCorr[id].x;
                int cx = clamp(int((pos.x + 1.25) * (40.0 / 2.5)), 0, 39);
                int cy = clamp(int((pos.y + 1.25) * (40.0 / 2.5)), 0, 39);

                vec2 dp = vec2(0.0);
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = cy + dy;
                    if (ny < 0 || ny >= 40) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = cx + dx;
                        if (nx < 0 || nx >= 40) continue;
                        int j = gridHead[ny * 40 + nx];
                        int visited = 0;
                        while (j != -1 && visited < 24) {
                            visited++;
                            if (j != int(id) && int(states[j].z + 0.5) == 1) {
                                vec2 r = pos - particles[j].xy;
                                float r2 = dot(r, r);
                                if (r2 < H2 && r2 > 1e-8) {
                                    float dist = sqrt(r2);
                                    float hr = H - dist;
                                    float diff = H2 - r2;
                                    float w = POLY6 * diff * diff * diff;
                                    float ratio = w / max(1e-6, WQ);
                                    float sCorr = -0.0020 * ratio * ratio * ratio * ratio;
                                    float scale = (li + lambdaCorr[j].x + sCorr) * (SPIKY * hr * hr / dist) * REST_INV;
                                    dp += r * scale;
                                }
                            }
                            j = nextParticle[j];
                        }
                    }
                }
                particles[id].xy += clamp(dp, vec2(-0.04), vec2(0.04));
            }
        """.trimIndent()

        private val FINALIZE_COMPUTE_SHADER = """
            #version 310 es
            layout(local_size_x = 128, local_size_y = 1, local_size_z = 1) in;
            layout(std430, binding = 0) buffer RenderParticles { vec4 particles[]; };
            layout(std430, binding = 1) buffer SimStates { vec4 states[]; };
            layout(std430, binding = 2) buffer PrevPositions { vec4 prevPos[]; };
            layout(std430, binding = 4) buffer GridCells { int gridHead[]; };
            layout(std430, binding = 5) buffer NextLinks { int nextParticle[]; };

            uniform float uDt;
            uniform vec2 uGravity;
            uniform float uThickness;
            uniform int uMaxParticles;

            void main() {
                uint id = gl_GlobalInvocationID.x;
                if (int(id) >= uMaxParticles) return;
                if (int(states[id].z + 0.5) != 1) return;

                const float H = 0.068;
                const float H2 = H * H;
                const float POLY6 = 4.0 / (3.14159265 * H2 * H2 * H2 * H2);
                const float REST_INV = 1.0 / 620.0;

                vec2 pos = particles[id].xy;
                bool allowDrain = length(uGravity) > 0.24;
                if (!allowDrain) {
                    pos = clamp(pos, vec2(-0.96), vec2(0.96));
                } else {
                    pos = clamp(pos, vec2(-1.05), vec2(1.05));
                }

                vec2 prev = prevPos[id].xy;
                vec2 vNew = (pos - prev) / max(0.004, uDt);

                int cx = clamp(int((pos.x + 1.25) * (40.0 / 2.5)), 0, 39);
                int cy = clamp(int((pos.y + 1.25) * (40.0 / 2.5)), 0, 39);
                vec2 xsph = vec2(0.0);
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = cy + dy;
                    if (ny < 0 || ny >= 40) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = cx + dx;
                        if (nx < 0 || nx >= 40) continue;
                        int j = gridHead[ny * 40 + nx];
                        int visited = 0;
                        while (j != -1 && visited < 18) {
                            visited++;
                            if (j != int(id) && int(states[j].z + 0.5) == 1) {
                                vec2 r = pos - particles[j].xy;
                                float r2 = dot(r, r);
                                if (r2 < H2) {
                                    float diff = H2 - r2;
                                    float w = POLY6 * diff * diff * diff * REST_INV;
                                    xsph += (states[j].xy - vNew) * w;
                                }
                            }
                            j = nextParticle[j];
                        }
                    }
                }

                float visc = clamp(0.042 * uThickness, 0.008, 0.16);
                vec2 vFinal = clamp(vNew + clamp(xsph * visc, vec2(-0.8), vec2(0.8)), vec2(-4.2), vec2(4.2));
                particles[id].xy = pos;
                particles[id].z = clamp(length(vFinal), 0.0, 3.0);
                states[id].xy = vFinal;
            }
        """.trimIndent()
    }
}
