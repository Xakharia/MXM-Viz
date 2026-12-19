package com.example.ui.visualizer

import com.example.model.FireOrigin
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.sin
import kotlin.random.Random

internal object DepthMaterialShaders {

    fun toEs3Vertex(es2Src: String): String {
        return buildString {
            appendLine("#version 300 es")
            es2Src.lineSequence().forEach { line ->
                val transformed = line
                    .replace(Regex("""^\s*attribute\s+"""), "in ")
                    .replace(Regex("""^\s*varying\s+"""), "out ")
                    .replace("texture2D(", "texture(")
                appendLine(transformed)
            }
        }
    }

    fun toEs3Fragment(es2Src: String): String {
        val lines = es2Src.lines()
        val hasFragColorOut = lines.any { it.contains("out vec4 fragColor") }
        return buildString {
            appendLine("#version 300 es")
            var insertedOut = hasFragColorOut
            for (line in lines) {
                val transformed = line
                    .replace(Regex("""^\s*varying\s+"""), "in ")
                    .replace("texture2D(", "texture(")
                    .replace("gl_FragColor", "fragColor")
                appendLine(transformed)
                if (!insertedOut && transformed.trimStart().startsWith("precision ")) {
                    appendLine("out vec4 fragColor;")
                    insertedOut = true
                }
            }
            if (!insertedOut) {
                appendLine("out vec4 fragColor;")
            }
        }
    }

    /**
     * BOTTOM LAYER — SHARP ALBUM-ART IMAGE MESH
     * Shaped purely by estimated depth. Materials and drum hits NEVER recolor, distort, or move it.
     */
    val IMAGE_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform float uDepthStrength;
        uniform vec2 uPlaneScale;

        attribute vec2 aGridPos;
        attribute vec2 aTexCoord;
        attribute float aDepth;

        varying vec2 vTexCoord;

        void main() {
            float z = aDepth * uDepthStrength * 0.58;
            vec3 pos = vec3(aGridPos.x * uPlaneScale.x, aGridPos.y * uPlaneScale.y, z);
            vTexCoord = aTexCoord;
            gl_Position = uMvp * vec4(pos, 1.0);
        }
    """.trimIndent()

    val IMAGE_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uTexture;
        uniform float uBrightness;
        uniform float uArtAlpha;

        varying vec2 vTexCoord;

        void main() {
            vec4 texel = texture2D(uTexture, vTexCoord);
            gl_FragColor = vec4(clamp(texel.rgb * uBrightness, 0.0, 1.0), clamp(texel.a * uArtAlpha, 0.0, 1.0));
        }
    """.trimIndent()

    /**
     * TOP LAYER 1 — SAND SOFT SHADOW PASS
     * Projects soft contact & drop shadows onto the underlying image heightfield beneath each grain.
     */
    val SAND_SHADOW_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform vec2 uPlaneScale;
        uniform float uPointScale;
        uniform float uSideOutflow;

        attribute vec4 aPosRadius; // x, y, z, radius
        attribute vec4 aVelGlow;   // vx, vy, vz, rippleGlow
        attribute vec4 aMeta;      // seed1, seed2, activeFlag, groundZ

        varying float vHeightAbove;
        varying float vFade;

        void main() {
            if (aMeta.z < 0.5) {
                gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
                gl_PointSize = 0.0;
                vHeightAbove = 0.0;
                vFade = 0.0;
                return;
            }
            float groundZ = aMeta.w;
            float heightAbove = max(0.0, aPosRadius.z - groundZ);
            // Project shadow opposite key directional light (from upper-right)
            vec2 shadowOffset = vec2(-0.42, -0.50) * heightAbove * 0.42;
            vec3 shadowPos = vec3(
                aPosRadius.x * uPlaneScale.x + shadowOffset.x,
                aPosRadius.y * uPlaneScale.y + shadowOffset.y,
                groundZ + 0.0025
            );
            vHeightAbove = heightAbove;
            float ax = abs(aPosRadius.x);
            vFade = (uSideOutflow > 0.5)
                ? smoothstep(0.80, 0.94, ax) * (1.0 - smoothstep(0.95, 1.06, ax))
                : 1.0;

            gl_Position = uMvp * vec4(shadowPos, 1.0);
            float sizeBoost = 1.45 + clamp(heightAbove * 2.8, 0.0, 1.2);
            gl_PointSize = clamp((aPosRadius.w * sizeBoost * uPointScale) / max(0.35, gl_Position.w), 2.0, 18.0);
        }
    """.trimIndent()

    val SAND_SHADOW_FRAGMENT_SHADER = """
        precision mediump float;
        uniform float uOpacity;
        varying float vHeightAbove;
        varying float vFade;

        void main() {
            if (vFade <= 0.02) discard;
            vec2 p = gl_PointCoord - vec2(0.5);
            float d = length(p);
            if (d > 0.5) discard;
            float soft = exp(-d * d * 12.0) * (1.0 - smoothstep(0.28, 0.5, d));
            float heightAtten = 1.0 / (1.0 + vHeightAbove * 5.2);
            float alpha = soft * heightAtten * 0.34 * uOpacity * vFade;
            if (alpha < 0.01) discard;
            gl_FragColor = vec4(0.02, 0.015, 0.01, clamp(alpha, 0.0, 0.55));
        }
    """.trimIndent()

    /**
     * TOP LAYER 1 — SAND IRREGULAR LIT GRAIN PASS
     * Renders PBD-simulated grains with varied mineral sizes, irregular angular shapes,
     * optional sampled artwork color matching with distinct grain shading, and hi-hat glints.
     */
    val SAND_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform vec2 uPlaneScale;
        uniform float uPointScale;
        uniform float uHat;
        uniform float uSideOutflow;

        attribute vec4 aPosRadius; // x, y, z, radius
        attribute vec4 aVelGlow;   // vx, vy, vz, rippleGlow
        attribute vec4 aMeta;      // seed1, seed2, activeFlag, groundZ

        varying float vSeed1;
        varying float vSeed2;
        varying float vRippleGlow;
        varying float vFade;
        varying vec2 vArtUv;

        void main() {
            if (aMeta.z < 0.5) {
                gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
                gl_PointSize = 0.0;
                vSeed1 = 0.0;
                vSeed2 = 0.0;
                vRippleGlow = 0.0;
                vFade = 0.0;
                vArtUv = vec2(0.5);
                return;
            }
            vSeed1 = aMeta.x;
            vSeed2 = aMeta.y;
            vRippleGlow = aVelGlow.w;
            vArtUv = vec2(
                clamp(aPosRadius.x * 0.5 + 0.5, 0.002, 0.998),
                clamp(0.5 - aPosRadius.y * 0.5, 0.002, 0.998)
            );
            float ax = abs(aPosRadius.x);
            vFade = (uSideOutflow > 0.5)
                ? smoothstep(0.80, 0.94, ax) * (1.0 - smoothstep(1.14, 1.60, ax))
                : 1.0;

            vec3 worldPos = vec3(aPosRadius.x * uPlaneScale.x, aPosRadius.y * uPlaneScale.y, aPosRadius.z);
            gl_Position = uMvp * vec4(worldPos, 1.0);
            float glintBoost = 1.0 + uHat * 0.14;
            gl_PointSize = clamp((aPosRadius.w * 1.55 * glintBoost * uPointScale) / max(0.35, gl_Position.w), 1.8, 14.5);
        }
    """.trimIndent()

    val SAND_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uTexture;
        uniform float uMatchArtwork;
        uniform float uOpacity;
        uniform float uPhase;
        uniform float uIntensity;
        uniform float uHat;
        uniform vec3 uPrimary;

        varying float vSeed1;
        varying float vSeed2;
        varying float vRippleGlow;
        varying float vFade;
        varying vec2 vArtUv;

        void main() {
            if (vFade <= 0.02) discard;
            vec2 raw = gl_PointCoord - vec2(0.5);

            // Rotate point coordinates uniquely per grain for irregular faceted shapes
            float rotAngle = vSeed1 * 6.283185;
            float cs = cos(rotAngle);
            float sn = sin(rotAngle);
            vec2 p = mat2(cs, -sn, sn, cs) * raw;

            float r = length(p);
            float ang = atan(p.y, p.x);
            float shapeRadius = 0.34
                + 0.072 * cos(ang * 3.0 + vSeed1 * 11.3)
                + 0.052 * sin(ang * 4.0 - vSeed2 * 14.7)
                + 0.032 * cos(ang * 5.0 + vSeed1 * 7.1);
            float rr = r / max(shapeRadius, 0.18);
            if (rr > 1.0) discard;

            float edge = 1.0 - smoothstep(0.70, 1.0, rr);
            // Subtle dark rim around each grain contour so grains remain visually distinct even over uniform colors
            float rimShade = 1.0 - smoothstep(0.56, 0.96, rr) * 0.32;

            // Faceted micro-normal for crisp directional grain lighting
            float facetX = p.x * 2.5 + cos(ang * 3.0 + vSeed1 * 9.0) * 0.28;
            float facetY = -p.y * 2.5 + sin(ang * 4.0 + vSeed2 * 8.0) * 0.28;
            float facetZ = sqrt(max(0.08, 1.0 - min(0.92, rr * rr)));
            vec3 N = normalize(vec3(facetX, facetY, facetZ));
            vec3 L = normalize(vec3(0.45, 0.58, 0.72));
            vec3 V = vec3(0.0, 0.0, 1.0);
            vec3 H = normalize(L + V);

            float diffuse = clamp(dot(N, L), 0.18, 1.0);
            float rim = pow(clamp(1.0 - N.z, 0.001, 1.0), 2.2) * 0.26;
            float microSpec = pow(clamp(dot(N, H), 0.001, 1.0), 14.0) * 0.32;

            // Classic natural mineral sand palette (quartz, golden ochre, umber) + subtle album warmth
            vec3 umber = vec3(0.58, 0.43, 0.26);
            vec3 warmGold = vec3(0.89, 0.74, 0.48);
            vec3 quartz = vec3(0.96, 0.90, 0.76);
            vec3 mineral = mix(mix(umber, warmGold, vSeed1), quartz, smoothstep(0.65, 1.0, vSeed2));
            vec3 mineralBase = mix(mineral, mix(mineral, uPrimary, 0.35), 0.16);

            // Sample touched artwork color and apply subtle per-grain luminance & warm/cool variation
            vec3 artCol = texture2D(uTexture, vArtUv).rgb;
            float grainLumaJitter = mix(0.84, 1.18, vSeed1);
            vec3 artGrain = clamp(artCol * grainLumaJitter + vec3(vSeed2 - 0.5) * 0.075, 0.0, 1.0);
            vec3 baseColor = (uMatchArtwork > 0.5) ? artGrain : mineralBase;

            vec3 lit = baseColor * (0.42 + diffuse * 0.78) * rimShade + mix(vec3(1.0, 0.96, 0.86), max(baseColor, vec3(0.35)), uMatchArtwork * 0.55) * (microSpec + rim);
            lit += vec3(0.26, 0.22, 0.14) * vRippleGlow;

            // Hi-hat faceted mineral glints
            float facetAlign = pow(clamp(dot(N, H), 0.001, 1.0), 6.0);
            float sparkleWave = max(0.001, sin(vSeed1 * 237.0 + vSeed2 * 91.0 + uPhase * 19.0));
            float glint = pow(sparkleWave, 8.0) * facetAlign * (0.18 + uHat * 3.1) * uIntensity;
            lit += vec3(1.0, 0.98, 0.88) * glint;

            float alpha = clamp(edge * vFade * uOpacity * (0.80 + vSeed2 * 0.18 + glint * 0.28), 0.0, 0.98);
            if (alpha < 0.02) discard;
            gl_FragColor = vec4(clamp(lit, 0.0, 1.0), alpha);
        }
    """.trimIndent()

    /**
     * TOP LAYER 2 & 3 — SHARED UNCROPPED QUAD VERTEX SHADER FOR 128x256 STABLE FLUIDS SOLVER
     */
    val FLUID_QUAD_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform float uLayerZ;
        uniform vec2 uQuadExtent;
        uniform vec2 uQuadOffset;
        attribute vec2 aQuadPos;
        varying vec2 vUv;
        void main() {
            vUv = aQuadPos * 0.5 + 0.5;
            gl_Position = uMvp * vec4(
                aQuadPos.x * uQuadExtent.x + uQuadOffset.x,
                aQuadPos.y * uQuadExtent.y + uQuadOffset.y,
                uLayerZ,
                1.0
            );
        }
    """.trimIndent()

    /**
     * TOP LAYER 3 — STABLE FLUIDS SLOW-BURN FIRE SHADER (NATURAL BLACKBODY RAMP, ZERO AUDIO REACTIVITY)
     */
    val FLUID_FIRE_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uFluidTex;
        uniform float uOpacity;
        uniform float uFireRedBoost;
        uniform float uFireBlueBoost;
        varying vec2 vUv;

        void main() {
            vec4 data = texture2D(uFluidTex, vUv);
            float temp = clamp(data.r * 1.35, 0.0, 1.25);
            float fuel = clamp(data.g * 1.25, 0.0, 1.15);

            float heat = max(temp, fuel * 0.72);
            if (heat <= 0.03) discard;

            // Slow-burning blackbody ramp: dark ember crimson -> warm amber-orange -> bright golden flame core
            vec3 colCrimson = vec3(0.45, 0.03, 0.01);
            vec3 colOrange  = vec3(0.98, 0.40, 0.04);
            vec3 colCore    = vec3(1.00, 0.90, 0.58);
            vec3 finalCol = mix(colCrimson, colOrange, smoothstep(0.05, 0.45, heat));
            finalCol = mix(finalCol, colCore, smoothstep(0.48, 1.05, heat));

            float edgeSoft = smoothstep(0.03, 0.28, heat);
            float alpha = clamp(edgeSoft * (0.42 + heat * 0.45) * uOpacity, 0.0, 0.90);
            if (alpha < 0.01) discard;
            gl_FragColor = vec4(clamp(finalCol, 0.0, 1.0), alpha);
        }
    """.trimIndent()

    /**
     * TOP LAYER 4 — STABLE FLUIDS GRAY MIST SMOKE SHADER
     * Renders visible volumetric neutral gray mist; reflects slight album art color strictly while
     * overlapping the artwork rectangle (uArtRect), and returns to pure gray once crossing off it.
     */
    val FLUID_SMOKE_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uFluidTex;
        uniform sampler2D uArtTex;
        uniform vec2 uTexelSize;
        uniform vec4 uArtRect; // uMin, vMin, uMax, vMax inside smoke quad
        uniform float uHasArtRect;
        uniform float uOpacity;
        uniform vec3 uPrimary;
        uniform vec3 uSecondary;
        uniform float uHat;
        uniform float uSideOutflow;
        varying vec2 vUv;

        void main() {
            vec4 data = texture2D(uFluidTex, vUv);
            float density = clamp(data.r * 1.48, 0.0, 1.45);
            if (uSideOutflow > 0.5) {
                float distCenterX = abs(vUv.x - 0.5) * 2.0; // 0 at center, 1 at outer edge
                float sideMask = smoothstep(0.46, 0.62, distCenterX) * (1.0 - smoothstep(0.82, 0.99, distCenterX));
                float vertMask = 1.0 - smoothstep(0.78, 0.99, abs(vUv.y - 0.5) * 2.0);
                density *= sideMask * vertMask;
            }
            if (density <= 0.018) discard;

            float dL = texture2D(uFluidTex, vUv - vec2(uTexelSize.x, 0.0)).r;
            float dR = texture2D(uFluidTex, vUv + vec2(uTexelSize.x, 0.0)).r;
            float dD = texture2D(uFluidTex, vUv - vec2(0.0, uTexelSize.y)).r;
            float dU = texture2D(uFluidTex, vUv + vec2(0.0, uTexelSize.y)).r;

            // Volumetric self-shadowing & upper-right directional key light across the billowing density gradient
            vec3 N = normalize(vec3((dL - dR) * 4.8, (dD - dU) * 4.8, 0.52));
            vec3 L = normalize(vec3(0.48, 0.68, 0.55));
            float diff = clamp(dot(N, L) * 0.5 + 0.5, 0.18, 1.0);
            float curlHighlight = clamp(data.b, 0.0, 1.0);
            float wisp = clamp(data.g, 0.0, 1.0);
            float rimScatter = pow(clamp(1.0 - min(density, 1.0), 0.0, 1.0), 1.5) * 0.34;

            // Pure neutral gray mist palette for strong visibility across dark and colorful album art
            vec3 shadowGray = vec3(0.24, 0.25, 0.27);
            vec3 litGray = vec3(0.86, 0.88, 0.90);
            vec3 grayMist = mix(shadowGray, litGray, diff) + vec3(0.92, 0.93, 0.95) * (wisp * 0.22 + rimScatter * 0.20 + curlHighlight * 0.14);

            vec3 finalCol = grayMist;

            // Slight album-art color reflection strictly while the mist overlaps the image
            if (uHasArtRect > 0.5) {
                vec2 rectSize = max(vec2(0.01), uArtRect.zw - uArtRect.xy);
                vec2 artUv = (vUv - uArtRect.xy) / rectSize;
                float edgeU = min(artUv.x, 1.0 - artUv.x);
                float edgeV = min(artUv.y, 1.0 - artUv.y);
                float artMask = smoothstep(0.0, 0.045, edgeU) * smoothstep(0.0, 0.045, edgeV);
                if (artMask > 0.002) {
                    vec2 safeUv = vec2(clamp(artUv.x, 0.004, 0.996), clamp(1.0 - artUv.y, 0.004, 0.996));
                    vec2 blurOff = vec2(0.045, 0.045);
                    vec3 artSample = texture2D(uArtTex, safeUv).rgb * 0.40
                        + texture2D(uArtTex, clamp(safeUv + vec2(blurOff.x, 0.0), 0.004, 0.996)).rgb * 0.15
                        + texture2D(uArtTex, clamp(safeUv - vec2(blurOff.x, 0.0), 0.004, 0.996)).rgb * 0.15
                        + texture2D(uArtTex, clamp(safeUv + vec2(0.0, blurOff.y), 0.004, 0.996)).rgb * 0.15
                        + texture2D(uArtTex, clamp(safeUv - vec2(0.0, blurOff.y), 0.004, 0.996)).rgb * 0.15;
                    vec3 bounceTint = mix(artSample, mix(uPrimary, uSecondary, 0.45), 0.18);
                    vec3 reflectedMist = mix(grayMist, grayMist * (0.68 + bounceTint * 0.62) + bounceTint * 0.16, 0.44);
                    finalCol = mix(grayMist, reflectedMist, artMask);
                }
            }

            float alpha = clamp(smoothstep(0.018, 0.46, density) * (0.70 + 0.28 * min(density, 1.0)) * uOpacity, 0.0, 0.94);
            if (alpha < 0.01) discard;
            gl_FragColor = vec4(clamp(finalCol, 0.0, 1.0), alpha);
        }
    """.trimIndent()

    val SPARK_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform vec2 uPlaneScale;
        uniform float uPointSizeScale;
        attribute vec3 aSparkPos;
        attribute float aSparkLife;
        attribute float aSparkSize;
        varying float vLife;
        void main() {
            vLife = aSparkLife;
            gl_Position = uMvp * vec4(aSparkPos.x * uPlaneScale.x, aSparkPos.y * uPlaneScale.y, aSparkPos.z, 1.0);
            gl_PointSize = clamp(aSparkSize * uPointSizeScale * (0.45 + aSparkLife * 0.85), 1.5, 18.0);
        }
    """.trimIndent()

    val SPARK_FRAGMENT_SHADER = """
        precision mediump float;
        uniform float uAlpha;
        varying float vLife;
        void main() {
            if (vLife <= 0.01) discard;
            vec2 p = gl_PointCoord - vec2(0.5);
            float d = dot(p, p);
            if (d > 0.25) discard;
            float core = 1.0 - smoothstep(0.02, 0.25, d);
            vec3 col = mix(vec3(0.95, 0.20, 0.03), vec3(1.0, 0.92, 0.55), clamp(vLife * 1.15, 0.0, 1.0));
            gl_FragColor = vec4(col, core * core * vLife * uAlpha);
        }
    """.trimIndent()

    val FIRE_LAYER_VERTEX_SHADER = FLUID_QUAD_VERTEX_SHADER
    val SMOKE_LAYER_VERTEX_SHADER = FLUID_QUAD_VERTEX_SHADER
}

internal class FireSparkSystem(private val maxSparks: Int = 180) {
    private val posX = FloatArray(maxSparks)
    private val posY = FloatArray(maxSparks)
    private val posZ = FloatArray(maxSparks)
    private val velX = FloatArray(maxSparks)
    private val velY = FloatArray(maxSparks)
    private val velZ = FloatArray(maxSparks)
    private val life = FloatArray(maxSparks)
    private val decay = FloatArray(maxSparks)
    private val sizes = FloatArray(maxSparks)

    private var cursor = 0
    private val cpuData = FloatArray(maxSparks * 5) // x, y, z, life, size
    val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(cpuData.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private val rng = Random(42)
    private var slowSpawnAccum = 0f

    fun spawnSlowBurnEmbers(
        dtSec: Float,
        fireOrigin: FireOrigin,
        amount: Float,
        depthStrength: Float,
        tiltLeanX: Float = 0f
    ) {
        slowSpawnAccum += dtSec * (3.5f + amount * 6.0f)
        val emitCount = slowSpawnAccum.toInt().coerceAtMost(3)
        if (emitCount <= 0) return
        slowSpawnAccum -= emitCount
        repeat(emitCount) {
            val idx = cursor
            cursor = (cursor + 1) % maxSparks
            val spawnTop = when (fireOrigin) {
                FireOrigin.TOP -> true
                FireOrigin.SIDES -> false
                FireOrigin.SIDES_AND_TOP -> rng.nextFloat() < 0.52f
            }
            if (spawnTop) {
                posX[idx] = rng.nextFloat() * 1.76f - 0.88f
                posY[idx] = 0.88f + rng.nextFloat() * 0.14f
                velX[idx] = (rng.nextFloat() - 0.5f) * 0.16f + tiltLeanX * 0.35f
            } else {
                val left = rng.nextBoolean()
                posX[idx] = if (left) (-0.98f - rng.nextFloat() * 0.08f) else (0.98f + rng.nextFloat() * 0.08f)
                posY[idx] = -0.82f + rng.nextFloat() * 1.68f
                velX[idx] = (if (left) -1f else 1f) * (0.04f + rng.nextFloat() * 0.12f) + tiltLeanX * 0.35f
            }
            posZ[idx] = (0.08f + rng.nextFloat() * 0.22f) * depthStrength.coerceAtLeast(0.18f) + 0.04f
            velY[idx] = 0.28f + rng.nextFloat() * 0.38f
            velZ[idx] = (rng.nextFloat() - 0.5f) * 0.08f
            life[idx] = 0.72f + rng.nextFloat() * 0.22f
            decay[idx] = 0.42f + rng.nextFloat() * 0.35f
            sizes[idx] = 2.8f + rng.nextFloat() * 4.0f
        }
    }

    fun spawnBurst(count: Int, depthStrength: Float, intensity: Float, tiltLeanX: Float = 0f) {
        val safeCount = count.coerceIn(1, maxSparks)
        repeat(safeCount) {
            val idx = cursor
            cursor = (cursor + 1) % maxSparks
            posX[idx] = (rng.nextFloat() * 1.8f - 0.9f)
            posY[idx] = -0.95f + rng.nextFloat() * 0.38f
            posZ[idx] = (0.18f + rng.nextFloat() * 0.58f) * depthStrength.coerceAtLeast(0.28f) + 0.08f
            velX[idx] = (rng.nextFloat() - 0.5f) * 0.55f * intensity + tiltLeanX * 0.85f
            velY[idx] = (0.75f + rng.nextFloat() * 1.25f) * intensity.coerceIn(0.6f, 1.6f)
            velZ[idx] = (rng.nextFloat() - 0.25f) * 0.28f
            life[idx] = 0.85f + rng.nextFloat() * 0.15f
            decay[idx] = 0.48f + rng.nextFloat() * 0.55f
            sizes[idx] = 4.5f + rng.nextFloat() * 6.5f
        }
    }

    fun stepAndBuildBuffer(
        dtSec: Float,
        phase: Float,
        gravityX: Float = 0f,
        gravityY: Float = -1f,
        weight: Float = 1.0f,
        thickness: Float = 1.0f
    ): Int {
        var active = 0
        var ptr = 0
        val drag = (1f - (0.75f * thickness.coerceIn(0.2f, 2.0f)) * dtSec).coerceIn(0.45f, 0.995f)
        val gravFactor = 0.45f * weight.coerceIn(0.2f, 2.5f)
        val buoyancyY = 0.72f * weight.coerceIn(0.2f, 2.5f)

        for (i in 0 until maxSparks) {
            val l = life[i]
            if (l <= 0.01f) continue
            val nextL = l - decay[i] * dtSec
            if (nextL <= 0.01f) {
                life[i] = 0f
                continue
            }
            life[i] = nextL
            val swirl = sin(phase * 2.6f + i * 0.7f) * 0.22f
            // Sparks experience calibrated gravity + thermal upward buoyancy + air drag
            velX[i] = (velX[i] + (gravityX * gravFactor + swirl * 0.30f) * dtSec) * drag
            velY[i] = (velY[i] + (buoyancyY + gravityY * gravFactor) * dtSec) * drag
            velZ[i] *= drag

            posX[i] = (posX[i] + velX[i] * dtSec).coerceIn(-1.18f, 1.18f)
            posY[i] = (posY[i] + velY[i] * dtSec).coerceIn(-1.02f, 1.48f)
            posZ[i] += velZ[i] * dtSec

            cpuData[ptr++] = posX[i]
            cpuData[ptr++] = posY[i]
            cpuData[ptr++] = posZ[i]
            cpuData[ptr++] = nextL
            cpuData[ptr++] = sizes[i]
            active++
        }
        if (active > 0) {
            vertexBuffer.position(0)
            vertexBuffer.put(cpuData, 0, ptr)
            vertexBuffer.position(0)
        }
        return active
    }

    fun clear() {
        life.fill(0f)
    }
}
