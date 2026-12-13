package com.example.ui.visualizer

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

        varying vec2 vTexCoord;

        void main() {
            vec3 texel = texture2D(uTexture, vTexCoord).rgb;
            gl_FragColor = vec4(clamp(texel * uBrightness, 0.0, 1.0), 1.0);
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
            vFade = 1.0;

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
     * directional lighting, snare shock highlights, and hi-hat specular glints.
     */
    val SAND_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform vec2 uPlaneScale;
        uniform float uPointScale;
        uniform float uHat;

        attribute vec4 aPosRadius; // x, y, z, radius
        attribute vec4 aVelGlow;   // vx, vy, vz, rippleGlow
        attribute vec4 aMeta;      // seed1, seed2, activeFlag, groundZ

        varying float vSeed1;
        varying float vSeed2;
        varying float vRippleGlow;
        varying float vFade;

        void main() {
            if (aMeta.z < 0.5) {
                gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
                gl_PointSize = 0.0;
                vSeed1 = 0.0;
                vSeed2 = 0.0;
                vRippleGlow = 0.0;
                vFade = 0.0;
                return;
            }
            vSeed1 = aMeta.x;
            vSeed2 = aMeta.y;
            vRippleGlow = aVelGlow.w;
            vFade = 1.0;

            vec3 worldPos = vec3(aPosRadius.x * uPlaneScale.x, aPosRadius.y * uPlaneScale.y, aPosRadius.z);
            gl_Position = uMvp * vec4(worldPos, 1.0);
            float glintBoost = 1.0 + uHat * 0.14;
            gl_PointSize = clamp((aPosRadius.w * 1.55 * glintBoost * uPointScale) / max(0.35, gl_Position.w), 1.8, 14.5);
        }
    """.trimIndent()

    val SAND_FRAGMENT_SHADER = """
        precision mediump float;
        uniform float uOpacity;
        uniform float uPhase;
        uniform float uIntensity;
        uniform float uHat;
        uniform vec3 uPrimary;

        varying float vSeed1;
        varying float vSeed2;
        varying float vRippleGlow;
        varying float vFade;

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

            float edge = 1.0 - smoothstep(0.74, 1.0, rr);

            // Faceted micro-normal for crisp directional grain lighting
            float facetX = p.x * 2.5 + cos(ang * 3.0 + vSeed1 * 9.0) * 0.28;
            float facetY = -p.y * 2.5 + sin(ang * 4.0 + vSeed2 * 8.0) * 0.28;
            float facetZ = sqrt(max(0.08, 1.0 - min(0.92, rr * rr)));
            vec3 N = normalize(vec3(facetX, facetY, facetZ));
            vec3 L = normalize(vec3(0.45, 0.58, 0.72));
            vec3 V = vec3(0.0, 0.0, 1.0);
            vec3 H = normalize(L + V);

            float diffuse = clamp(dot(N, L), 0.16, 1.0);
            float rim = pow(clamp(1.0 - N.z, 0.001, 1.0), 2.2) * 0.28;
            float microSpec = pow(clamp(dot(N, H), 0.001, 1.0), 14.0) * 0.34;

            // Varied natural mineral sand palette (quartz, golden ochre, umber) + subtle album warmth
            vec3 umber = vec3(0.58, 0.43, 0.26);
            vec3 warmGold = vec3(0.89, 0.74, 0.48);
            vec3 quartz = vec3(0.96, 0.90, 0.76);
            vec3 mineral = mix(mix(umber, warmGold, vSeed1), quartz, smoothstep(0.65, 1.0, vSeed2));
            vec3 baseColor = mix(mineral, mix(mineral, uPrimary, 0.35), 0.16);

            vec3 lit = baseColor * (0.42 + diffuse * 0.76) + vec3(1.0, 0.96, 0.86) * (microSpec + rim);
            lit += vec3(0.28, 0.24, 0.15) * vRippleGlow;

            // Hi-hat faceted mineral glints
            float facetAlign = pow(clamp(dot(N, H), 0.001, 1.0), 6.0);
            float sparkleWave = max(0.001, sin(vSeed1 * 237.0 + vSeed2 * 91.0 + uPhase * 19.0));
            float glint = pow(sparkleWave, 8.0) * facetAlign * (0.18 + uHat * 3.1) * uIntensity;
            lit += vec3(1.0, 0.98, 0.88) * glint;

            float alpha = clamp(edge * vFade * uOpacity * (0.78 + vSeed2 * 0.20 + glint * 0.30), 0.0, 0.98);
            if (alpha < 0.02) discard;
            gl_FragColor = vec4(clamp(lit, 0.0, 1.0), alpha);
        }
    """.trimIndent()

    /**
     * TOP LAYER 2A — WATER OFFSCREEN METABALL SPLAT PASS
     * Renders PBF 2D water particles into an offscreen FBO in simulation [-1, 1] plane coordinates.
     */
    val WATER_SPLAT_VERTEX_SHADER = """
        uniform float uPointSize;
        attribute vec4 aParticle; // x, y, speed, energy
        varying float vSpeed;
        varying float vEnergy;
        void main() {
            vSpeed = aParticle.z;
            vEnergy = aParticle.w;
            gl_Position = vec4(aParticle.xy, 0.0, 1.0);
            gl_PointSize = uPointSize;
        }
    """.trimIndent()

    val WATER_SPLAT_FRAGMENT_SHADER = """
        precision mediump float;
        varying float vSpeed;
        varying float vEnergy;
        void main() {
            vec2 p = gl_PointCoord - vec2(0.5);
            float r2 = dot(p, p);
            if (r2 > 0.25) discard;
            float w = exp(-r2 * 15.5) * (1.0 - smoothstep(0.16, 0.25, r2));
            gl_FragColor = vec4(
                w * 0.48,
                w * clamp(vSpeed * 0.45, 0.0, 1.0),
                w * clamp(vEnergy, 0.0, 1.0),
                1.0
            );
        }
    """.trimIndent()

    /**
     * TOP LAYER 2B — WATER SEPARABLE GAUSSIAN BLUR PASS
     */
    val WATER_BLUR_VERTEX_SHADER = """
        attribute vec2 aQuadPos;
        varying vec2 vUv;
        void main() {
            vUv = aQuadPos * 0.5 + 0.5;
            gl_Position = vec4(aQuadPos, 0.0, 1.0);
        }
    """.trimIndent()

    val WATER_BLUR_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uSourceTex;
        uniform vec2 uTexelStep;
        varying vec2 vUv;
        void main() {
            vec4 sum = texture2D(uSourceTex, vUv) * 0.26;
            sum += texture2D(uSourceTex, vUv - uTexelStep * 1.35) * 0.21;
            sum += texture2D(uSourceTex, vUv + uTexelStep * 1.35) * 0.21;
            sum += texture2D(uSourceTex, vUv - uTexelStep * 2.80) * 0.16;
            sum += texture2D(uSourceTex, vUv + uTexelStep * 2.80) * 0.16;
            gl_FragColor = sum;
        }
    """.trimIndent()

    /**
     * TOP LAYER 2C — WATER METABALL THRESHOLD, FRESNEL HIGHLIGHTS, TRANSPARENCY & OPTIONAL REFRACTION
     */
    val WATER_COMPOSITE_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform float uDepthStrength;
        uniform vec2 uPlaneScale;

        attribute vec2 aGridPos;
        attribute vec2 aTexCoord;
        attribute float aDepth;

        varying vec2 vUv;
        varying vec2 vFluidUv;

        void main() {
            vUv = aTexCoord;
            vFluidUv = aGridPos * 0.5 + 0.5;
            float z = aDepth * uDepthStrength * 0.58 + 0.022;
            gl_Position = uMvp * vec4(aGridPos.x * uPlaneScale.x, aGridPos.y * uPlaneScale.y, z, 1.0);
        }
    """.trimIndent()

    val WATER_COMPOSITE_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uWaterTex;
        uniform sampler2D uImageTex;
        uniform vec2 uTexelSize;
        uniform float uOpacity;
        uniform float uRefractionEnabled;
        uniform float uPhase;
        uniform float uHat;
        uniform float uSnare;
        uniform vec3 uPrimary;
        uniform vec3 uSecondary;

        varying vec2 vUv;
        varying vec2 vFluidUv;

        void main() {
            vec4 sCenter = texture2D(uWaterTex, vFluidUv);
            float density = sCenter.r;
            // Smooth metaball threshold into a single cohesive liquid surface
            float surfaceMask = smoothstep(0.24, 0.37, density);
            if (surfaceMask <= 0.01) discard;

            float dL = texture2D(uWaterTex, vFluidUv - vec2(uTexelSize.x, 0.0)).r;
            float dR = texture2D(uWaterTex, vFluidUv + vec2(uTexelSize.x, 0.0)).r;
            float dD = texture2D(uWaterTex, vFluidUv - vec2(0.0, uTexelSize.y)).r;
            float dU = texture2D(uWaterTex, vFluidUv + vec2(0.0, uTexelSize.y)).r;

            vec3 N = normalize(vec3((dL - dR) * 4.5, (dD - dU) * 4.5, 0.42));
            vec3 V = vec3(0.0, 0.0, 1.0);
            vec3 L1 = normalize(vec3(0.45, 0.62, 0.72));
            vec3 H1 = normalize(L1 + V);

            float fresnel = pow(1.0 - clamp(dot(N, V), 0.0, 1.0), 2.4);
            float spec = pow(clamp(dot(N, H1), 0.001, 1.0), 36.0);
            float meniscusEdge = smoothstep(0.24, 0.34, density) * (1.0 - smoothstep(0.36, 0.58, density));

            vec3 tintBase = mix(vec3(0.08, 0.46, 0.78), mix(uPrimary, vec3(0.38, 0.88, 1.0), 0.60), 0.42);
            float flowEnergy = clamp(sCenter.g, 0.0, 1.0);
            float splashSpark = clamp(sCenter.b, 0.0, 1.0);

            float shimmer = pow(
                max(0.001, sin(vFluidUv.x * 58.0 + uPhase * 11.0) * cos(vFluidUv.y * 54.0 - uPhase * 9.5)),
                10.0
            ) * (0.14 + uHat * 2.1 + uSnare * 0.40 + splashSpark * 0.65);

            vec3 surfaceHighlight = vec3(0.86, 0.97, 1.0) * (
                fresnel * 0.68 +
                meniscusEdge * 0.48 +
                spec * 0.92 +
                flowEnergy * 0.22 +
                shimmer
            );

            vec3 finalCol;
            float finalAlpha;
            if (uRefractionEnabled > 0.5) {
                vec2 refrUv = clamp(vUv + N.xy * 0.036, vec2(0.002), vec2(0.998));
                vec3 under = texture2D(uImageTex, refrUv).rgb;
                float depthTint = clamp(density * 0.55, 0.14, 0.48);
                finalCol = mix(under, tintBase, depthTint) + surfaceHighlight;
                finalAlpha = clamp(surfaceMask * (0.86 + fresnel * 0.14) * uOpacity, 0.0, 0.96);
            } else {
                finalCol = tintBase * (0.42 + flowEnergy * 0.25) + surfaceHighlight;
                float baseBodyAlpha = clamp(0.18 + density * 0.24 + meniscusEdge * 0.32 + fresnel * 0.35 + spec * 0.45 + shimmer * 0.35, 0.0, 0.86);
                finalAlpha = clamp(surfaceMask * baseBodyAlpha * uOpacity, 0.0, 0.88);
            }

            if (finalAlpha < 0.01) discard;
            gl_FragColor = vec4(clamp(finalCol, 0.0, 1.0), finalAlpha);
        }
    """.trimIndent()

    /**
     * LEGACY WATER / FIRE / SMOKE SHADER ALIASES (preserved cleanly alongside new FBO / Stable Fluids shaders)
     */
    val WATER_VERTEX_SHADER = WATER_COMPOSITE_VERTEX_SHADER
    val WATER_FRAGMENT_SHADER = WATER_COMPOSITE_FRAGMENT_SHADER

    /**
     * TOP LAYER 3 & 4 — SHARED UNCROPPED QUAD VERTEX SHADER FOR 128x256 STABLE FLUIDS SOLVER
     */
    val FLUID_QUAD_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform float uLayerZ;
        uniform vec2 uQuadExtent;
        attribute vec2 aQuadPos;
        varying vec2 vUv;
        void main() {
            vUv = aQuadPos * 0.5 + 0.5;
            gl_Position = uMvp * vec4(aQuadPos.x * uQuadExtent.x, aQuadPos.y * uQuadExtent.y, uLayerZ, 1.0);
        }
    """.trimIndent()

    /**
     * TOP LAYER 3 — STABLE FLUIDS FIRE SHADER (COLOR BY TEMPERATURE + KICK RED BURST + SNARE BLUE FLAMES)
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
            float temp = clamp(data.r * 1.45, 0.0, 1.35);
            float fuel = clamp(data.g * 1.35, 0.0, 1.25);
            float redShift = clamp(data.b * 1.35 + uFireRedBoost * 0.38, 0.0, 1.0);
            float blueShift = clamp(data.a * 1.45 + uFireBlueBoost * 0.45, 0.0, 1.0);

            float heat = max(temp, fuel * 0.72);
            if (heat <= 0.03) discard;

            // Physical blackbody ramp: dark cherry -> amber-orange -> yellow-white incandescent core
            vec3 colCrimson = vec3(0.42, 0.02, 0.01);
            vec3 colOrange  = vec3(1.00, 0.42, 0.04);
            vec3 colCore    = vec3(1.00, 0.94, 0.68);
            vec3 baseFire = mix(colCrimson, colOrange, smoothstep(0.05, 0.45, heat));
            baseFire = mix(baseFire, colCore, smoothstep(0.48, 1.05, heat));

            // Kick: burst of deep red fuel
            vec3 deepRedFire = mix(vec3(0.32, 0.0, 0.0), vec3(0.98, 0.12, 0.03), clamp(heat * 1.1, 0.0, 1.0));
            // Snare: turn flames vivid cobalt / cyan blue
            vec3 blueFire = mix(vec3(0.06, 0.24, 0.96), vec3(0.58, 0.94, 1.0), clamp(heat * 1.05, 0.0, 1.0));

            vec3 finalCol = mix(baseFire, deepRedFire, redShift * 0.85);
            finalCol = mix(finalCol, blueFire, blueShift * 0.92);

            float edgeSoft = smoothstep(0.03, 0.24, heat);
            float alpha = clamp(edgeSoft * (0.48 + heat * 0.46) * uOpacity, 0.0, 0.94);
            if (alpha < 0.01) discard;
            gl_FragColor = vec4(clamp(finalCol, 0.0, 1.0), alpha);
        }
    """.trimIndent()

    /**
     * TOP LAYER 4 — STABLE FLUIDS SMOKE SHADER (DENSITY + DIRECTIONAL LIGHT SHADING + HI-HAT WISPS)
     */
    val FLUID_SMOKE_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uFluidTex;
        uniform vec2 uTexelSize;
        uniform float uOpacity;
        uniform vec3 uPrimary;
        uniform vec3 uSecondary;
        uniform float uHat;
        varying vec2 vUv;

        void main() {
            vec4 data = texture2D(uFluidTex, vUv);
            float density = clamp(data.r * 1.35, 0.0, 1.25);
            if (density <= 0.025) discard;

            float dL = texture2D(uFluidTex, vUv - vec2(uTexelSize.x, 0.0)).r;
            float dR = texture2D(uFluidTex, vUv + vec2(uTexelSize.x, 0.0)).r;
            float dD = texture2D(uFluidTex, vUv - vec2(0.0, uTexelSize.y)).r;
            float dU = texture2D(uFluidTex, vUv + vec2(0.0, uTexelSize.y)).r;

            // Compute volumetric self-shadowing & upper-right directional key light on the density gradient
            vec3 N = normalize(vec3((dL - dR) * 3.8, (dD - dU) * 3.8, 0.55));
            vec3 L = normalize(vec3(0.52, 0.68, 0.52));
            float diff = clamp(dot(N, L) * 0.5 + 0.5, 0.18, 1.0);
            float rimScatter = pow(clamp(1.0 - density, 0.0, 1.0), 1.6) * 0.35;

            float wisp = clamp(data.g + uHat * 0.28 * clamp(data.b * 1.6, 0.0, 1.0), 0.0, 1.0);
            vec3 shadowCol = mix(vec3(0.11, 0.13, 0.18), uSecondary * 0.35, 0.38);
            vec3 litCol = mix(vec3(0.68, 0.74, 0.82), mix(uPrimary, vec3(0.95, 0.97, 1.0), 0.58), 0.45);
            vec3 col = mix(shadowCol, litCol, diff) + vec3(0.92, 0.96, 1.0) * (wisp * 0.38 + rimScatter * 0.24);

            float alpha = clamp(smoothstep(0.025, 0.72, density) * 0.82 * uOpacity, 0.0, 0.88);
            if (alpha < 0.01) discard;
            gl_FragColor = vec4(clamp(col, 0.0, 1.0), alpha);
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

    fun spawnBurst(count: Int, depthStrength: Float, intensity: Float, tiltLeanX: Float = 0f) {
        val safeCount = count.coerceIn(1, maxSparks)
        repeat(safeCount) {
            val idx = cursor
            cursor = (cursor + 1) % maxSparks
            posX[idx] = (rng.nextFloat() * 1.8f - 0.9f)
            posY[idx] = -0.95f + rng.nextFloat() * 0.38f // emit from glowing embers near bottom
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
        val gravFactor = 0.55f * weight.coerceIn(0.2f, 2.5f)
        val buoyancyY = 1.15f * weight.coerceIn(0.2f, 2.5f)

        for (i in 0 until maxSparks) {
            val l = life[i]
            if (l <= 0.01f) continue
            val nextL = l - decay[i] * dtSec
            if (nextL <= 0.01f) {
                life[i] = 0f
                continue
            }
            life[i] = nextL
            val swirl = sin(phase * 4.2f + i * 0.7f) * 0.36f
            // Sparks experience calibrated gravity + thermal upward buoyancy + air drag
            velX[i] = (velX[i] + (gravityX * gravFactor + swirl * 0.35f) * dtSec) * drag
            velY[i] = (velY[i] + (buoyancyY + gravityY * gravFactor) * dtSec) * drag
            velZ[i] *= drag

            posX[i] = (posX[i] + velX[i] * dtSec).coerceIn(-0.99f, 0.99f)
            posY[i] = (posY[i] + velY[i] * dtSec).coerceIn(-1.02f, 1.05f)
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
