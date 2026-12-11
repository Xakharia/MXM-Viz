package com.example.ui.visualizer

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.sin
import kotlin.random.Random

internal object DepthMaterialShaders {

    /**
     * BOTTOM LAYER — SHARP ALBUM-ART IMAGE MESH
     * Shaped purely by estimated depth. Materials and drum hits NEVER recolor, distort, or move it.
     */
    val IMAGE_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform float uDepthStrength;
        uniform float uPlaneScale;

        attribute vec2 aGridPos;
        attribute vec2 aTexCoord;
        attribute float aDepth;

        varying vec2 vTexCoord;

        void main() {
            float z = aDepth * uDepthStrength * 0.58;
            vec3 pos = vec3(aGridPos.x * uPlaneScale, aGridPos.y * uPlaneScale, z);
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
        uniform float uPlaneScale;
        uniform float uPointScale;

        attribute vec4 aPosRadius; // x, y, z, radius
        attribute vec4 aVelGlow;   // vx, vy, vz, rippleGlow
        attribute vec4 aMeta;      // seed1, seed2, activeFlag, groundZ

        varying float vHeightAbove;
        varying float vFade;

        void main() {
            if (abs(aMeta.z) < 0.5) {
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
                aPosRadius.x * uPlaneScale + shadowOffset.x,
                aPosRadius.y * uPlaneScale + shadowOffset.y,
                groundZ + 0.0025
            );
            float fallFade = aMeta.z < -0.5 ? clamp(1.0 + (aPosRadius.z - groundZ) * 1.6, 0.0, 1.0) : 1.0;
            vHeightAbove = heightAbove;
            vFade = fallFade;

            gl_Position = uMvp * vec4(shadowPos, 1.0);
            float sizeBoost = 1.45 + clamp(heightAbove * 2.8, 0.0, 1.2);
            gl_PointSize = clamp((aPosRadius.w * sizeBoost * uPointScale) / max(0.35, gl_Position.w), 2.0, 18.0) * fallFade;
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
        uniform float uPlaneScale;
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
            if (abs(aMeta.z) < 0.5) {
                gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
                gl_PointSize = 0.0;
                vSeed1 = 0.0;
                vSeed2 = 0.0;
                vRippleGlow = 0.0;
                vFade = 0.0;
                return;
            }
            float fallFade = aMeta.z < -0.5 ? clamp(1.0 + (aPosRadius.z + 0.15) * 1.15, 0.0, 1.0) : 1.0;
            vSeed1 = aMeta.x;
            vSeed2 = aMeta.y;
            vRippleGlow = aVelGlow.w;
            vFade = fallFade;

            vec3 worldPos = vec3(aPosRadius.x * uPlaneScale, aPosRadius.y * uPlaneScale, aPosRadius.z);
            gl_Position = uMvp * vec4(worldPos, 1.0);
            float glintBoost = 1.0 + uHat * 0.14;
            gl_PointSize = clamp((aPosRadius.w * 1.55 * glintBoost * uPointScale) / max(0.35, gl_Position.w), 1.8, 14.5) * fallFade;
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
     * TOP LAYER 2 — WATER
     * Independent transparent undulating surface with Fresnel specular highlights floating
     * in front of the image. Kick makes concentric rings; snare fine ripples; hi-hat sparkles.
     * Tilting sloshes the water toward the low side and drains/evaporates from the high side.
     */
    val WATER_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform float uDepthStrength;
        uniform float uPlaneScale;
        uniform float uPhase;
        uniform float uIntensity;
        uniform float uKick;
        uniform float uSnare;
        uniform float uKickRingRadius;
        uniform float uSnarePhase;
        uniform vec2 uTiltGravity;

        attribute vec2 aGridPos;
        attribute float aBaseDepth;
        attribute float aSeed;

        varying vec2 vGridPos;
        varying float vCrest;
        varying float vKickRing;
        varying float vSubDepth;
        varying float vSeed;

        void main() {
            float dist = length(aGridPos);
            float baseSwell = sin(aGridPos.x * 4.4 + uPhase * 1.45) * cos(aGridPos.y * 4.2 - uPhase * 1.15) * 0.024;

            float kickEnv = exp(-abs(dist - uKickRingRadius) * 5.0) * uKick;
            float kickWave = sin((dist - uKickRingRadius) * 22.0) * kickEnv * 0.11;

            float fine1 = sin(length(aGridPos - vec2(0.34, 0.20)) * 34.0 - uSnarePhase * 18.0);
            float fine2 = sin(length(aGridPos + vec2(0.28, 0.25)) * 30.0 - uSnarePhase * 16.0);
            float snareFine = (fine1 + fine2) * 0.5 * uSnare * exp(-dist * 0.50) * 0.055;

            // Tilt shifts water elevation toward the low tilted edge
            float tiltSlosh = dot(aGridPos, uTiltGravity) * 0.14;

            float disp = (baseSwell + kickWave + snareFine) * uIntensity + tiltSlosh;
            float z = (0.18 + aBaseDepth * 0.42) * max(0.32, uDepthStrength) + 0.09 + disp;

            vGridPos = aGridPos;
            vCrest = clamp(abs(kickWave) * 7.5 + abs(snareFine) * 10.0 + abs(baseSwell) * 6.0, 0.0, 1.4);
            vKickRing = kickEnv;
            vSubDepth = clamp(0.55 + dot(aGridPos, uTiltGravity) * 0.75 + disp * 2.0, 0.0, 1.2);
            vSeed = aSeed;

            gl_Position = uMvp * vec4(aGridPos.x * uPlaneScale, aGridPos.y * uPlaneScale, z, 1.0);
        }
    """.trimIndent()

    val WATER_FRAGMENT_SHADER = """
        precision mediump float;
        uniform float uOpacity;
        uniform float uPhase;
        uniform float uHat;
        uniform float uSnare;
        uniform vec3 uPrimary;
        uniform vec3 uSecondary;

        varying vec2 vGridPos;
        varying float vCrest;
        varying float vKickRing;
        varying float vSubDepth;
        varying float vSeed;

        void main() {
            // Draining / evaporating off the high tilted side reveals the image underneath
            float poolMask = smoothstep(0.04, 0.55, vSubDepth);
            if (poolMask <= 0.01) discard;

            float caustic = pow(clamp(sin(vGridPos.x * 16.0 + uPhase * 2.2) * cos(vGridPos.y * 15.0 - uPhase * 1.9) * 0.5 + 0.5, 0.001, 1.0), 5.0);
            vec3 waterBase = mix(vec3(0.10, 0.45, 0.72), mix(uPrimary, vec3(0.45, 0.88, 1.0), 0.65), 0.55);
            vec3 specular = vec3(0.84, 0.97, 1.0) * (vCrest * 0.45 + vKickRing * 0.55 + caustic * 0.30);

            // Hi-hat surface sparkles + snare shimmer
            float shimmerCell = sin(vGridPos.x * 48.0 + uPhase * 15.0) * cos(vGridPos.y * 44.0 - uPhase * 13.0);
            float hatSparkle = pow(max(0.001, shimmerCell), 12.0) * (0.25 + uHat * 2.5 + uSnare * 0.45);
            specular += vec3(1.0, 1.0, 1.0) * hatSparkle;

            vec3 col = clamp(waterBase * 0.48 + specular, 0.0, 1.0);
            float alpha = clamp((0.16 + vCrest * 0.24 + vKickRing * 0.22 + hatSparkle * 0.42 + caustic * 0.12) * uOpacity * poolMask, 0.0, 0.88);
            if (alpha < 0.01) discard;
            gl_FragColor = vec4(col, alpha);
        }
    """.trimIndent()

    /**
     * TOP LAYER 3 — FIRE
     * Flames rising cleanly from the bottom edge in front of the image.
     * Kick turns deep red; snare turns blue; hi-hat throws rising coal sparks.
     * Tilting bends and evaporates flames off the image.
     */
    val FIRE_LAYER_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform float uLayerZ;
        uniform float uQuadExtent;
        attribute vec2 aQuadPos;
        varying vec2 vUv;
        void main() {
            vUv = aQuadPos * 0.5 + 0.5;
            gl_Position = uMvp * vec4(aQuadPos.x * uQuadExtent, aQuadPos.y * uQuadExtent, uLayerZ, 1.0);
        }
    """.trimIndent()

    val FIRE_LAYER_FRAGMENT_SHADER = """
        precision mediump float;
        uniform float uPhase;
        uniform float uLayerNorm;
        uniform float uOpacity;
        uniform float uIntensity;
        uniform float uKick;
        uniform float uFireRedShift;
        uniform float uFireBlueShift;
        uniform float uTiltLeanX;
        uniform float uEvaporate;

        varying vec2 vUv;

        float hash(vec2 p) {
            p = fract(p * vec2(127.1, 311.7));
            p += dot(p, p + 34.5);
            return fract(p.x * p.y);
        }

        float valueNoise(vec2 p) {
            vec2 i = floor(p);
            vec2 f = fract(p);
            vec2 u = f * f * (3.0 - 2.0 * f);
            return mix(
                mix(hash(i), hash(i + vec2(1.0, 0.0)), u.x),
                mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), u.x),
                u.y
            );
        }

        float fbm(vec2 p) {
            float v = 0.0;
            float a = 0.54;
            for (int i = 0; i < 3; i++) {
                v += a * valueNoise(p);
                p = p * 2.06 + vec2(3.1, -1.7);
                a *= 0.5;
            }
            return v;
        }

        void main() {
            // Shift UV so flames rise from the bottom (vUv.y = 0) and lean with tilt
            float height = vUv.y;
            vec2 leaned = vec2(
                vUv.x - uTiltLeanX * height * (0.45 + uLayerNorm * 0.35),
                height
            );

            vec2 flameCoord = vec2(
                leaned.x * (4.2 + uLayerNorm * 1.8) + uLayerNorm * 2.7,
                leaned.y * 3.1 - uPhase * (2.3 + uLayerNorm * 0.45)
            );
            float n = fbm(flameCoord);
            float nFine = fbm(flameCoord * 2.1 - vec2(0.0, uPhase * 1.9));

            float surge = 0.54 + uKick * 0.28 * uIntensity;
            float heightMask = 1.0 - smoothstep(0.04, surge * (1.0 - uEvaporate * 0.55), height + (n - 0.5) * 0.45);
            float tongue = smoothstep(0.28, 0.82, n * 0.65 + nFine * 0.35) * heightMask;

            if (tongue <= 0.02) discard;

            vec3 warmFlame = mix(vec3(0.95, 0.22, 0.02), vec3(1.0, 0.84, 0.24), clamp(tongue * 1.25 - height * 0.4, 0.0, 1.0));
            vec3 deepRedFlame = mix(vec3(0.58, 0.01, 0.01), vec3(1.0, 0.14, 0.03), tongue);
            vec3 blueFlame = mix(vec3(0.08, 0.34, 1.0), vec3(0.62, 0.94, 1.0), tongue);

            vec3 col = mix(warmFlame, deepRedFlame, clamp(uFireRedShift, 0.0, 1.0));
            col = mix(col, blueFlame, clamp(uFireBlueShift, 0.0, 1.0));

            float evapFade = 1.0 - clamp(uEvaporate * 0.78, 0.0, 0.88);
            float alpha = clamp(tongue * (0.50 + uLayerNorm * 0.18) * uOpacity * evapFade, 0.0, 0.90);
            if (alpha < 0.01) discard;
            gl_FragColor = vec4(clamp(col, 0.0, 1.0), alpha);
        }
    """.trimIndent()

    val SPARK_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform float uPointSizeScale;
        attribute vec3 aSparkPos;
        attribute float aSparkLife;
        attribute float aSparkSize;
        varying float vLife;
        void main() {
            vLife = aSparkLife;
            gl_Position = uMvp * vec4(aSparkPos, 1.0);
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

    /**
     * TOP LAYER 4 — SMOKE
     * Staggered depth-tested animated noise layers over the depth-written bottom image.
     * Kick billows outward; snare swirls; hi-hat lights small wisps.
     * Tilting pushes smoke aside / evaporates to reveal image, slowly returning when still.
     */
    val SMOKE_LAYER_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform float uLayerZ;
        uniform float uQuadExtent;
        attribute vec2 aQuadPos;
        varying vec2 vUv;
        void main() {
            vUv = aQuadPos * 0.5 + 0.5;
            gl_Position = uMvp * vec4(aQuadPos.x * uQuadExtent, aQuadPos.y * uQuadExtent, uLayerZ, 1.0);
        }
    """.trimIndent()

    val SMOKE_LAYER_FRAGMENT_SHADER = """
        precision mediump float;
        uniform float uPhase;
        uniform float uLayerNorm;
        uniform float uLayerSpeed;
        uniform float uSmokeDensity;
        uniform float uSmokeThinning;
        uniform vec2 uSmokeDrift;
        uniform float uKickBillow;
        uniform float uSnareSwirl;
        uniform float uHatWisp;
        uniform vec3 uPrimary;
        uniform vec3 uSecondary;
        uniform float uAlpha;

        varying vec2 vUv;

        float hash(vec2 p) {
            p = fract(p * vec2(234.34, 435.345));
            p += dot(p, p + 34.23);
            return fract(p.x * p.y);
        }

        float valueNoise(vec2 p) {
            vec2 i = floor(p);
            vec2 f = fract(p);
            vec2 u = f * f * (3.0 - 2.0 * f);
            float a = hash(i);
            float b = hash(i + vec2(1.0, 0.0));
            float c = hash(i + vec2(0.0, 1.0));
            float d = hash(i + vec2(1.0, 1.0));
            return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
        }

        float fbm(vec2 p) {
            float v = 0.0;
            float amp = 0.52;
            mat2 rot = mat2(0.80, -0.60, 0.60, 0.80);
            for (int i = 0; i < 3; i++) {
                v += amp * valueNoise(p);
                p = rot * p * 2.04 + vec2(1.7, 9.2);
                amp *= 0.5;
            }
            return v;
        }

        void main() {
            vec2 centered = vUv - vec2(0.5);
            float dist = length(centered);

            vec2 radialDir = centered / max(dist, 0.001);
            vec2 uv = centered - radialDir * (uKickBillow * 0.24 * (0.65 + uLayerNorm * 0.55));

            float swirlAngle = uSnareSwirl * exp(-dist * 2.1) * (1.8 + uLayerNorm * 1.1);
            float cs = cos(swirlAngle);
            float sn = sin(swirlAngle);
            uv = mat2(cs, -sn, sn, cs) * uv;

            uv -= uSmokeDrift * uLayerSpeed;

            vec2 noiseCoord = uv * (2.8 + uLayerNorm * 1.45) + vec2(
                uPhase * (0.14 + uLayerNorm * 0.07) + uLayerNorm * 5.3,
                -uPhase * (0.11 + uLayerNorm * 0.06) + uLayerNorm * 3.1
            );
            float n1 = fbm(noiseCoord);
            float n2 = fbm(noiseCoord * 1.75 - vec2(uPhase * 0.28, uPhase * 0.19));
            float cloud = clamp(n1 * 0.66 + n2 * 0.34, 0.0, 1.0);

            float vignette = 1.0 - smoothstep(0.45, 0.94, dist);
            float revealFactor = 1.0 - clamp(uSmokeThinning * (0.65 + uLayerNorm * 0.35), 0.0, 0.92);
            float densityAlpha = smoothstep(0.28 - uSmokeDensity * 0.14, 0.88, cloud) *
                clamp(uSmokeDensity, 0.0, 1.5) * 0.44 * vignette * revealFactor;

            float wisp = smoothstep(0.58, 0.86, n2) * uHatWisp * 1.25;
            vec3 smokeBase = mix(vec3(0.18, 0.21, 0.28), mix(uSecondary, uPrimary, uLayerNorm), 0.36);
            vec3 col = smokeBase * (0.85 + uKickBillow * 0.45) + mix(uPrimary, vec3(0.95, 0.98, 1.0), 0.6) * wisp;

            float finalAlpha = clamp(densityAlpha + wisp * 0.26 * revealFactor, 0.0, 0.84) * uAlpha;
            if (finalAlpha < 0.01) discard;
            gl_FragColor = vec4(clamp(col, 0.0, 1.0), finalAlpha);
        }
    """.trimIndent()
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
            velX[idx] = (rng.nextFloat() - 0.5f) * 0.45f * intensity + tiltLeanX * 0.85f
            velY[idx] = (0.70f + rng.nextFloat() * 1.15f) * intensity.coerceIn(0.6f, 1.6f)
            velZ[idx] = (rng.nextFloat() - 0.25f) * 0.28f
            life[idx] = 0.85f + rng.nextFloat() * 0.15f
            decay[idx] = 0.50f + rng.nextFloat() * 0.60f
            sizes[idx] = 4.5f + rng.nextFloat() * 6.5f
        }
    }

    fun stepAndBuildBuffer(dtSec: Float, phase: Float): Int {
        var active = 0
        var ptr = 0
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
            posX[i] += (velX[i] + swirl) * dtSec
            posY[i] += velY[i] * dtSec
            posZ[i] += velZ[i] * dtSec
            velY[i] *= (1f - 0.18f * dtSec).coerceAtLeast(0.5f)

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
