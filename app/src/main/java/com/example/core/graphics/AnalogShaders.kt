package com.example.core.graphics

/**
 * Shared GLSL ES 2.0 shaders powering AFTERTAPE's real-time CameraX SurfaceProcessor,
 * offscreen EGL photo renderer, and Media3 ExoPlayer / Transformer GlEffect.
 */
object AnalogShaders {

    val FULLSCREEN_VERTEX_SHADER: String = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;
        uniform mat4 uTexMatrix;
        varying vec2 vTexCoord;
        void main() {
            gl_Position = aPosition;
            vec4 tc = uTexMatrix * vec4(aTexCoord, 0.0, 1.0);
            vTexCoord = tc.xy;
        }
    """.trimIndent()

    val SIMPLE_VERTEX_SHADER: String = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;
        varying vec2 vTexCoord;
        void main() {
            gl_Position = aPosition;
            vTexCoord = aTexCoord;
        }
    """.trimIndent()

    /**
     * Reduced-resolution bright-pass extraction for organic bloom and localized halation.
     */
    fun brightPassFragmentShader(isExternalOes: Boolean): String = buildString {
        if (isExternalOes) {
            appendLine("#extension GL_OES_EGL_image_external : require")
        }
        appendLine("precision mediump float;")
        appendLine("varying vec2 vTexCoord;")
        appendLine(if (isExternalOes) "uniform samplerExternalOES uTexture;" else "uniform sampler2D uTexture;")
        appendLine("uniform float uThreshold;")
        appendLine("uniform float uHalationThreshold;")
        appendLine("uniform float uBloomStrength;")
        appendLine("uniform float uHalationStrength;")
        appendLine(
            """
            void main() {
                vec3 col = texture2D(uTexture, clamp(vTexCoord, 0.0, 1.0)).rgb;
                float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                // Soft knee threshold prevents harsh clipped rings
                float bloomMask = smoothstep(uThreshold - 0.14, uThreshold + 0.20, luma);
                float halationMask = smoothstep(uHalationThreshold - 0.08, uHalationThreshold + 0.14, luma);
                vec3 bloomCol = col * bloomMask * uBloomStrength;
                // Halation carries concentrated red-orange diffusion strictly on peak highlights
                vec3 halationCol = vec3(1.0, 0.30, 0.08) * (halationMask * uHalationStrength);
                gl_FragColor = vec4(bloomCol + halationCol, 1.0);
            }
            """.trimIndent(),
        )
    }

    /**
     * Separable Gaussian blur pass used on half/quarter-res bloom + halation FBOs.
     */
    val BLUR_FRAGMENT_SHADER: String = """
        precision mediump float;
        varying vec2 vTexCoord;
        uniform sampler2D uTexture;
        uniform vec2 uDirection;
        void main() {
            vec3 sum = texture2D(uTexture, vTexCoord).rgb * 0.227027;
            sum += texture2D(uTexture, clamp(vTexCoord + uDirection * 1.384615, 0.0, 1.0)).rgb * 0.316216;
            sum += texture2D(uTexture, clamp(vTexCoord - uDirection * 1.384615, 0.0, 1.0)).rgb * 0.316216;
            sum += texture2D(uTexture, clamp(vTexCoord + uDirection * 3.230769, 0.0, 1.0)).rgb * 0.070270;
            sum += texture2D(uTexture, clamp(vTexCoord - uDirection * 3.230769, 0.0, 1.0)).rgb * 0.070270;
            gl_FragColor = vec4(sum, 1.0);
        }
    """.trimIndent()

    /**
     * Main analog synthesis fragment shader.
     * Pipeline:
     *   1. Gate weave & VHS tracking displacement
     *   2. Lateral chromatic aberration + optical softness
     *   3. Chroma bleeding & VHS scanline modulation
     *   4. Color temperature, tint, shadow cast, amber highlight warmth, monochrome
     *   5. S-curve contrast, faded blacks, highlight compression, saturation
     *   6. Reduced-res bloom + halation composite (with inline fallback when single-pass)
     *   7. Temporal exposure flicker
     *   8. Organic luminance-masked film grain + analog chroma noise
     *   9. Subtle light leak + optical vignette
     *  10. Overall intensity mix & optional RGBA timestamp/frame overlay composite
     */
    fun mainAnalogFragmentShader(isExternalOes: Boolean): String = buildString {
        if (isExternalOes) {
            appendLine("#extension GL_OES_EGL_image_external : require")
        }
        appendLine("precision highp float;")
        appendLine("varying vec2 vTexCoord;")
        appendLine(if (isExternalOes) "uniform samplerExternalOES uTexture;" else "uniform sampler2D uTexture;")
        appendLine("uniform sampler2D uBloomTexture;")
        appendLine("uniform sampler2D uOverlayTexture;")
        appendLine("uniform float uUseBloomTex;")
        appendLine("uniform float uUseOverlayTex;")
        appendLine("uniform vec2 uTexelSize;")
        appendLine("uniform float uTime;")
        appendLine("uniform float uBypass;")
        appendLine("uniform float uIntensity;")
        appendLine("uniform float uFade;")
        appendLine("uniform float uContrast;")
        appendLine("uniform float uSaturation;")
        appendLine("uniform float uTemperature;")
        appendLine("uniform float uTint;")
        appendLine("uniform vec3 uShadowCast;")
        appendLine("uniform float uHighlightWarmth;")
        appendLine("uniform float uMonochrome;")
        appendLine("uniform float uGrainAmount;")
        appendLine("uniform float uGrainSize;")
        appendLine("uniform float uAnalogNoise;")
        appendLine("uniform float uBloom;")
        appendLine("uniform float uHalation;")
        appendLine("uniform float uSoftness;")
        appendLine("uniform float uVignette;")
        appendLine("uniform float uChromaticAberration;")
        appendLine("uniform float uTapeDistortion;")
        appendLine("uniform float uFlicker;")
        appendLine("uniform float uLightLeak;")
        appendLine("uniform float uFlipOverlayY;")
        appendLine("uniform float uQualityMode;") // 1.0 HIGH, 0.5 BALANCED, 0.0 COMPAT
        appendLine(
            """
            float hash12(vec2 p) {
                vec3 p3 = fract(vec3(p.xyx) * 0.1031);
                p3 += dot(p3, p3.yzx + 33.33);
                return fract((p3.x + p3.y) * p3.z);
            }

            float hash11(float p) {
                p = fract(p * 0.1031);
                p *= p + 33.33;
                p *= p + p;
                return fract(p);
            }

            vec3 sampleSource(vec2 uv) {
                return texture2D(uTexture, clamp(uv, 0.001, 0.999)).rgb;
            }

            void main() {
                vec2 uv = vTexCoord;
                if (uBypass > 0.5) {
                    gl_FragColor = vec4(sampleSource(uv), 1.0);
                    return;
                }

                vec3 original = sampleSource(uv);
                vec2 sampleUv = uv;

                // 1. Subtle gate weave & VHS tracking jitter
                float frameSeed = floor(uTime * 24.0);
                if (uFlicker > 0.001) {
                    float weaveX = (hash11(frameSeed * 1.13) - 0.5) * 0.0028 * uFlicker;
                    float weaveY = (hash11(frameSeed * 2.41) - 0.5) * 0.0036 * uFlicker;
                    sampleUv += vec2(weaveX, weaveY);
                }

                float trackingBand = 0.0;
                if (uTapeDistortion > 0.001) {
                    float wave = sin(uv.y * 55.0 + uTime * 7.5) * 0.0012;
                    float bandCenter = fract(uTime * 0.11);
                    trackingBand = smoothstep(0.06, 0.0, abs(uv.y - bandCenter));
                    float bandShift = (hash11(floor(uv.y * 90.0) + frameSeed) - 0.5) * 0.016 * trackingBand;
                    float jitter = (hash11(floor(uv.y * 180.0) + frameSeed * 3.1) - 0.5) * 0.0035;
                    sampleUv.x += (wave + bandShift + jitter) * uTapeDistortion;
                }

                // 2. Lateral chromatic aberration (stronger toward edges)
                vec2 centered = uv - vec2(0.5);
                float edgeDist = length(centered);
                vec2 caOffset = centered * (0.008 * uChromaticAberration * (0.35 + edgeDist * 1.2));
                vec3 color;
                if (uChromaticAberration > 0.005) {
                    float r = sampleSource(sampleUv + caOffset).r;
                    float g = sampleSource(sampleUv).g;
                    float b = sampleSource(sampleUv - caOffset).b;
                    color = vec3(r, g, b);
                } else {
                    color = sampleSource(sampleUv);
                }

                // 3. Optical softness (edge-weighted multi-tap diffusion)
                if (uSoftness > 0.005 && uQualityMode > 0.2) {
                    vec2 stepPx = uTexelSize * (1.2 + uSoftness * 2.8);
                    vec3 blur = (
                        sampleSource(sampleUv + vec2(stepPx.x, 0.0)) +
                        sampleSource(sampleUv - vec2(stepPx.x, 0.0)) +
                        sampleSource(sampleUv + vec2(0.0, stepPx.y)) +
                        sampleSource(sampleUv - vec2(0.0, stepPx.y))
                    ) * 0.25;
                    float edgeWeight = mix(0.45, 1.0, smoothstep(0.15, 0.65, edgeDist));
                    color = mix(color, blur, uSoftness * 0.55 * edgeWeight);
                }

                // 4. VHS chroma bleeding & scanlines
                if (uTapeDistortion > 0.005) {
                    float bleedShift = (0.004 + 0.009 * uTapeDistortion);
                    vec3 cLeft = sampleSource(sampleUv - vec2(bleedShift, 0.0));
                    vec3 cLeft2 = sampleSource(sampleUv - vec2(bleedShift * 1.8, 0.0));
                    float origLuma = dot(color, vec3(0.299, 0.587, 0.114));
                    vec3 bleedAvg = mix(cLeft, cLeft2, 0.45);
                    vec3 chroma = bleedAvg - dot(bleedAvg, vec3(0.299, 0.587, 0.114));
                    color = mix(color, vec3(origLuma) + chroma * 1.08, uTapeDistortion * 0.65);

                    float scan = sin(uv.y * 540.0) * 0.5 + 0.5;
                    color *= 1.0 - (0.09 * uTapeDistortion * (1.0 - scan));

                    // Occasional subtle horizontal dropout line
                    float dropoutSeed = hash11(floor(uv.y * 220.0) + frameSeed * 7.7);
                    float dropout = step(0.9985 - uTapeDistortion * 0.0022, dropoutSeed) * trackingBand;
                    color = mix(color, vec3(0.75, 0.72, 0.68), dropout * 0.35 * uTapeDistortion);
                }

                // 5. Color response: temperature, tint, shadow cast, highlight warmth
                color.r += uTemperature * 0.11;
                color.b -= uTemperature * 0.11;
                color.g -= uTint * 0.09;
                color.r += uTint * 0.045;
                color.b += uTint * 0.045;

                float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
                float shadowMask = 1.0 - smoothstep(0.05, 0.58, luma);
                float highlightMask = smoothstep(0.42, 0.96, luma);

                color += uShadowCast * shadowMask;
                color.r += uHighlightWarmth * highlightMask * 0.10;
                color.g += uHighlightWarmth * highlightMask * 0.04;
                color.b -= uHighlightWarmth * highlightMask * 0.08;

                // 6. Soft contrast curve, faded blacks, highlight roll-off
                float cAmount = 1.0 + uContrast * 0.45;
                vec3 contrasted = (color - 0.5) * cAmount + 0.5;
                // Gentle film shoulder compression on bright tones
                contrasted = contrasted / (1.0 + max(vec3(0.0), contrasted - 0.80) * 0.65);
                // Lifted black floor
                float blackLift = uFade * 0.135;
                color = mix(vec3(blackLift), vec3(0.965 - uFade * 0.04), clamp(contrasted, 0.0, 1.0));

                // 7. Saturation & film monochrome blend
                float gradedLuma = dot(color, vec3(0.29, 0.57, 0.14));
                float satFactor = clamp(1.0 + uSaturation, 0.0, 2.0);
                color = mix(vec3(gradedLuma), color, satFactor);
                if (uMonochrome > 0.001) {
                    float silver = dot(color, vec3(0.32, 0.56, 0.12));
                    silver = clamp(silver + (silver - 0.5) * 0.08, 0.0, 1.0);
                    vec3 monoTone = vec3(silver * 1.01, silver, silver * 0.975);
                    color = mix(color, monoTone, uMonochrome);
                }

                // 8. Bloom + localized halation (from reduced-res FBO when available, else inline)
                if (uUseBloomTex > 0.5) {
                    vec3 glow = texture2D(uBloomTexture, clamp(uv, 0.0, 1.0)).rgb;
                    color = 1.0 - (1.0 - clamp(color, 0.0, 1.0)) * (1.0 - clamp(glow, 0.0, 1.0));
                } else if (uBloom > 0.005 || uHalation > 0.005) {
                    vec2 bStep = uTexelSize * 5.0;
                    vec3 s1 = sampleSource(sampleUv + vec2(bStep.x, bStep.y));
                    vec3 s2 = sampleSource(sampleUv + vec2(-bStep.x, bStep.y));
                    vec3 s3 = sampleSource(sampleUv + vec2(bStep.x, -bStep.y));
                    vec3 s4 = sampleSource(sampleUv + vec2(-bStep.x, -bStep.y));
                    vec3 nb = (s1 + s2 + s3 + s4) * 0.25;
                    float nbLuma = dot(nb, vec3(0.2126, 0.7152, 0.0722));
                    float bMask = smoothstep(0.56, 0.95, nbLuma);
                    float hMask = smoothstep(0.72, 0.99, nbLuma);
                    vec3 inlineGlow = nb * bMask * uBloom * 0.55 + vec3(1.0, 0.28, 0.08) * hMask * uHalation * 0.50;
                    color = 1.0 - (1.0 - clamp(color, 0.0, 1.0)) * (1.0 - clamp(inlineGlow, 0.0, 1.0));
                }

                // 9. Gentle temporal exposure flicker
                if (uFlicker > 0.001) {
                    float fVal = (hash11(frameSeed * 5.31) - 0.5) * 0.065 * uFlicker;
                    color *= (1.0 + fVal);
                }

                // 10. Organic non-repeating film grain (midtone-weighted) + analog chroma noise
                if (uGrainAmount > 0.001) {
                    float grainScale = mix(0.95, 0.36, clamp(uGrainSize, 0.0, 1.0));
                    vec2 gCoord = floor(gl_FragCoord.xy * grainScale) + vec2(frameSeed * 17.3, frameSeed * 31.7);
                    float nFine = hash12(gCoord);
                    float nCoarse = hash12(floor(gCoord * 0.5) + vec2(11.1, 7.3));
                    float grain = mix(nFine, nCoarse, uGrainSize * 0.65) - 0.5;
                    float gluma = dot(color, vec3(0.2126, 0.7152, 0.0722));
                    // Film grain peaks in midtones and tapers off cleanly in specular whites
                    float grainMask = 1.0 - abs(gluma * 2.0 - 1.0) * 0.65;
                    color += vec3(grain * uGrainAmount * 0.145 * grainMask);
                }

                if (uAnalogNoise > 0.001) {
                    vec2 nCoord = floor(gl_FragCoord.xy * 0.75) + vec2(frameSeed * 41.0, frameSeed * 13.0);
                    float nr = hash12(nCoord) - 0.5;
                    float ng = hash12(nCoord + vec2(19.7, 3.1)) - 0.5;
                    float nb = hash12(nCoord + vec2(5.4, 29.2)) - 0.5;
                    float darkBoost = mix(1.25, 0.45, luma);
                    color += vec3(nr, ng, nb) * (uAnalogNoise * 0.095 * darkBoost);
                }

                // 11. Subtle expired-film light leak along left/top edge
                if (uLightLeak > 0.001) {
                    float leakWave = smoothstep(0.45, 0.0, uv.x + sin(uv.y * 2.4 + 0.6) * 0.12);
                    float leakTop = smoothstep(0.75, 0.0, uv.y) * 0.55;
                    vec3 leakColor = mix(vec3(0.95, 0.36, 0.16), vec3(0.78, 0.28, 0.42), uv.y);
                    color += leakColor * (leakWave * (0.45 + leakTop) * uLightLeak * 0.28);
                }

                // 12. Optical vignette
                if (uVignette > 0.001) {
                    float vig = smoothstep(0.28, 0.92, edgeDist);
                    color *= 1.0 - vig * uVignette * 0.58;
                }

                // Overall preset intensity blend
                vec3 finalColor = mix(original, clamp(color, 0.0, 1.0), clamp(uIntensity, 0.0, 1.0));

                // 13. Optional timestamp & frame border overlay
                if (uUseOverlayTex > 0.5) {
                    float oy = mix(uv.y, 1.0 - uv.y, uFlipOverlayY);
                    vec4 ov = texture2D(uOverlayTexture, vec2(uv.x, oy));
                    finalColor = mix(finalColor, ov.rgb, ov.a);
                }

                gl_FragColor = vec4(finalColor, 1.0);
            }
            """.trimIndent(),
        )
    }
}
