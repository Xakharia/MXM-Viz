package com.example.ui.visualizer

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

internal object DepthMaterialShaders {

    val PARTICLE_VERTEX_SHADER = """
        uniform mat4 uMvp;
        uniform float uDepthStrength;
        uniform float uPointSizeBase;
        uniform float uPlaneScale;
        uniform float uPhase;
        uniform float uIntensity;
        uniform float uBass;
        uniform float uKick;
        uniform float uSnare;
        uniform float uHat;
        uniform float uKickRingRadius;
        uniform float uSnareRingRadius;
        uniform float uSandShake;
        uniform int uMaterialMode;

        attribute vec2 aGridPos;
        attribute vec3 aColor;
        attribute float aDepth;
        attribute float aSeed;

        varying vec3 vColor;
        varying float vDepth;
        varying float vSeed;
        varying vec2 vGridPos;
        varying float vCrest;
        varying float vRipple;

        void main() {
            vec2 pos2 = aGridPos * uPlaneScale;
            float z = aDepth * uDepthStrength * (0.68 + uBass * 0.10);
            float crest = 0.0;
            float rippleAccent = 0.0;
            float dist = length(aGridPos);

            if (uMaterialMode == 0) {
                // SAND: kick shakes grains vertically/laterally & they settle; snare sends transverse ripple
                float grainAngle = aSeed * 6.283185 + uPhase * 34.0;
                float shakeAmp = uSandShake * (0.045 + aDepth * 0.055) * uIntensity;
                pos2.x += cos(grainAngle) * shakeAmp;
                pos2.y += sin(grainAngle * 1.17) * shakeAmp;
                z += abs(sin(grainAngle * 0.85)) * shakeAmp * 1.45;

                float snareWave = exp(-abs(dist - uSnareRingRadius) * 6.5) * uSnare;
                float snareOsc = sin((dist - uSnareRingRadius) * 28.0);
                z += snareWave * snareOsc * 0.085 * uIntensity;
                pos2 += normalize(aGridPos + vec2(0.0001)) * snareWave * snareOsc * 0.028;
                rippleAccent = snareWave * abs(snareOsc);
                crest = uSandShake;
            } else if (uMaterialMode == 1) {
                // WATER: gentle swell + kick concentric rings from center + snare fine ripples
                float baseSwell = sin(aGridPos.x * 4.5 + uPhase * 1.5) * cos(aGridPos.y * 4.5 - uPhase * 1.2) * 0.022;
                float kickEnv = exp(-abs(dist - uKickRingRadius) * 5.2) * uKick;
                float kickWave = sin((dist - uKickRingRadius) * 22.0) * kickEnv;
                float fine1 = sin(length(aGridPos - vec2(0.32, 0.18)) * 34.0 - uSnareRingRadius * 24.0);
                float fine2 = sin(length(aGridPos + vec2(0.28, 0.24)) * 30.0 - uSnareRingRadius * 22.0);
                float snareFine = (fine1 + fine2) * 0.5 * uSnare * exp(-dist * 0.55);

                float disp = (baseSwell + kickWave * 0.12 + snareFine * 0.055) * uIntensity;
                z += disp;
                pos2 += normalize(aGridPos + vec2(0.0001)) * kickWave * 0.032;
                crest = clamp(abs(kickWave) * 1.3 + abs(snareFine) * 1.1, 0.0, 1.5);
                rippleAccent = kickEnv;
            } else if (uMaterialMode == 2) {
                // FIRE: thermal updraft shimmer & kick heat lift
                float heatLift = sin(aGridPos.y * 9.0 - uPhase * 5.2 + aSeed * 8.0) * 0.022 * uIntensity;
                pos2.x += sin(aGridPos.y * 7.0 - uPhase * 4.5 + aSeed * 12.0) * (0.012 + uKick * 0.025);
                z += (uKick * 0.16 + heatLift) * (0.35 + aDepth * 0.65);
                crest = clamp(heatLift * 14.0 + uBass * 0.4, 0.0, 1.0);
            } else {
                // SMOKE: subtle breathing behind/inside depth-tested smoke volumes
                z += uKick * 0.12 * aDepth;
            }

            vColor = aColor;
            vDepth = aDepth;
            vSeed = aSeed;
            vGridPos = aGridPos;
            vCrest = crest;
            vRipple = rippleAccent;

            gl_Position = uMvp * vec4(pos2.x, pos2.y, z, 1.0);
            float sizeBoost = 1.0 + aDepth * 0.62 + (uMaterialMode == 0 ? uHat * 0.25 : 0.0);
            gl_PointSize = clamp(uPointSizeBase * sizeBoost, 1.6, 13.0);
        }
    """.trimIndent()

    val PARTICLE_FRAGMENT_SHADER = """
        precision mediump float;
        uniform float uBrightness;
        uniform float uAlpha;
        uniform float uPhase;
        uniform float uIntensity;
        uniform float uKick;
        uniform float uSnare;
        uniform float uHat;
        uniform float uFireRedShift;
        uniform float uFireBlueShift;
        uniform int uMaterialMode;

        varying vec3 vColor;
        varying float vDepth;
        varying float vSeed;
        varying vec2 vGridPos;
        varying float vCrest;
        varying float vRipple;

        float hash21(vec2 p) {
            p = fract(p * vec2(123.34, 456.21));
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        void main() {
            vec2 p = gl_PointCoord - vec2(0.5);
            float d = dot(p, p);
            if (d > 0.25) discard;
            float edge = 1.0 - smoothstep(0.11, 0.25, d);
            if (edge * uAlpha < 0.06) discard;

            vec3 base = vColor * (0.78 + vDepth * 0.34);

            if (uMaterialMode == 0) {
                // SAND: warm subtle grain variation + crisp hi-hat glints
                vec3 sandTint = mix(vec3(0.92, 0.78, 0.56), vec3(1.0, 0.90, 0.68), vSeed);
                base = mix(base, base * sandTint * 1.15, 0.34) + vec3(0.18, 0.14, 0.08) * vRipple;
                float sparkleWave = max(0.0, sin(vSeed * 211.0 + uPhase * 24.0) * cos(vGridPos.x * 17.0 - vGridPos.y * 13.0 + uPhase * 9.0));
                float glint = pow(max(sparkleWave, 0.0001), 10.0) * (0.35 + uHat * 2.2) * uIntensity;
                base += vec3(1.0, 0.96, 0.82) * glint;
            } else if (uMaterialMode == 1) {
                // WATER: cool glossy Fresnel tint + ripple specular + hi-hat highlights
                vec3 waterTint = vec3(0.45, 0.85, 1.0);
                base = mix(base, base * 0.72 + waterTint * 0.38, 0.25 + vRipple * 0.35);
                float caustic = clamp(vCrest * 0.55, 0.0, 0.9);
                float hatSpec = pow(max(0.0001, sin(vSeed * 97.0 + uPhase * 18.0) * 0.5 + 0.5), 14.0) * uHat * 1.8;
                base += vec3(0.75, 0.96, 1.0) * (caustic * 0.55 + hatSpec * (0.5 + vDepth * 0.6));
            } else if (uMaterialMode == 2) {
                // FIRE: flickering heat colors over image; kick -> deep red, snare -> blue
                float flick = hash21(floor((vGridPos + vec2(0.0, -uPhase * 0.65)) * 22.0));
                float flame = clamp(0.45 + 0.55 * sin(vGridPos.y * 7.5 - uPhase * 6.5 + flick * 3.8 + vSeed * 6.0), 0.0, 1.0);
                vec3 emberWarm = mix(vec3(0.95, 0.22, 0.04), vec3(1.0, 0.78, 0.18), flame * flame);
                vec3 deepRed = mix(vec3(0.68, 0.02, 0.02), vec3(1.0, 0.12, 0.04), flame);
                vec3 snareBlue = mix(vec3(0.08, 0.32, 1.0), vec3(0.58, 0.92, 1.0), flame);

                vec3 heatCol = mix(emberWarm, deepRed, clamp(uFireRedShift, 0.0, 1.0));
                heatCol = mix(heatCol, snareBlue, clamp(uFireBlueShift, 0.0, 1.0));

                float heatStrength = clamp((0.36 + flame * 0.34 + uFireRedShift * 0.22 + uFireBlueShift * 0.25) * uIntensity, 0.15, 0.92);
                base = mix(base * 0.85, base * 0.42 + heatCol * 0.88, heatStrength);
            }

            gl_FragColor = vec4(clamp(base * uBrightness, 0.0, 1.0), edge * uAlpha);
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

            // Kick billowing pushes smoke radially outward from the center
            vec2 radialDir = centered / max(dist, 0.001);
            vec2 uv = centered - radialDir * (uKickBillow * 0.24 * (0.65 + uLayerNorm * 0.55));

            // Snare creates a rotational vortex swirl through the smoke layers
            float swirlAngle = uSnareSwirl * exp(-dist * 2.1) * (1.8 + uLayerNorm * 1.1);
            float cs = cos(swirlAngle);
            float sn = sin(swirlAngle);
            uv = mat2(cs, -sn, sn, cs) * uv;

            // Tilt parallax: smoke drifts toward the low side; nearer layers move faster than far ones
            uv -= uSmokeDrift * uLayerSpeed;

            vec2 noiseCoord = uv * (2.8 + uLayerNorm * 1.45) + vec2(
                uPhase * (0.14 + uLayerNorm * 0.07) + uLayerNorm * 5.3,
                -uPhase * (0.11 + uLayerNorm * 0.06) + uLayerNorm * 3.1
            );
            float n1 = fbm(noiseCoord);
            float n2 = fbm(noiseCoord * 1.75 - vec2(uPhase * 0.28, uPhase * 0.19));
            float cloud = clamp(n1 * 0.66 + n2 * 0.34, 0.0, 1.0);

            // Soft vignette + density + thinning when tilted
            float vignette = 1.0 - smoothstep(0.45, 0.92, dist);
            float revealFactor = 1.0 - clamp(uSmokeThinning * (0.65 + uLayerNorm * 0.35), 0.0, 0.90);
            float densityAlpha = smoothstep(0.28 - uSmokeDensity * 0.14, 0.88, cloud) *
                clamp(uSmokeDensity, 0.0, 1.5) * 0.42 * vignette * revealFactor;

            // Billow brightens edges on kick, hi-hat lights up small fine wisps
            float wisp = smoothstep(0.58, 0.86, n2) * uHatWisp * 1.25;
            vec3 smokeBase = mix(vec3(0.18, 0.21, 0.28), mix(uSecondary, uPrimary, uLayerNorm), 0.36);
            vec3 col = smokeBase * (0.85 + uKickBillow * 0.45) + mix(uPrimary, vec3(0.95, 0.98, 1.0), 0.6) * wisp;

            float finalAlpha = clamp(densityAlpha + wisp * 0.26 * revealFactor, 0.0, 0.82) * uAlpha;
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

    fun spawnBurst(count: Int, depthStrength: Float, intensity: Float) {
        val safeCount = count.coerceIn(1, maxSparks)
        repeat(safeCount) {
            val idx = cursor
            cursor = (cursor + 1) % maxSparks
            posX[idx] = (rng.nextFloat() * 1.7f - 0.85f)
            posY[idx] = (rng.nextFloat() * 1.25f - 0.85f)
            posZ[idx] = (0.15f + rng.nextFloat() * 0.65f) * depthStrength.coerceAtLeast(0.25f)
            velX[idx] = (rng.nextFloat() - 0.5f) * 0.48f * intensity
            velY[idx] = (0.55f + rng.nextFloat() * 0.95f) * intensity.coerceIn(0.6f, 1.6f)
            velZ[idx] = (rng.nextFloat() - 0.25f) * 0.35f
            life[idx] = 0.85f + rng.nextFloat() * 0.15f
            decay[idx] = 0.55f + rng.nextFloat() * 0.65f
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
            val swirl = sin(phase * 4.2f + i * 0.7f) * 0.38f
            posX[i] += (velX[i] + swirl) * dtSec
            posY[i] += velY[i] * dtSec
            posZ[i] += velZ[i] * dtSec
            velY[i] *= (1f - 0.22f * dtSec).coerceAtLeast(0.5f)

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
