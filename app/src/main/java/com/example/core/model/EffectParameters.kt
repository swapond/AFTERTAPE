package com.example.core.model

import org.json.JSONObject

enum class AdjustmentGroup(val label: String) {
    COLOR("COLOR"),
    TEXTURE("TEXTURE"),
    OPTICS("OPTICS"),
    TAPE("TAPE"),
    MOBILE("MOBILE"),
}

enum class SimulatedCameraQuality(
    val label: String,
    val shortLabel: String,
    val longEdgePx: Int,
    val shortEdgePx: Int,
) {
    ORIGINAL("ORIG", "ORIG", 0, 0),
    MP_2_0("2 MP", "2MP", 1600, 1200),
    MP_1_3("1.3 MP", "1.3", 1280, 960),
    MP_0_3_VGA("0.3 MP / VGA", "VGA", 640, 480),
    MP_0_1_VIDEO("0.1 MP / QVGA", "QVGA", 320, 240),
    MP_0_1_QCIF("QCIF 176×144", "QCIF", 176, 144),
    ;

    val isSimulatedLowRes: Boolean get() = longEdgePx > 0

    /** Compute internal retro framebuffer size preserving orientation and aspect ratio. */
    fun computeInternalSize(srcW: Int, srcH: Int): Pair<Int, Int> {
        if (!isSimulatedLowRes || srcW <= 0 || srcH <= 0) return srcW.coerceAtLeast(1) to srcH.coerceAtLeast(1)
        val isPortrait = srcH > srcW
        val aspect = if (isPortrait) srcH.toFloat() / srcW.toFloat() else srcW.toFloat() / srcH.toFloat()
        val shortPx = shortEdgePx.coerceAtLeast(64)
        val longPx = (shortPx * aspect).toInt().coerceIn(shortPx, longEdgePx.coerceAtLeast(shortPx))
        val outW = if (isPortrait) shortPx else longPx
        val outH = if (isPortrait) longPx else shortPx
        // Keep even dimensions for broad GLES/MediaCodec compatibility
        return ((outW + 1) and 1.inv()).coerceAtLeast(64) to ((outH + 1) and 1.inv()).coerceAtLeast(64)
    }
}

enum class ClassicAudioMode(val label: String) {
    ORIGINAL("ORIGINAL"),
    RETRO_MOBILE("RETRO"),
    MUTE("MUTE"),
}

enum class TimestampFormat(val label: String, val pattern: String?) {
    NONE("OFF", null),
    MM_DD_YYYY("MM DD YY", "MM dd ''yy"),
    DD_MM_YYYY("DD MM YY", "dd MM ''yy"),
    YYYY_MM_DD("YY MM DD", "yy MM dd"),
    TIME("TIME", "HH:mm"),
    DATE_TIME("DATE + TIME", "MM dd ''yy  HH:mm"),
    CUSTOM("CUSTOM", null),
}

enum class TimestampStyle(val label: String) {
    CLASSIC_ORANGE("AMBER"),
    CAMCORDER_WHITE("CAMCORDER"),
    ANALOG_METADATA("METADATA"),
    VHS_TECHNICAL("VHS TECH"),
}

enum class FrameStyle(val label: String) {
    NONE("NONE"),
    ROUNDED_FILM("FILM"),
    LETTERBOX("LETTERBOX"),
    DISPOSABLE("DISPOSABLE"),
    CAMCORDER("CAMCORDER"),
}

/**
 * Unified immutable analog & classic mobile effect model shared across live CameraX preview,
 * offscreen EGL photo processing, and Media3 Transformer video export.
 */
data class EffectParameters(
    val intensity: Float = 1.0f,         // 0..1 overall blend with original
    // COLOR
    val fade: Float = 0.0f,              // 0..1 lifted black floor
    val contrast: Float = 0.0f,          // -1..1 S-curve contrast adjustment
    val saturation: Float = 0.0f,        // -1..1 (-1 monochrome, 0 neutral, +1 vivid)
    val temperature: Float = 0.0f,       // -1..1 cool..warm
    val tint: Float = 0.0f,              // -1..1 green..magenta
    val shadowCastR: Float = 0.0f,       // -0.3..0.3 shadow tint shift
    val shadowCastG: Float = 0.0f,
    val shadowCastB: Float = 0.0f,
    val highlightWarmth: Float = 0.0f,   // -1..1 cool..amber highlight shift
    val monochrome: Float = 0.0f,        // 0..1 grayscale film response
    // TEXTURE
    val grainAmount: Float = 0.0f,       // 0..1 procedural organic grain
    val grainSize: Float = 0.35f,        // 0..1 fine..coarse grain structure
    val analogNoise: Float = 0.0f,       // 0..1 electronic/chroma noise
    // OPTICS
    val bloom: Float = 0.0f,             // 0..1 soft highlight glow
    val halation: Float = 0.0f,          // 0..1 localized red-orange edge bleed
    val softness: Float = 0.0f,          // 0..1 optical diffusion / edge softness
    val vignette: Float = 0.0f,          // 0..1 corner falloff
    val chromaticAberration: Float = 0.0f, // 0..1 lateral RGB fringing
    // TAPE & TEMPORAL
    val tapeDistortion: Float = 0.0f,    // 0..1 chroma bleed, scanlines, tracking jitter
    val flicker: Float = 0.0f,           // 0..1 subtle exposure flicker & gate weave
    val lightLeak: Float = 0.0f,         // 0..1 subtle corner warm/magenta leak
    // CLASSIC MOBILE DIGITAL SENSOR
    val simulatedQuality: SimulatedCameraQuality = SimulatedCameraQuality.ORIGINAL,
    val jpegArtifacts: Float = 0.0f,     // 0..1 DCT block/macroblock compression look
    val colorBanding: Float = 0.0f,      // 0..1 mild limited-bit-depth posterization
    val oversharpen: Float = 0.0f,       // 0..1 early-digital edge halo sharpening
    val chromaBleed: Float = 0.0f,       // 0..1 4:2:0/4:1:1 horizontal color smear
    val purpleFringing: Float = 0.0f,    // 0..1 highlight-edge violet lens fringe
    val lowLightNoise: Float = 0.0f,     // 0..1 green/magenta shadow chroma blotch noise
    val simulatedFps: Int = 0,           // 0 = native, else 10 / 15 / 20 FPS cadence hold
    // OVERLAYS (burned into media only when explicitly enabled)
    val timestampFormat: TimestampFormat = TimestampFormat.NONE,
    val timestampStyle: TimestampStyle = TimestampStyle.CLASSIC_ORANGE,
    val customTimestampText: String = "",
    val showRecIndicator: Boolean = false,
    val frameStyle: FrameStyle = FrameStyle.NONE,
) {
    fun hasClassicMobileEffects(): Boolean =
        simulatedQuality.isSimulatedLowRes ||
            jpegArtifacts > 0.001f ||
            colorBanding > 0.001f ||
            oversharpen > 0.001f ||
            chromaBleed > 0.001f ||
            purpleFringing > 0.001f ||
            lowLightNoise > 0.001f ||
            simulatedFps > 0

    fun isEffectivelyOriginal(): Boolean {
        if (intensity <= 0.001f) return true
        return fade == 0f &&
            contrast == 0f &&
            saturation == 0f &&
            temperature == 0f &&
            tint == 0f &&
            shadowCastR == 0f &&
            shadowCastG == 0f &&
            shadowCastB == 0f &&
            highlightWarmth == 0f &&
            monochrome == 0f &&
            grainAmount == 0f &&
            analogNoise == 0f &&
            bloom == 0f &&
            halation == 0f &&
            softness == 0f &&
            vignette == 0f &&
            chromaticAberration == 0f &&
            tapeDistortion == 0f &&
            flicker == 0f &&
            lightLeak == 0f &&
            !hasClassicMobileEffects() &&
            timestampFormat == TimestampFormat.NONE &&
            frameStyle == FrameStyle.NONE &&
            !showRecIndicator
    }

    fun hasVisualGrade(): Boolean {
        if (intensity <= 0.001f) return false
        return fade != 0f || contrast != 0f || saturation != 0f ||
            temperature != 0f || tint != 0f ||
            shadowCastR != 0f || shadowCastG != 0f || shadowCastB != 0f ||
            highlightWarmth != 0f || monochrome > 0f ||
            grainAmount > 0f || analogNoise > 0f ||
            bloom > 0f || halation > 0f || softness > 0f ||
            vignette > 0f || chromaticAberration > 0f ||
            tapeDistortion > 0f || flicker > 0f || lightLeak > 0f ||
            hasClassicMobileEffects()
    }

    fun clamped(): EffectParameters = copy(
        intensity = intensity.coerceIn(0f, 1f),
        fade = fade.coerceIn(0f, 1f),
        contrast = contrast.coerceIn(-1f, 1f),
        saturation = saturation.coerceIn(-1f, 1f),
        temperature = temperature.coerceIn(-1f, 1f),
        tint = tint.coerceIn(-1f, 1f),
        shadowCastR = shadowCastR.coerceIn(-0.35f, 0.35f),
        shadowCastG = shadowCastG.coerceIn(-0.35f, 0.35f),
        shadowCastB = shadowCastB.coerceIn(-0.35f, 0.35f),
        highlightWarmth = highlightWarmth.coerceIn(-1f, 1f),
        monochrome = monochrome.coerceIn(0f, 1f),
        grainAmount = grainAmount.coerceIn(0f, 1f),
        grainSize = grainSize.coerceIn(0f, 1f),
        analogNoise = analogNoise.coerceIn(0f, 1f),
        bloom = bloom.coerceIn(0f, 1f),
        halation = halation.coerceIn(0f, 1f),
        softness = softness.coerceIn(0f, 1f),
        vignette = vignette.coerceIn(0f, 1f),
        chromaticAberration = chromaticAberration.coerceIn(0f, 1f),
        tapeDistortion = tapeDistortion.coerceIn(0f, 1f),
        flicker = flicker.coerceIn(0f, 1f),
        lightLeak = lightLeak.coerceIn(0f, 1f),
        jpegArtifacts = jpegArtifacts.coerceIn(0f, 1f),
        colorBanding = colorBanding.coerceIn(0f, 1f),
        oversharpen = oversharpen.coerceIn(0f, 1f),
        chromaBleed = chromaBleed.coerceIn(0f, 1f),
        purpleFringing = purpleFringing.coerceIn(0f, 1f),
        lowLightNoise = lowLightNoise.coerceIn(0f, 1f),
        simulatedFps = when (simulatedFps) {
            10, 15, 20 -> simulatedFps
            else -> 0
        },
    )

    fun toJsonString(): String = JSONObject().apply {
        put("intensity", intensity.toDouble())
        put("fade", fade.toDouble())
        put("contrast", contrast.toDouble())
        put("saturation", saturation.toDouble())
        put("temperature", temperature.toDouble())
        put("tint", tint.toDouble())
        put("shadowCastR", shadowCastR.toDouble())
        put("shadowCastG", shadowCastG.toDouble())
        put("shadowCastB", shadowCastB.toDouble())
        put("highlightWarmth", highlightWarmth.toDouble())
        put("monochrome", monochrome.toDouble())
        put("grainAmount", grainAmount.toDouble())
        put("grainSize", grainSize.toDouble())
        put("analogNoise", analogNoise.toDouble())
        put("bloom", bloom.toDouble())
        put("halation", halation.toDouble())
        put("softness", softness.toDouble())
        put("vignette", vignette.toDouble())
        put("chromaticAberration", chromaticAberration.toDouble())
        put("tapeDistortion", tapeDistortion.toDouble())
        put("flicker", flicker.toDouble())
        put("lightLeak", lightLeak.toDouble())
        put("simulatedQuality", simulatedQuality.name)
        put("jpegArtifacts", jpegArtifacts.toDouble())
        put("colorBanding", colorBanding.toDouble())
        put("oversharpen", oversharpen.toDouble())
        put("chromaBleed", chromaBleed.toDouble())
        put("purpleFringing", purpleFringing.toDouble())
        put("lowLightNoise", lowLightNoise.toDouble())
        put("simulatedFps", simulatedFps)
        put("timestampFormat", timestampFormat.name)
        put("timestampStyle", timestampStyle.name)
        put("customTimestampText", customTimestampText)
        put("showRecIndicator", showRecIndicator)
        put("frameStyle", frameStyle.name)
    }.toString()

    companion object {
        val Neutral = EffectParameters(intensity = 0f)

        fun fromJsonString(json: String): EffectParameters = runCatching {
            val obj = JSONObject(json)
            EffectParameters(
                intensity = obj.optDouble("intensity", 1.0).toFloat(),
                fade = obj.optDouble("fade", 0.0).toFloat(),
                contrast = obj.optDouble("contrast", 0.0).toFloat(),
                saturation = obj.optDouble("saturation", 0.0).toFloat(),
                temperature = obj.optDouble("temperature", 0.0).toFloat(),
                tint = obj.optDouble("tint", 0.0).toFloat(),
                shadowCastR = obj.optDouble("shadowCastR", 0.0).toFloat(),
                shadowCastG = obj.optDouble("shadowCastG", 0.0).toFloat(),
                shadowCastB = obj.optDouble("shadowCastB", 0.0).toFloat(),
                highlightWarmth = obj.optDouble("highlightWarmth", 0.0).toFloat(),
                monochrome = obj.optDouble("monochrome", 0.0).toFloat(),
                grainAmount = obj.optDouble("grainAmount", 0.0).toFloat(),
                grainSize = obj.optDouble("grainSize", 0.35).toFloat(),
                analogNoise = obj.optDouble("analogNoise", 0.0).toFloat(),
                bloom = obj.optDouble("bloom", 0.0).toFloat(),
                halation = obj.optDouble("halation", 0.0).toFloat(),
                softness = obj.optDouble("softness", 0.0).toFloat(),
                vignette = obj.optDouble("vignette", 0.0).toFloat(),
                chromaticAberration = obj.optDouble("chromaticAberration", 0.0).toFloat(),
                tapeDistortion = obj.optDouble("tapeDistortion", 0.0).toFloat(),
                flicker = obj.optDouble("flicker", 0.0).toFloat(),
                lightLeak = obj.optDouble("lightLeak", 0.0).toFloat(),
                simulatedQuality = runCatching {
                    SimulatedCameraQuality.valueOf(obj.optString("simulatedQuality", SimulatedCameraQuality.ORIGINAL.name))
                }.getOrDefault(SimulatedCameraQuality.ORIGINAL),
                jpegArtifacts = obj.optDouble("jpegArtifacts", 0.0).toFloat(),
                colorBanding = obj.optDouble("colorBanding", 0.0).toFloat(),
                oversharpen = obj.optDouble("oversharpen", 0.0).toFloat(),
                chromaBleed = obj.optDouble("chromaBleed", 0.0).toFloat(),
                purpleFringing = obj.optDouble("purpleFringing", 0.0).toFloat(),
                lowLightNoise = obj.optDouble("lowLightNoise", 0.0).toFloat(),
                simulatedFps = obj.optInt("simulatedFps", 0),
                timestampFormat = runCatching {
                    TimestampFormat.valueOf(obj.optString("timestampFormat", TimestampFormat.NONE.name))
                }.getOrDefault(TimestampFormat.NONE),
                timestampStyle = runCatching {
                    TimestampStyle.valueOf(obj.optString("timestampStyle", TimestampStyle.CLASSIC_ORANGE.name))
                }.getOrDefault(TimestampStyle.CLASSIC_ORANGE),
                customTimestampText = obj.optString("customTimestampText", ""),
                showRecIndicator = obj.optBoolean("showRecIndicator", false),
                frameStyle = runCatching {
                    FrameStyle.valueOf(obj.optString("frameStyle", FrameStyle.NONE.name))
                }.getOrDefault(FrameStyle.NONE),
            ).clamped()
        }.getOrDefault(EffectParameters())
    }
}
