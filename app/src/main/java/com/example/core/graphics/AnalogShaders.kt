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
        varying vec2 vScreenCoord;
        void main() {
            gl_Position = aPosition;
            vScreenCoord = aTexCoord;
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
        appendLine("varying vec2 vScreenCoord;")
        appendLine("uniform mat4 uTexMatrix;")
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
        appendLine("uniform float uTopDownOutput;") // 0.0 = GL bottom-up (CameraX/Media3), 1.0 = top-down (Bitmap pbuffer)
        appendLine("uniform float uQualityMode;") // 1.0 HIGH, 0.5 BALANCED, 0.0 COMPAT
        // Classic Mobile camera simulation uniforms
        appendLine("uniform vec2 uSimulatedRes;")
        appendLine("uniform float uJpegArtifacts;")
        appendLine("uniform float uColorBanding;")
        appendLine("uniform float uOversharpen;")
        appendLine("uniform float uChromaBleed;")
        appendLine("uniform float uPurpleFringing;")
        appendLine("uniform float uLowLightNoise;")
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

            vec2 toSourceUv(vec2 screenUv) {
                vec2 clampedScreen = clamp(screenUv, 0.001, 0.999);
                return clamp((uTexMatrix * vec4(clampedScreen, 0.0, 1.0)).xy, 0.001, 0.999);
            }

            vec3 sampleSourceAtScreen(vec2 screenUv) {
                return texture2D(uTexture, toSourceUv(screenUv)).rgb;
            }

            void main() {
                vec2 screenUv = vScreenCoord;
                // Canonical top-down display space: (0,0) = TOP-LEFT, (1,1) = BOTTOM-RIGHT
                vec2 displayUv = vec2(screenUv.x, mix(1.0 - screenUv.y, screenUv.y, uTopDownOutput));
                vec3 original = texture2D(uTexture, clamp(vTexCoord, 0.001, 0.999)).rgb;
                if (uBypass > 0.5) {
                    gl_FragColor = vec4(original, 1.0);
                    return;
                }

                vec2 sampleScreenUv = screenUv;

                // 1. Subtle gate weave & VHS tracking jitter (always horizontal in display space)
                float frameSeed = floor(uTime * 24.0);
                if (uFlicker > 0.005) {
                    float weaveX = (hash11(frameSeed * 1.13) - 0.5) * 0.0028 * uFlicker;
                    float weaveY = (hash11(frameSeed * 2.41) - 0.5) * 0.0036 * uFlicker;
                    sampleScreenUv += vec2(weaveX, weaveY);
                }

                float trackingBand = 0.0;
                if (uTapeDistortion > 0.005) {
                    float wave = sin(displayUv.y * 55.0 + uTime * 7.5) * 0.0012;
                    float bandCenter = fract(uTime * 0.11);
                    trackingBand = smoothstep(0.06, 0.0, abs(displayUv.y - bandCenter));
                    float bandShift = (hash11(floor(displayUv.y * 90.0) + frameSeed) - 0.5) * 0.016 * trackingBand;
                    float jitter = (hash11(floor(displayUv.y * 180.0) + frameSeed * 3.1) - 0.5) * 0.0035;
                    sampleScreenUv.x += (wave + bandShift + jitter) * uTapeDistortion;
                }

                // 2. Lateral chromatic aberration (centered on output frame, stronger toward edges)
                vec2 centered = displayUv - vec2(0.5);
                float edgeDist = length(centered);
                vec3 color;
                if (uChromaticAberration > 0.005) {
                    vec2 caOffset = (screenUv - vec2(0.5)) * (0.008 * uChromaticAberration * (0.35 + edgeDist * 1.2));
                    float r = sampleSourceAtScreen(sampleScreenUv + caOffset).r;
                    float g = sampleSourceAtScreen(sampleScreenUv).g;
                    float b = sampleSourceAtScreen(sampleScreenUv - caOffset).b;
                    color = vec3(r, g, b);
                } else {
                    color = sampleSourceAtScreen(sampleScreenUv);
                }

                // 3. Optical softness (edge-weighted multi-tap diffusion) or early-digital unsharp edge halo
                if ((uSoftness > 0.005 && uQualityMode > 0.2) || uOversharpen > 0.005) {
                    vec2 stepPx = uTexelSize * (1.2 + uSoftness * 2.8);
                    vec3 blur = (
                        sampleSourceAtScreen(sampleScreenUv + vec2(stepPx.x, 0.0)) +
                        sampleSourceAtScreen(sampleScreenUv - vec2(stepPx.x, 0.0)) +
                        sampleSourceAtScreen(sampleScreenUv + vec2(0.0, stepPx.y)) +
                        sampleSourceAtScreen(sampleScreenUv - vec2(0.0, stepPx.y))
                    ) * 0.25;
                    if (uSoftness > 0.005 && uQualityMode > 0.2) {
                        float edgeWeight = mix(0.45, 1.0, smoothstep(0.15, 0.65, edgeDist));
                        color = mix(color, blur, uSoftness * 0.55 * edgeWeight);
                    }
                    if (uOversharpen > 0.005) {
                        // Early feature-phone DSP edge sharpening produces faint light/dark halos
                        vec3 detail = color - blur;
                        color = clamp(color + detail * (uOversharpen * 1.35), 0.0, 1.0);
                    }
                }

                // 3b. Purple fringing along high-contrast horizontal highlight edges (cheap plastic lens optics)
                if (uPurpleFringing > 0.005) {
                    vec2 pfStep = uTexelSize * 2.0;
                    float lL = dot(sampleSourceAtScreen(sampleScreenUv - vec2(pfStep.x, 0.0)), vec3(0.299, 0.587, 0.114));
                    float lR = dot(sampleSourceAtScreen(sampleScreenUv + vec2(pfStep.x, 0.0)), vec3(0.299, 0.587, 0.114));
                    float lC = dot(color, vec3(0.299, 0.587, 0.114));
                    float hiEdge = abs(lL - lR) * smoothstep(0.55, 0.92, max(lL, max(lR, lC)));
                    color += vec3(0.52, -0.10, 0.78) * (hiEdge * uPurpleFringing * 0.55 * (0.4 + edgeDist));
                }

                // 3c. Horizontal 4:2:0 / 4:1:1 chroma bleed (classic mobile video / sensor smear)
                if (uChromaBleed > 0.005) {
                    float cShift = (0.0035 + 0.0085 * uChromaBleed);
                    vec3 c1 = sampleSourceAtScreen(sampleScreenUv - vec2(cShift, 0.0));
                    vec3 c2 = sampleSourceAtScreen(sampleScreenUv + vec2(cShift * 0.65, 0.0));
                    vec3 avgC = mix(c1, c2, 0.42);
                    float origL = dot(color, vec3(0.299, 0.587, 0.114));
                    float avgL = dot(avgC, vec3(0.299, 0.587, 0.114));
                    vec3 smeared = vec3(origL) + (avgC - vec3(avgL));
                    color = mix(color, smeared, uChromaBleed * 0.65);
                }

                // 3d. DCT-style 8x8 macroblock quantization & subtle boundary mismatch (display-aligned)
                if (uJpegArtifacts > 0.005) {
                    vec2 simRes = (uSimulatedRes.x > 8.0 && uSimulatedRes.y > 8.0) ? uSimulatedRes : vec2(640.0, 480.0);
                    vec2 blockGrid = max(simRes / 8.0, vec2(16.0, 12.0));
                    vec2 bCoord = displayUv * blockGrid;
                    vec2 bCell = floor(bCoord);
                    vec2 bLocal = fract(bCoord);
                    vec2 bCenterDisplayUv = (bCell + vec2(0.5)) / blockGrid;
                    vec2 bCenterScreenUv = vec2(
                        bCenterDisplayUv.x,
                        mix(1.0 - bCenterDisplayUv.y, bCenterDisplayUv.y, uTopDownOutput)
                    );
                    vec3 bCenter = sampleSourceAtScreen(bCenterScreenUv);
                    float centerLuma = dot(bCenter, vec3(0.299, 0.587, 0.114));
                    float pixLuma = dot(color, vec3(0.299, 0.587, 0.114));
                    // Stronger chroma compression inside each 8x8 macroblock than luminance
                    vec3 bChroma = bCenter - vec3(centerLuma);
                    vec3 pChroma = color - vec3(pixLuma);
                    vec3 qChroma = mix(pChroma, bChroma, uJpegArtifacts * 0.72);
                    // Faint macroblock edge seam proportional to local compression & low contrast
                    float seam = max(step(0.92, bLocal.x), step(0.92, bLocal.y));
                    float lumaQuant = mix(pixLuma, centerLuma, uJpegArtifacts * 0.22);
                    float blockNoise = (hash12(bCell + vec2(frameSeed * 0.25, 0.0)) - 0.5) * 0.028 * uJpegArtifacts;
                    color = vec3(lumaQuant) + qChroma;
                    color += (centerLuma - pixLuma) * seam * uJpegArtifacts * 0.20 + vec3(blockNoise * seam);
                }

                // 4. VHS horizontal chroma bleeding & horizontal scanlines
                if (uTapeDistortion > 0.005) {
                    float bleedShift = (0.004 + 0.009 * uTapeDistortion);
                    vec3 cLeft = sampleSourceAtScreen(sampleScreenUv - vec2(bleedShift, 0.0));
                    vec3 cLeft2 = sampleSourceAtScreen(sampleScreenUv - vec2(bleedShift * 1.8, 0.0));
                    float origLuma = dot(color, vec3(0.299, 0.587, 0.114));
                    vec3 bleedAvg = mix(cLeft, cLeft2, 0.45);
                    vec3 chroma = bleedAvg - dot(bleedAvg, vec3(0.299, 0.587, 0.114));
                    color = mix(color, vec3(origLuma) + chroma * 1.08, uTapeDistortion * 0.65);

                    float scan = sin(displayUv.y * 540.0) * 0.5 + 0.5;
                    color *= 1.0 - (0.09 * uTapeDistortion * (1.0 - scan));

                    // Occasional subtle horizontal dropout line
                    float dropoutSeed = hash11(floor(displayUv.y * 220.0) + frameSeed * 7.7);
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

                // 6b. Mild limited-bit-depth color banding (early mobile sensor/encoding)
                if (uColorBanding > 0.005) {
                    float levels = mix(64.0, 14.0, uColorBanding);
                    vec3 quantized = floor(color * levels + 0.5) / levels;
                    color = mix(color, quantized, uColorBanding * 0.62);
                }

                // 7. Saturation & film monochrome blend
                float gradedLuma = dot(color, vec3(0.29, 0.57, 0.14));
                float satFactor = clamp(1.0 + uSaturation, 0.0, 2.0);
                color = mix(vec3(gradedLuma), color, satFactor);
                if (uMonochrome > 0.005) {
                    float silver = dot(color, vec3(0.32, 0.56, 0.12));
                    silver = clamp(silver + (silver - 0.5) * 0.08, 0.0, 1.0);
                    vec3 monoTone = vec3(silver * 1.01, silver, silver * 0.975);
                    color = mix(color, monoTone, uMonochrome);
                }

                // 8. Bloom + localized halation (uBloomTexture is always stored in output screenUv space)
                if (uUseBloomTex > 0.5) {
                    vec3 glow = texture2D(uBloomTexture, clamp(screenUv, 0.0, 1.0)).rgb;
                    color = 1.0 - (1.0 - clamp(color, 0.0, 1.0)) * (1.0 - clamp(glow, 0.0, 1.0));
                } else if (uBloom > 0.005 || uHalation > 0.005) {
                    vec2 bStep = uTexelSize * 5.0;
                    vec3 s1 = sampleSourceAtScreen(sampleScreenUv + vec2(bStep.x, bStep.y));
                    vec3 s2 = sampleSourceAtScreen(sampleScreenUv + vec2(-bStep.x, bStep.y));
                    vec3 s3 = sampleSourceAtScreen(sampleScreenUv + vec2(bStep.x, -bStep.y));
                    vec3 s4 = sampleSourceAtScreen(sampleScreenUv + vec2(-bStep.x, -bStep.y));
                    vec3 nb = (s1 + s2 + s3 + s4) * 0.25;
                    float nbLuma = dot(nb, vec3(0.2126, 0.7152, 0.0722));
                    float bMask = smoothstep(0.56, 0.95, nbLuma);
                    float hMask = smoothstep(0.72, 0.99, nbLuma);
                    vec3 inlineGlow = nb * bMask * uBloom * 0.55 + vec3(1.0, 0.28, 0.08) * hMask * uHalation * 0.50;
                    color = 1.0 - (1.0 - clamp(color, 0.0, 1.0)) * (1.0 - clamp(inlineGlow, 0.0, 1.0));
                }

                // 9. Gentle temporal exposure flicker
                if (uFlicker > 0.005) {
                    float fVal = (hash11(frameSeed * 5.31) - 0.5) * 0.065 * uFlicker;
                    color *= (1.0 + fVal);
                }

                // 10. Organic non-repeating film grain (midtone-weighted) + analog/low-light chroma noise
                if (uGrainAmount > 0.005) {
                    float grainScale = mix(0.95, 0.36, clamp(uGrainSize, 0.0, 1.0));
                    vec2 gCoord = floor(gl_FragCoord.xy * grainScale) + vec2(frameSeed * 17.3, frameSeed * 31.7);
                    float nFine = hash12(gCoord);
                    float nCoarse = hash12(floor(gCoord * 0.5) + vec2(11.1, 7.3));
                    float grain = mix(nFine, nCoarse, uGrainSize * 0.65) - 0.5;
                    float gluma = dot(color, vec3(0.2126, 0.7152, 0.0722));
                    float grainMask = 1.0 - abs(gluma * 2.0 - 1.0) * 0.65;
                    color += vec3(grain * uGrainAmount * 0.145 * grainMask);
                }

                if (uAnalogNoise > 0.005) {
                    vec2 nCoord = floor(gl_FragCoord.xy * 0.75) + vec2(frameSeed * 41.0, frameSeed * 13.0);
                    float nr = hash12(nCoord) - 0.5;
                    float ng = hash12(nCoord + vec2(19.7, 3.1)) - 0.5;
                    float nb = hash12(nCoord + vec2(5.4, 29.2)) - 0.5;
                    float darkBoost = mix(1.25, 0.45, luma);
                    color += vec3(nr, ng, nb) * (uAnalogNoise * 0.095 * darkBoost);
                }

                if (uLowLightNoise > 0.005) {
                    // Blotchy green/purple shadow chroma noise typical of 2000s small-sensor phones
                    float darkMask = 1.0 - smoothstep(0.02, 0.50, luma);
                    vec2 blotchCoord = floor(displayUv * 110.0) + vec2(frameSeed * 13.7, frameSeed * 29.3);
                    float blotch = hash12(blotchCoord) - 0.5;
                    vec2 fineCoord = floor(gl_FragCoord.xy * 0.85) + vec2(frameSeed * 53.1, frameSeed * 11.7);
                    float nf = hash12(fineCoord) - 0.5;
                    vec3 tintShift = mix(vec3(-0.08, 0.22, -0.05), vec3(0.20, -0.06, 0.22), step(0.0, blotch));
                    color += (tintShift * abs(blotch) * 0.9 + vec3(nf * 0.10)) * (uLowLightNoise * darkMask);
                }

                // 11. Subtle expired-film light leak along canonical LEFT/TOP display edges
                if (uLightLeak > 0.005) {
                    float leakWave = smoothstep(0.45, 0.0, displayUv.x + sin(displayUv.y * 2.4 + 0.6) * 0.12);
                    float leakTop = smoothstep(0.75, 0.0, displayUv.y) * 0.55;
                    vec3 leakColor = mix(vec3(0.95, 0.36, 0.16), vec3(0.78, 0.28, 0.42), displayUv.y);
                    color += leakColor * (leakWave * (0.45 + leakTop) * uLightLeak * 0.28);
                }

                // 12. Optical vignette (centered on output frame)
                if (uVignette > 0.005) {
                    float vig = smoothstep(0.28, 0.92, edgeDist);
                    color *= 1.0 - vig * uVignette * 0.58;
                }

                // Overall preset intensity blend
                vec3 finalColor = mix(original, clamp(color, 0.0, 1.0), clamp(uIntensity, 0.0, 1.0));

                // 13. Optional timestamp & frame border overlay (always canonical top-down, un-mirrored)
                if (uUseOverlayTex > 0.5) {
                    vec4 ov = texture2D(uOverlayTexture, clamp(displayUv, 0.0, 1.0));
                    finalColor = mix(finalColor, ov.rgb, ov.a);
                }

                gl_FragColor = vec4(finalColor, 1.0);
            }
            """.trimIndent(),
        )
    }

    /**
     * Lightweight blit/composite shader used to bilinearly upscale the internal retro framebuffer
     * to the final output resolution and draw crisp overlays strictly POST-SCALE in display space.
     */
    val UPSCALE_COMPOSITE_FRAGMENT_SHADER: String = """
        precision mediump float;
        varying vec2 vTexCoord;
        uniform sampler2D uTexture;
        uniform sampler2D uOverlayTexture;
        uniform float uUseOverlayTex;
        uniform float uTopDownOutput;
        void main() {
            vec3 color = texture2D(uTexture, clamp(vTexCoord, 0.0, 1.0)).rgb;
            if (uUseOverlayTex > 0.5) {
                vec2 displayUv = vec2(vTexCoord.x, mix(1.0 - vTexCoord.y, vTexCoord.y, uTopDownOutput));
                vec4 ov = texture2D(uOverlayTexture, clamp(displayUv, 0.0, 1.0));
                color = mix(color, ov.rgb, ov.a);
            }
            gl_FragColor = vec4(color, 1.0);
        }
    """.trimIndent()
}
