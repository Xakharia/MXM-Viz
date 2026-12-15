package com.example.ui.visualizer

/**
 * OpenGL ES 3.00 (with ES 1.00 fallback) procedural and 3D stereo shaders for
 * [UnifiedGlVisualizerSurface].
 *
 * Audio texture layout (`uAudioTex`, 64x1 GL_RGBA8, GL_LINEAR):
 *   R = spectrum[i]      (0..1)
 *   G = peaks[i]         (0..1)
 *   B = waveform[i]      (-1..1 mapped to 0..1)
 *   A = waveform[i + 64] (-1..1 mapped to 0..1)
 */
internal object UnifiedGlShaders {

    val UNIFIED_STAGE_FRAGMENT_SHADER_ES3: String = buildUnifiedFragmentShader(isEs3 = true)
    val UNIFIED_STAGE_FRAGMENT_SHADER_ES2: String = buildUnifiedFragmentShader(isEs3 = false)

    val STEREO_3D_QUAD_VERTEX_SHADER_ES3 = """#version 300 es
        uniform mat4 uMvp;
        uniform float uZOffset;
        layout(location = 0) in vec2 aPos;
        out vec2 vUv;
        void main() {
            vUv = vec2(aPos.x * 0.5 + 0.5, 0.5 - aPos.y * 0.5);
            gl_Position = uMvp * vec4(aPos.x, aPos.y, uZOffset, 1.0);
        }
    """.trimIndent()

    val STEREO_3D_QUAD_VERTEX_SHADER_ES2 = """
        uniform mat4 uMvp;
        uniform float uZOffset;
        attribute vec2 aPos;
        varying vec2 vUv;
        void main() {
            vUv = vec2(aPos.x * 0.5 + 0.5, 0.5 - aPos.y * 0.5);
            gl_Position = uMvp * vec4(aPos.x, aPos.y, uZOffset, 1.0);
        }
    """.trimIndent()

    val STEREO_DIAL_FRAGMENT_SHADER_ES3 = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        out vec4 fragColor;
        uniform sampler2D uDialTex;
        uniform vec2 uTilt;
        uniform float uStereo3d;
        uniform float uBeat;
        uniform float uIsGold;

        void main() {
            vec4 dial = texture(uDialTex, vUv);
            // Subtle 3D Gaussian bezel specular sheen shifting with phone tilt
            vec2 specCenter = vec2(0.5 - uTilt.x * 0.65, 0.36 + uTilt.y * 0.65);
            float d = length((vUv - specCenter) * vec2(1.0, 1.4));
            float sheen = exp(-d * d * 4.5) * (0.08 + uBeat * 0.08) * uStereo3d;
            vec3 sheenCol = uIsGold > 0.5 ? vec3(1.0, 0.90, 0.55) : vec3(0.42, 0.92, 1.0);
            vec3 col = clamp(dial.rgb + sheenCol * sheen, 0.0, 1.0);
            fragColor = vec4(col, dial.a);
        }
    """.trimIndent()

    val STEREO_DIAL_FRAGMENT_SHADER_ES2 = """
        precision mediump float;
        varying vec2 vUv;
        uniform sampler2D uDialTex;
        uniform vec2 uTilt;
        uniform float uStereo3d;
        uniform float uBeat;
        uniform float uIsGold;

        void main() {
            vec4 dial = texture2D(uDialTex, vUv);
            vec2 specCenter = vec2(0.5 - uTilt.x * 0.65, 0.36 + uTilt.y * 0.65);
            float d = length((vUv - specCenter) * vec2(1.0, 1.4));
            float sheen = exp(-d * d * 4.5) * (0.08 + uBeat * 0.08) * uStereo3d;
            vec3 sheenCol = uIsGold > 0.5 ? vec3(1.0, 0.90, 0.55) : vec3(0.42, 0.92, 1.0);
            vec3 col = clamp(dial.rgb + sheenCol * sheen, 0.0, 1.0);
            gl_FragColor = vec4(col, dial.a);
        }
    """.trimIndent()

    /**
     * Renders both VFD Cyan and Gold Watts analog needles, subtle fast-swing motion trails,
     * dynamic tilting cast shadows beneath the volume hands, and Gaussian backlit needle glow
     * directly in 3D space with a guaranteed minimum pixel thickness so hands never fragment.
     */
    val STEREO_NEEDLE_FRAGMENT_SHADER_ES3 = """#version 300 es
        precision highp float;
        in vec2 vUv;
        out vec4 fragColor;
        uniform float uIsGold;
        uniform float uLeftNeedle;
        uniform float uRightNeedle;
        uniform float uLeftTrailNeedle;
        uniform float uRightTrailNeedle;
        uniform vec2 uShadowOffset;
        uniform float uIsPortrait;
        uniform float uGlow;
        uniform vec2 uResolution;
        uniform vec4 uPrimaryBounds;   // left, top, right, bottom in 0..1 UV
        uniform vec4 uSecondaryBounds; // left, top, right, bottom in 0..1 UV

        float sdSegment(vec2 p, vec2 a, vec2 b) {
            vec2 pa = p - a, ba = b - a;
            float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1e-6), 0.0, 1.0);
            return length(pa - ba * h);
        }

        vec4 evalMeterOverlay(vec2 uv, vec4 bnd, float needleNorm, float trailNorm, float aspect) {
            float boxW = max(0.05, bnd.z - bnd.x);
            float boxH = max(0.05, bnd.w - bnd.y);
            if (uv.x < bnd.x || uv.x > bnd.z || uv.y < bnd.y || uv.y > bnd.w) {
                return vec4(0.0);
            }

            float arcR = min(boxW * aspect * 0.45, boxH * (uIsGold > 0.5 ? 0.78 : 0.72));
            vec2 pivotPx = vec2(
                (bnd.x + bnd.z) * 0.5 * aspect,
                bnd.w - boxH * (uIsGold > 0.5 ? 0.04 : 0.16)
            );
            vec2 p = vec2(uv.x * aspect, uv.y);

            float startDeg = uIsGold > 0.5 ? 223.0 : 224.0;
            float sweepDeg = uIsGold > 0.5 ? 94.0 : 92.0;
            float nNorm = clamp(needleNorm, 0.0, 1.0);
            float tNorm = clamp(trailNorm, 0.0, 1.0);
            float rad = radians(startDeg + nNorm * sweepDeg);
            vec2 dir = vec2(cos(rad), sin(rad));

            vec2 nStart = pivotPx + dir * (arcR * 0.14);
            vec2 nTip = pivotPx + dir * (arcR * 1.06);
            vec2 shOff = vec2(uShadowOffset.x * aspect, -uShadowOffset.y);

            float dShadow = sdSegment(p, nStart + shOff, nTip + shOff);
            float dNeedle = sdSegment(p, nStart, nTip);

            // Guarantee >= ~1.65 px half-width so thin/diagonal needles stay solid on any screen size
            float minPxR = 1.65 / max(120.0, uResolution.y);
            float pxScale = max(minPxR, arcR * 0.025);
            float shAlpha = (1.0 - smoothstep(pxScale * 0.75, pxScale * 2.5, dShadow)) * (uIsGold > 0.5 ? 0.34 : 0.52);

            vec4 outCol = vec4(0.0, 0.0, 0.0, shAlpha);

            // Subtle swept motion trail behind fast-moving volume hands
            float trailSpan = abs(nNorm - tNorm);
            if (trailSpan > 0.004) {
                float trailAcc = 0.0;
                for (int i = 0; i < 4; i++) {
                    float f = (float(i) + 0.5) / 4.0;
                    float trRad = radians(startDeg + mix(tNorm, nNorm, f) * sweepDeg);
                    vec2 trDir = vec2(cos(trRad), sin(trRad));
                    vec2 trA = pivotPx + trDir * (arcR * 0.16);
                    vec2 trB = pivotPx + trDir * (arcR * 1.04);
                    float dTr = sdSegment(p, trA, trB);
                    float mTr = 1.0 - smoothstep(pxScale * 0.55, pxScale * 1.35, dTr);
                    trailAcc = max(trailAcc, mTr * f * f);
                }
                float trailStrength = clamp(trailSpan * 10.0, 0.0, 1.0) * 0.24 * trailAcc;
                vec3 trailCol = uIsGold > 0.5 ? vec3(1.0, 0.36, 0.08) : vec3(0.14, 0.90, 1.0);
                outCol.rgb = mix(outCol.rgb, trailCol, trailStrength);
                outCol.a = max(outCol.a, trailStrength);
            }

            if (uIsGold > 0.5) {
                float needleMask = 1.0 - smoothstep(pxScale * 0.58, pxScale * 1.18, dNeedle);
                float haloMask = exp(-dNeedle * dNeedle / max(1e-5, pxScale * pxScale * 7.5)) * (0.20 + uGlow * 0.28);
                vec3 nCol = vec3(1.0, 0.24, 0.0);
                outCol.rgb = mix(outCol.rgb, nCol, clamp(needleMask + haloMask, 0.0, 1.0));
                outCol.a = max(outCol.a, clamp(needleMask + haloMask * 0.62, 0.0, 1.0));

                // Amber semi-circle pivot cap
                float capR = clamp(arcR * 0.21, 0.015, 0.14);
                float dCap = length(p - pivotPx);
                float capMask = 1.0 - smoothstep(capR * 0.92, capR, dCap);
                float capShade = clamp(1.0 - dCap / max(capR, 0.001), 0.0, 1.0);
                vec3 capCol = mix(vec3(0.26, 0.13, 0.0), vec3(0.77, 0.51, 0.09), capShade);
                outCol.rgb = mix(outCol.rgb, capCol, capMask);
                outCol.a = max(outCol.a, capMask);
            } else {
                float coreMask = 1.0 - smoothstep(pxScale * 0.52, pxScale * 1.08, dNeedle);
                float gaussianGlow = exp(-dNeedle * dNeedle / max(1e-5, pxScale * pxScale * 9.5)) * (0.45 + uGlow * 0.48);
                vec3 cyan = vec3(0.12, 0.89, 1.0);
                vec3 core = vec3(0.68, 0.97, 1.0);
                vec3 needleRgb = mix(cyan, core, coreMask);
                float combined = clamp(coreMask + gaussianGlow * 0.65, 0.0, 1.0);
                outCol.rgb = mix(outCol.rgb, needleRgb, combined);
                outCol.a = max(outCol.a, combined);

                // Stepped teal pivot bezel housing
                float baseW = arcR * 0.84;
                float baseH = arcR * 0.09;
                vec2 rel = p - vec2(pivotPx.x, pivotPx.y + arcR * 0.065);
                if (abs(rel.x) < baseW * 0.5 && abs(rel.y) < baseH * 0.55) {
                    outCol = vec4(0.04, 0.26, 0.32, 1.0);
                }
                vec2 relTop = p - vec2(pivotPx.x, pivotPx.y + arcR * 0.01);
                if (abs(relTop.x) < baseW * 0.24 && abs(relTop.y) < baseH * 0.48) {
                    outCol = vec4(0.055, 0.36, 0.44, 1.0);
                }
            }
            return outCol;
        }

        void main() {
            float aspect = max(0.3, uResolution.x / max(1.0, uResolution.y));
            vec4 c1 = evalMeterOverlay(vUv, uPrimaryBounds, uLeftNeedle, uLeftTrailNeedle, aspect);
            vec4 c2 = evalMeterOverlay(vUv, uSecondaryBounds, uRightNeedle, uRightTrailNeedle, aspect);
            vec4 res = c1.a >= c2.a ? c1 : c2;
            if (res.a < 0.01) discard;
            fragColor = res;
        }
    """.trimIndent()

    val STEREO_NEEDLE_FRAGMENT_SHADER_ES2 = STEREO_NEEDLE_FRAGMENT_SHADER_ES3
        .replace("#version 300 es\n", "")
        .replace("in vec2 vUv;", "varying vec2 vUv;")
        .replace("out vec4 fragColor;\n", "")
        .replace("fragColor =", "gl_FragColor =")

    val STEREO_READOUT_VERTEX_SHADER_ES3 = """#version 300 es
        uniform mat4 uMvp;
        uniform float uZOffset;
        uniform vec4 uQuadNdc; // leftNdc, bottomNdc, rightNdc, topNdc
        uniform vec4 uUvRect;  // u0, vTop, u1, vBottom
        layout(location = 0) in vec2 aPos;
        out vec2 vUv;
        void main() {
            vec2 unitPos = aPos * 0.5 + 0.5;
            float px = mix(uQuadNdc.x, uQuadNdc.z, unitPos.x);
            float py = mix(uQuadNdc.y, uQuadNdc.w, unitPos.y);
            vUv = vec2(mix(uUvRect.x, uUvRect.z, unitPos.x), mix(uUvRect.w, uUvRect.y, unitPos.y));
            gl_Position = uMvp * vec4(px, py, uZOffset, 1.0);
        }
    """.trimIndent()

    val STEREO_READOUT_VERTEX_SHADER_ES2 = """
        uniform mat4 uMvp;
        uniform float uZOffset;
        uniform vec4 uQuadNdc;
        uniform vec4 uUvRect;
        attribute vec2 aPos;
        varying vec2 vUv;
        void main() {
            vec2 unitPos = aPos * 0.5 + 0.5;
            float px = mix(uQuadNdc.x, uQuadNdc.z, unitPos.x);
            float py = mix(uQuadNdc.y, uQuadNdc.w, unitPos.y);
            vUv = vec2(mix(uUvRect.x, uUvRect.z, unitPos.x), mix(uUvRect.w, uUvRect.y, unitPos.y));
            gl_Position = uMvp * vec4(px, py, uZOffset, 1.0);
        }
    """.trimIndent()

    val STEREO_READOUT_FRAGMENT_SHADER_ES3 = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        out vec4 fragColor;
        uniform sampler2D uTexture;
        void main() {
            vec4 tex = texture(uTexture, vUv);
            if (tex.a < 0.01) discard;
            fragColor = tex;
        }
    """.trimIndent()

    val STEREO_READOUT_FRAGMENT_SHADER_ES2 = """
        precision mediump float;
        varying vec2 vUv;
        uniform sampler2D uTexture;
        void main() {
            vec4 tex = texture2D(uTexture, vUv);
            if (tex.a < 0.01) discard;
            gl_FragColor = tex;
        }
    """.trimIndent()

    private fun buildUnifiedFragmentShader(isEs3: Boolean): String {
        val header = if (isEs3) {
            """#version 300 es
            precision highp float;
            in vec2 vUv;
            out vec4 fragColor;
            #define SAMPLE_TEX(t, uv) texture(t, uv)
            #define FRAG_OUT fragColor
            """
        } else {
            """
            precision highp float;
            varying vec2 vUv;
            #define SAMPLE_TEX(t, uv) texture2D(t, uv)
            #define FRAG_OUT gl_FragColor
            """
        }

        val body = """
            uniform sampler2D uAudioTex;
            uniform int uStyleIndex;
            uniform float uPhase;
            uniform float uBass;
            uniform float uMid;
            uniform float uTreble;
            uniform float uBeat;
            uniform float uIntensity;
            uniform float uFreqTilt;
            uniform float uGlow;
            uniform float uStereo3d;
            uniform float uLeftLevel;
            uniform float uRightLevel;
            uniform float uLeftPeak;
            uniform float uRightPeak;
            uniform vec2 uResolution;
            uniform vec2 uStereoTilt;
            uniform vec2 uShadowOffset;
            uniform vec3 uPrimary;
            uniform vec3 uSecondary;
            uniform vec3 uTertiary;
            uniform vec3 uHighlight;
            uniform int uRainbowPrism;

            const float PI = 3.14159265;
            const float TAU = 6.28318530;

            float sdBox(vec2 p, vec2 b, float r) {
                vec2 q = abs(p) - b + vec2(r);
                return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
            }

            float tiltGain(float normX) {
                float centered = normX - 0.5;
                return clamp(1.0 + uFreqTilt * centered * 1.15, 0.25, 2.25);
            }

            float sampleSpec(float x) {
                float u = clamp(x, 0.0, 1.0);
                float raw = SAMPLE_TEX(uAudioTex, vec2(u, 0.5)).r;
                return clamp(raw * uIntensity * tiltGain(u), 0.0, 1.0);
            }

            float samplePeak(float x) {
                float u = clamp(x, 0.0, 1.0);
                float raw = SAMPLE_TEX(uAudioTex, vec2(u, 0.5)).g;
                return clamp(raw * tiltGain(u), 0.0, 1.0);
            }

            float sampleWave128(float x) {
                float u = clamp(x, 0.0, 1.0);
                vec4 tex = SAMPLE_TEX(uAudioTex, vec2(fract(u * 2.0), 0.5));
                float v = (u < 0.5) ? tex.b : tex.a;
                return (v * 2.0 - 1.0) * uIntensity;
            }

            vec3 hsv2rgb(vec3 c) {
                vec4 K = vec4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
                vec3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
                return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
            }

            vec3 paletteColor(float t) {
                float ct = clamp(t, 0.0, 1.0);
                if (uRainbowPrism == 1) {
                    return hsv2rgb(vec3(fract(ct * 0.88), 0.88, 1.0));
                }
                return ct < 0.5
                    ? mix(uPrimary, uSecondary, ct * 2.0)
                    : mix(uSecondary, uTertiary, (ct - 0.5) * 2.0);
            }

            void main() {
                float aspect = max(0.3, uResolution.x / max(1.0, uResolution.y));
                vec2 uv = vUv;
                vec2 centered = (uv - 0.5) * vec2(aspect, 1.0);
                vec3 col = vec3(0.0);
                float alpha = 0.0;

                if (uStyleIndex == 0) {
                    // 0: Classic Segmented Bars
                    float cols = 38.0;
                    float cid = floor(uv.x * cols);
                    float localX = fract(uv.x * cols) - 0.5;
                    float binU = (cid + 0.5) / cols;
                    float mag = max(0.025, sampleSpec(binU));
                    float peak = max(0.025, samplePeak(binU));
                    float barTop = 0.07 + mag * 0.85;
                    if (uv.y >= 0.07 && uv.y <= barTop && abs(localX) < 0.36) {
                        float gradT = clamp((uv.y - 0.07) / max(0.05, mag * 0.85), 0.0, 1.0);
                        vec3 barCol = mix(uSecondary * 0.8, mix(uPrimary, uHighlight, gradT), gradT);
                        float edge = 1.0 - smoothstep(0.28, 0.36, abs(localX));
                        col = barCol;
                        alpha = edge * 0.94;
                    }
                    float peakY = 0.07 + peak * 0.85;
                    if (abs(uv.y - peakY) < 0.008 && abs(localX) < 0.36) {
                        col = uHighlight;
                        alpha = max(alpha, 0.92);
                    }
                } else if (uStyleIndex == 1) {
                    // 1: Mirror Horizon
                    float cols = 44.0;
                    float cid = floor(uv.x * cols);
                    float localX = fract(uv.x * cols) - 0.5;
                    float mag = max(0.03, sampleSpec((cid + 0.5) / cols));
                    float dy = abs(uv.y - 0.5);
                    float halfH = mag * 0.42;
                    if (dy <= halfH && abs(localX) < 0.34) {
                        vec3 c = paletteColor(cid / cols);
                        float fade = 1.0 - smoothstep(halfH * 0.55, halfH, dy);
                        col = mix(c, uHighlight, fade * 0.35);
                        alpha = (1.0 - smoothstep(0.27, 0.34, abs(localX))) * (0.72 + 0.28 * fade);
                    }
                    float axisLine = exp(-abs(uv.y - 0.5) * 280.0) * (0.35 + uBeat * 0.65);
                    col += uHighlight * axisLine;
                    alpha = max(alpha, axisLine);
                } else if (uStyleIndex == 2) {
                    // 2: Liquid Contour
                    float mag = sampleSpec(uv.x);
                    float wave = sin(uPhase * 2.5 + uv.x * 12.0) * 0.015;
                    float curveY = clamp(0.15 + mag * 0.66 + wave, 0.12, 0.92);
                    float dist = abs(uv.y - curveY);
                    float line = 1.0 - smoothstep(0.004, 0.013, dist);
                    float glowLine = exp(-dist * 45.0) * (0.38 + uGlow * 0.45);
                    vec3 c = paletteColor(uv.x);
                    if (uv.y < curveY && uv.y > 0.05) {
                        float fillT = clamp((uv.y - 0.05) / max(0.05, curveY - 0.05), 0.0, 1.0);
                        col = mix(uSecondary * 0.25, c, fillT);
                        alpha = fillT * 0.44;
                    }
                    col = mix(col, mix(c, uHighlight, 0.45), clamp(line + glowLine, 0.0, 1.0));
                    alpha = max(alpha, clamp(line + glowLine * 0.7, 0.0, 1.0));
                } else if (uStyleIndex == 3) {
                    // 3: Neon Oscilloscope
                    float w1 = 0.5 + sampleWave128(uv.x) * 0.35;
                    float w2 = 0.5 + sampleWave128(uv.x) * 0.19;
                    float d1 = abs(uv.y - w1);
                    float d2 = abs(uv.y - w2);
                    float trace1 = exp(-d1 * 185.0);
                    float glow1 = exp(-d1 * 38.0) * (0.35 + uGlow * 0.5);
                    float trace2 = exp(-d2 * 140.0) * 0.55;
                    col = uSecondary * trace2 + mix(uPrimary, uHighlight, trace1) * (trace1 + glow1);
                    alpha = clamp(trace1 + glow1 + trace2, 0.0, 1.0);
                } else if (uStyleIndex == 4) {
                    // 4: Harmonic Ribbons
                    float env = sin(uv.x * PI);
                    float wf = sampleWave128(uv.x) * 0.13;
                    for (int l = 0; l < 4; l++) {
                        float lf = float(l);
                        float energy = sampleSpec(lf * 0.22) * (0.4 + 0.6 * uIntensity);
                        float ry = 0.5 + sin(uv.x * 7.0 + uPhase * (1.5 + lf * 0.4) + lf) * (0.18 * energy) * env + wf;
                        float d = abs(uv.y - ry);
                        float line = exp(-d * (190.0 - lf * 20.0));
                        vec3 rc = l == 0 ? uPrimary : (l == 1 ? uSecondary : (l == 2 ? uTertiary : uHighlight));
                        col += rc * line * (0.85 - lf * 0.14);
                        alpha = max(alpha, line * (0.85 - lf * 0.14));
                    }
                } else if (uStyleIndex == 5) {
                    // 5: Particle Constellation
                    float minD = 999.0;
                    vec3 acc = vec3(0.0);
                    for (int i = 0; i < 18; i++) {
                        float fi = float(i);
                        float mag = sampleSpec(fract(fi * 0.07));
                        vec2 node = vec2(
                            0.5 + 0.41 * cos(uPhase * 0.4 + fi * 1.37),
                            0.5 + 0.41 * sin(uPhase * 0.52 + fi * 2.11 - mag * 0.6)
                        );
                        node = (node - 0.5) * vec2(aspect, 1.0);
                        float d = length(centered - node);
                        float rad = 0.015 + mag * 0.025;
                        float nodeGlow = exp(-d * d / max(1e-5, rad * rad * 1.8));
                        acc += mix(uPrimary, uHighlight, nodeGlow) * nodeGlow;
                        minD = min(minD, d);
                    }
                    col = acc;
                    alpha = clamp(length(acc), 0.0, 1.0);
                } else if (uStyleIndex == 6) {
                    // 6: Chroma Plasma
                    vec3 acc = vec3(0.0);
                    for (int i = 0; i < 6; i++) {
                        float fi = float(i);
                        float a = uPhase * (0.6 + fi * 0.15) + fi * 1.1;
                        vec2 bc = vec2(cos(a) * 0.24 * aspect, sin(a * 1.3) * 0.24);
                        float mag = sampleSpec(fi * 0.15);
                        float rad = 0.42 * (0.45 + mag * 0.5 + uBass * 0.25);
                        float g = exp(-dot(centered - bc, centered - bc) / max(0.01, rad * rad * 0.5));
                        vec3 c = (i == 0 || i == 3) ? uPrimary : ((i == 1 || i == 4) ? uSecondary : uTertiary);
                        acc += c * g * 0.62;
                    }
                    col = acc;
                    alpha = clamp(length(acc) * 0.9, 0.0, 0.95);
                } else if (uStyleIndex == 7) {
                    // 7: Winamp Peak Meter
                    float cols = 24.0;
                    float segs = 16.0;
                    float cid = floor(uv.x * cols);
                    float lx = fract(uv.x * cols) - 0.5;
                    float mag = sampleSpec((cid + 0.5) / cols);
                    float peak = samplePeak((cid + 0.5) / cols);
                    float normY = clamp((uv.y - 0.07) / 0.86, 0.0, 1.0);
                    float sid = floor(normY * segs);
                    float ly = fract(normY * segs) - 0.5;
                    if (uv.y >= 0.07 && uv.y <= 0.93 && abs(lx) < 0.38 && abs(ly) < 0.36) {
                        float litThresh = floor(mag * segs);
                        float peakSeg = floor(peak * (segs - 1.0));
                        bool activeSeg = sid < litThresh || sid == peakSeg;
                        vec3 sCol = sid >= 13.0 ? vec3(1.0, 0.24, 0.0) : (sid >= 9.0 ? vec3(1.0, 0.77, 0.0) : vec3(0.0, 0.90, 0.46));
                        col = activeSeg ? sCol : sCol * 0.12;
                        alpha = activeSeg ? 0.96 : 0.45;
                    }
                } else if (uStyleIndex == 8) {
                    // 8: CRT Phosphor XY
                    float cs = cos(uPhase * 0.4);
                    float sn = sin(uPhase * 0.4);
                    float bestD = 999.0;
                    for (int i = 0; i < 32; i++) {
                        float u = float(i) / 31.0;
                        vec4 t = SAMPLE_TEX(uAudioTex, vec2(u, 0.5));
                        float sx = (t.b * 2.0 - 1.0);
                        float sy = (t.a * 2.0 - 1.0);
                        vec2 pt = vec2(sx * cs - sy * sn, sx * sn + sy * cs) * 0.42 * uIntensity;
                        bestD = min(bestD, length(centered - pt));
                    }
                    float core = exp(-bestD * 150.0);
                    float halo = exp(-bestD * 34.0) * (0.45 + uGlow * 0.45);
                    float scan = 0.86 + 0.14 * sin(uv.y * uResolution.y * 0.75);
                    col = (vec3(0.72, 0.96, 0.79) * core + vec3(0.0, 1.0, 0.40) * halo) * scan;
                    alpha = clamp(core + halo, 0.0, 1.0);
                } else if (uStyleIndex == 9) {
                    // 9: Dot Matrix VU
                    float cols = 16.0;
                    float rows = 12.0;
                    float cid = floor(uv.x * cols);
                    float rid = floor(uv.y * rows);
                    vec2 f = fract(uv * vec2(cols, rows)) - 0.5;
                    float mag = sampleSpec((cid + 0.5) / cols);
                    bool lit = rid < mag * rows;
                    float d = length(f);
                    vec3 c = mix(uPrimary, uSecondary, rid / rows);
                    if (lit) {
                        float dotGlow = exp(-d * d * 12.0);
                        col = mix(c, uHighlight, dotGlow * 0.7);
                        alpha = dotGlow;
                    } else {
                        col = c * 0.12;
                        alpha = (d < 0.32) ? 0.25 : 0.0;
                    }
                } else if (uStyleIndex == 10) {
                    // 10: Auto Horizon
                    float env = sin(uv.x * PI);
                    float specY = 0.55 - sampleSpec(uv.x) * 0.25 * env;
                    float d = abs(uv.y - specY);
                    float line = exp(-d * 145.0);
                    float orbD = length(centered - vec2(0.0, -0.05));
                    float orb = exp(-orbD * orbD * 18.0) * (0.28 + uBass * 0.45);
                    col = mix(uPrimary, uSecondary, uv.x) * line + uPrimary * orb;
                    alpha = clamp(line + orb, 0.0, 1.0);
                } else if (uStyleIndex == 11) {
                    // 11: Stereo LED Vertical (with 3D depth parallax & tilting drop shadows)
                    vec2 shift = (uv - 0.5) + uStereoTilt * 0.03 * uStereo3d;
                    vec2 p = shift * vec2(aspect, 1.0);
                    float colW = 0.14 * min(aspect, 1.0);
                    float colGap = 0.14 * min(aspect, 1.0);
                    float halfH = 0.34;
                    float segs = 16.0;
                    vec3 blueDeep = vec3(0.05, 0.43, 1.0);
                    vec3 blueBright = vec3(0.16, 0.71, 0.96);
                    vec3 redBright = vec3(1.0, 0.16, 0.29);

                    for (int ch = 0; ch < 2; ch++) {
                        float cx = (ch == 0 ? -0.5 : 0.5) * (colW + colGap);
                        vec2 bp = p - vec2(cx, 0.0);
                        float bezel = sdBox(bp, vec2(colW * 0.62, halfH + 0.025), 0.024);
                        float bezelSh = sdBox(bp - uShadowOffset * 1.4, vec2(colW * 0.62, halfH + 0.025), 0.024);
                        if (uStereo3d > 0.5 && bezelSh < 0.02 && bezel >= 0.0) {
                            alpha = max(alpha, (1.0 - smoothstep(0.0, 0.02, bezelSh)) * 0.52);
                        }
                        if (bezel < 0.0) {
                            col = vec3(0.043, 0.055, 0.09);
                            alpha = 0.92;
                            if (bezel > -0.004) {
                                col = vec3(0.14, 0.22, 0.36);
                            }
                            if (abs(bp.x) < colW * 0.48 && abs(bp.y) < halfH) {
                                float normY = (bp.y + halfH) / (2.0 * halfH);
                                float sid = floor(normY * segs);
                                float ly = abs(fract(normY * segs) - 0.5);
                                if (ly < 0.34) {
                                    float lvl = ch == 0 ? uLeftLevel : uRightLevel;
                                    float pk = ch == 0 ? uLeftPeak : uRightPeak;
                                    float exactLit = clamp(lvl, 0.0, 1.0) * segs;
                                    float fullLit = floor(exactLit);
                                    float leadFrac = smoothstep(0.0, 1.0, clamp(exactLit - fullLit, 0.0, 1.0));
                                    float pkSeg = floor(clamp(pk, 0.0, 1.0) * (segs - 1.0));
                                    bool isPeakHold = pk > 0.02 && sid == pkSeg;
                                    float pkFade = smoothstep(0.02, 0.08, pk);
                                    float litWeight = 0.0;
                                    if (sid < fullLit) {
                                        litWeight = 1.0;
                                    } else if (sid < fullLit + 0.5 && leadFrac > 0.01) {
                                        litWeight = leadFrac;
                                    }
                                    if (isPeakHold) {
                                        litWeight = max(litWeight, pkFade);
                                    }
                                    bool isRed = sid >= 14.0;
                                    vec3 ac = isRed ? redBright : mix(blueDeep, blueBright, sid / 14.0);
                                    vec3 dimCol = (isRed ? vec3(0.28, 0.05, 0.09) : vec3(0.05, 0.14, 0.27)) * 0.55;
                                    col = mix(dimCol, ac, litWeight);
                                    if (litWeight > 0.04) {
                                        col += ac * (0.25 + uGlow * 0.35) * uStereo3d * litWeight;
                                    }
                                    alpha = 0.98;
                                }
                            }
                        }
                    }
                } else if (uStyleIndex == 12) {
                    // 12: Stereo LED Horizontal (with 3D depth parallax & tilting drop shadows)
                    vec2 shift = (uv - 0.5) + uStereoTilt * 0.03 * uStereo3d;
                    vec2 p = shift * vec2(aspect, 1.0);
                    float meterHalfW = 0.36 * aspect;
                    float rowH = 0.13;
                    float rowGap = 0.09;
                    float segs = 18.0;
                    vec3 blueDeep = vec3(0.05, 0.43, 1.0);
                    vec3 blueBright = vec3(0.16, 0.71, 0.96);
                    vec3 redBright = vec3(1.0, 0.16, 0.29);

                    for (int ch = 0; ch < 2; ch++) {
                        float cy = (ch == 0 ? 0.5 : -0.5) * (rowH + rowGap);
                        vec2 bp = p - vec2(0.0, cy);
                        float bezel = sdBox(bp, vec2(meterHalfW + 0.025, rowH * 0.54), 0.02);
                        float bezelSh = sdBox(bp - uShadowOffset * 1.4, vec2(meterHalfW + 0.025, rowH * 0.54), 0.02);
                        if (uStereo3d > 0.5 && bezelSh < 0.02 && bezel >= 0.0) {
                            alpha = max(alpha, (1.0 - smoothstep(0.0, 0.02, bezelSh)) * 0.52);
                        }
                        if (bezel < 0.0) {
                            col = vec3(0.043, 0.055, 0.09);
                            alpha = 0.92;
                            if (bezel > -0.004) {
                                col = vec3(0.14, 0.22, 0.36);
                            }
                            if (abs(bp.x) < meterHalfW && abs(bp.y) < rowH * 0.42) {
                                float normX = (bp.x + meterHalfW) / (2.0 * meterHalfW);
                                float sid = floor(normX * segs);
                                float lx = abs(fract(normX * segs) - 0.5);
                                if (lx < 0.36) {
                                    float lvl = ch == 0 ? uLeftLevel : uRightLevel;
                                    float pk = ch == 0 ? uLeftPeak : uRightPeak;
                                    float exactLit = clamp(lvl, 0.0, 1.0) * segs;
                                    float fullLit = floor(exactLit);
                                    float leadFrac = smoothstep(0.0, 1.0, clamp(exactLit - fullLit, 0.0, 1.0));
                                    float pkSeg = floor(clamp(pk, 0.0, 1.0) * (segs - 1.0));
                                    bool isPeakHold = pk > 0.02 && sid == pkSeg;
                                    float pkFade = smoothstep(0.02, 0.08, pk);
                                    float litWeight = 0.0;
                                    if (sid < fullLit) {
                                        litWeight = 1.0;
                                    } else if (sid < fullLit + 0.5 && leadFrac > 0.01) {
                                        litWeight = leadFrac;
                                    }
                                    if (isPeakHold) {
                                        litWeight = max(litWeight, pkFade);
                                    }
                                    bool isRed = sid >= 16.0;
                                    vec3 ac = isRed ? redBright : mix(blueDeep, blueBright, sid / 16.0);
                                    vec3 dimCol = (isRed ? vec3(0.28, 0.05, 0.09) : vec3(0.05, 0.14, 0.27)) * 0.55;
                                    col = mix(dimCol, ac, litWeight);
                                    if (litWeight > 0.04) {
                                        col += ac * (0.25 + uGlow * 0.35) * uStereo3d * litWeight;
                                    }
                                    alpha = 0.98;
                                }
                            }
                        }
                    }
                }

                FRAG_OUT = vec4(clamp(col, 0.0, 1.0), clamp(alpha, 0.0, 1.0));
            }
        """.trimIndent()

        return header.trimIndent() + "\n" + body
    }
}
