package com.example.model

import androidx.compose.runtime.Immutable

import java.net.URLDecoder
import java.net.URLEncoder

enum class VisualizerCategory(val label: String) {
    SPECTRUM("Spectrum"),
    RADIAL("Radial & Halo"),
    WAVEFORM("Waveform"),
    PARTICLES("Particles"),
    PSYCHEDELIC("Psychedelic"),
    RETRO("Retro 2000s"),
    VIDEO("Video"),
    DEPTH("Depth")
}

enum class VisualizerStyle(
    val index: Int,
    val title: String,
    val category: VisualizerCategory,
    val description: String
) {
    CLASSIC_BARS(0, "Classic Spectrum", VisualizerCategory.SPECTRUM, "64-band segmented LED bars with peak hold"),
    MIRROR_SPECTRUM(1, "Mirror Horizon", VisualizerCategory.SPECTRUM, "Symmetrical center-axis spectrum with glow"),
    LIQUID_CONTOUR(2, "Liquid Contour", VisualizerCategory.SPECTRUM, "Smooth cubic-bezier frequency curve"),
    OSCILLOSCOPE(3, "Neon Oscilloscope", VisualizerCategory.WAVEFORM, "Crisp multi-trace time-domain scope"),
    RIBBON_FLOW(4, "Harmonic Ribbons", VisualizerCategory.WAVEFORM, "Layered sine-modulated silk waves"),
    PARTICLE_CONSTELLATION(5, "Constellation", VisualizerCategory.PARTICLES, "Connected nodes reacting to beat transients"),
    PSYCHEDELIC_PLASMA(6, "Chroma Plasma", VisualizerCategory.PSYCHEDELIC, "Organic interference rings and hue shifts"),
    WINAMP_PEAK(7, "2000s Peak Meter", VisualizerCategory.RETRO, "Retro green-amber-red segmented VU analyzer"),
    CRT_PHOSPHOR(8, "CRT Phosphor XY", VisualizerCategory.RETRO, "Vintage Lissajous phase & scanline scope"),
    PIXEL_MATRIX(9, "Dot Matrix VU", VisualizerCategory.RETRO, "Retro 16x12 hardware LED matrix display"),
    AUTO_MINIMAL(10, "Auto Horizon", VisualizerCategory.RADIAL, "Low-distraction automotive pulse & horizon"),
    STEREO_LED_VERTICAL(11, "Stereo LED (Vertical)", VisualizerCategory.RETRO, "Vertical stereo blue LED meter with top 2 red peak LEDs"),
    STEREO_LED_HORIZONTAL(12, "Stereo LED (Horizontal)", VisualizerCategory.RETRO, "Horizontal stereo blue LED meter with top 2 red peak LEDs"),
    VFD_STEREO_VU(13, "Cyan VFD Stereo VU", VisualizerCategory.RETRO, "Cyan & red backlit VFD stereo VU meters (stacked in portrait, side-by-side in landscape)"),
    GOLD_WATTS_VU(14, "Warm Watts Stereo VU", VisualizerCategory.RETRO, "Vintage golden-amber WATTS/dB stereo meters (stacked in portrait, side-by-side in landscape)"),
    VIDEO_BACKGROUND(15, "Video Background", VisualizerCategory.VIDEO, "Fullscreen seamless looped video background"),
    DEPTH_STAGE(16, "Depth Stage", VisualizerCategory.DEPTH, "OpenGL 3D depth-mapped particle & atmospheric material stage"),
    GAUSSIAN_3D_SPLAT(17, "Gaussian 3D Splat", VisualizerCategory.DEPTH, "OpenGL 3D volumetric Gaussian splatting from album art depth"),
    STEREO_NEON_DOTS(18, "Neon Dots Stereo", VisualizerCategory.RETRO, "Vertical tapered neon dot bars (Cyan Left, Amber Right)"),
    STEREO_VFD_TAPE(19, "Tape Deck VFD", VisualizerCategory.RETRO, "Fluorescent ice-cyan & red -40 to +10 dB twin horizontal peak meter"),
    STEREO_CONSOLE_GREEN(20, "Studio Console Bars", VisualizerCategory.RETRO, "Angled mixing console twin green micro-slat bars with dB scale"),
    RADIAL_FUME(21, "Radial Fume", VisualizerCategory.PSYCHEDELIC, "Radial cymatic fume ripples reacting to bass, snare, hi-hat & vocals"),
    SAPPHIRE_WISP(22, "Sapphire Wisp", VisualizerCategory.RADIAL, "Symmetrical sapphire wisp energy portal reacting to bass, snare, hi-hat & vocals");

    val isStereoMeter: Boolean
        get() = this == STEREO_LED_VERTICAL ||
            this == STEREO_LED_HORIZONTAL ||
            this == VFD_STEREO_VU ||
            this == GOLD_WATTS_VU ||
            this == STEREO_NEON_DOTS ||
            this == STEREO_VFD_TAPE ||
            this == STEREO_CONSOLE_GREEN

    val isVideoBackground: Boolean
        get() = this == VIDEO_BACKGROUND

    val isDepthStage: Boolean
        get() = this == DEPTH_STAGE

    val isGaussianSplat: Boolean
        get() = this == GAUSSIAN_3D_SPLAT

    val isDepthFamily: Boolean
        get() = this == DEPTH_STAGE || this == GAUSSIAN_3D_SPLAT

    val isReactiveStemStyle: Boolean
        get() = this == RADIAL_FUME || this == SAPPHIRE_WISP

    val supportsGlowBlur: Boolean
        get() = !isVideoBackground && !isDepthStage && !isGaussianSplat

    val supportsFrequencyTilt: Boolean
        get() = !isVideoBackground && !isDepthStage && !isGaussianSplat && !isStereoMeter && !isReactiveStemStyle &&
            this != OSCILLOSCOPE && this != CRT_PHOSPHOR && this != PSYCHEDELIC_PLASMA

    val supportsAnimationSpeed: Boolean
        get() = !isStereoMeter && !isVideoBackground

    val supportsAlbumArtBackdrop: Boolean
        get() = true
}

@Immutable
data class VisualizerVideoItem(
    val id: String,
    val title: String,
    val isBundled: Boolean,
    val rawResName: String? = null,
    val filePath: String? = null,
    val durationMs: Long = 0L
)

val BUNDLED_VISUALIZER_VIDEOS: List<VisualizerVideoItem> = listOf(
    VisualizerVideoItem(
        id = "bundled_storm_blue",
        title = "Blue Storm Loop",
        isBundled = true,
        rawResName = "video_storm_blue",
        durationMs = 7000L
    ),
    VisualizerVideoItem(
        id = "bundled_plasma_red",
        title = "Magma Plasma Loop",
        isBundled = true,
        rawResName = "video_plasma_red",
        durationMs = 6000L
    ),
    VisualizerVideoItem(
        id = "bundled_radial_fume",
        title = "Radial Fume",
        isBundled = true,
        rawResName = "video_radial_fume",
        durationMs = 8000L
    ),
    VisualizerVideoItem(
        id = "bundled_sapphire_wisp",
        title = "Sapphire Wisp",
        isBundled = true,
        rawResName = "video_sapphire_wisp",
        durationMs = 8000L
    )
)

fun encodeUserVideoItems(items: List<VisualizerVideoItem>): String {
    if (items.isEmpty()) return ""
    return items.joinToString("\n") { item ->
        listOf(
            URLEncoder.encode(item.id, "UTF-8"),
            URLEncoder.encode(item.title, "UTF-8"),
            URLEncoder.encode(item.filePath.orEmpty(), "UTF-8"),
            item.durationMs.toString()
        ).joinToString("|")
    }
}

fun decodeUserVideoItems(raw: String?): List<VisualizerVideoItem> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.lineSequence().mapNotNull { line ->
        val parts = line.split("|")
        if (parts.size < 4) return@mapNotNull null
        val id = runCatching { URLDecoder.decode(parts[0], "UTF-8") }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val title = runCatching { URLDecoder.decode(parts[1], "UTF-8") }.getOrNull().orEmpty().ifBlank { "Custom Video" }
        val filePath = runCatching { URLDecoder.decode(parts[2], "UTF-8") }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val durationMs = parts[3].toLongOrNull() ?: 0L
        VisualizerVideoItem(
            id = id,
            title = title,
            isBundled = false,
            filePath = filePath,
            durationMs = durationMs
        )
    }.toList()
}

enum class VisualizerColorScheme(val label: String) {
    ALBUM_ART("Song Artwork"),
    CYBER_CYAN("Cyber Cyan"),
    NEON_VIOLET("Neon Violet"),
    SUNSET_EMBER("Sunset Ember"),
    EMERALD_MATRIX("Emerald Matrix"),
    RAINBOW_PRISM("Rainbow Prism"),
    MONOCHROME_ICE("Monochrome Ice")
}

enum class ReactiveVisualizerColorMode(val label: String) {
    VIDEO_ORIGINAL("Video Original"),
    ALBUM_ART("Album Art"),
    MANUAL("Manual")
}

enum class AppThemeStyle(val label: String, val subtitle: String) {
    DARK_STUDIO("Dark Studio", "Deep obsidian surface & luminous accents"),
    PURE_OLED("Pure Black OLED", "True #000000 black for zero glow bleed"),
    GLASS("Apple Glass", "Translucent liquid-glass panels & luminous edge reflections"),
    SKEUOMORPHIC("Hardware Rack", "Metallic bezels & recessed DSP meters"),
    FLAT_MINIMAL("Flat Contrast", "Crisp matte automotive high-legibility UI")
}

enum class LyricFontFamily(val label: String) {
    DEFAULT("Default"),
    ROBOTO("Roboto"),
    MODERN_ANTIQUA("Modern Antiqua"),
    OUTFIT("Outfit"),
    PIXEL("Pixel");

    fun next(): LyricFontFamily = entries[(ordinal + 1) % entries.size]
}

enum class LyricFontSize(
    val label: String,
    val listActiveSp: Float,
    val listInactiveSp: Float,
    val fullscreenActiveSp: Float,
    val fullscreenInactiveSp: Float,
    val overlaySp: Float
) {
    NORMAL("Normal", 20f, 15f, 26f, 18f, 16f),
    BIG("Big", 26f, 19f, 32f, 22f, 21f),
    VERY_BIG("Very Big", 32f, 23f, 38f, 26f, 26f);

    fun next(): LyricFontSize = entries[(ordinal + 1) % entries.size]
}

enum class LyricTransitionEffect(val label: String) {
    NORMAL("Normal"),
    SCROLL_UP("Scroll Up"),
    SLIDE_RTL("Slide Right-to-Left"),
    FLOW("Flow");

    fun next(): LyricTransitionEffect = entries[(ordinal + 1) % entries.size]
}

enum class BigLyricAnimation(val label: String) {
    SCROLL_UP("Scroll Up"),
    TOP_ZOOM_SCROLL("Top & Zoom"),
    FLY_IN_OUT("Fly In & Out"),
    ROTATE("Rotate"),
    DISTORTION("Distortion"),
    BOUNCE("Bounce");

    fun next(): BigLyricAnimation = entries[(ordinal + 1) % entries.size]
}

enum class BigLyricColorOption(val label: String, val argbHex: Long?) {
    AUTO("Auto", null),
    WHITE("White", 0xFFFFFFFF),
    CYAN("Cyan", 0xFF00E5FF),
    GOLD("Gold", 0xFFFFD54F),
    ROSE("Rose", 0xFFFF5282),
    EMERALD("Emerald", 0xFF00E676);

    fun next(): BigLyricColorOption = entries[(ordinal + 1) % entries.size]
}

enum class LyricVisualEffect(val label: String) {
    NONE("None"),
    FIRE("Fire"),
    WATER_DROP("Water Drop"),
    FROZEN("Frozen"),
    SMOKE("Smoke"),
    MIST("Mist");

    fun next(): LyricVisualEffect = entries[(ordinal + 1) % entries.size]
}

enum class LyricEngineStyle(val label: String) {
    MODERN("Modern"),
    CLASSIC("Classic"),
    KINETIC("Kinetic");

    fun next(): LyricEngineStyle = entries[(ordinal + 1) % entries.size]
}

@Immutable
data class LyricDoubleTapAdvance(
    val engineStyle: LyricEngineStyle,
    val bigLyricAnimation: BigLyricAnimation,
    val modernLyricAnimationStyle: ModernLyricAnimationStyle,
    val feedbackLabel: String
)

enum class CinemaKineticPreset(val label: String) {
    OVERSIZED_CROP_ZOOM("Oversized Crop"),
    CROSS_SLIDE_SPLIT("Cross Slide"),
    LAYERED_DEPTH_DRIFT("Layered Drift"),
    WORD_EMPHASIS_IMPACT("Word Impact"),
    CINEMA_WIDE_TRACK("Wide Sweep"),
    ECHO_DISSOLVE("Echo Dissolve")
}

enum class KineticLyricColorMode(val label: String) {
    ARTWORK_NEON("Artwork Neon"),
    WHITE("White"),
    SLOW_RGB("Slow RGB");

    fun next(): KineticLyricColorMode = entries[(ordinal + 1) % entries.size]
}

@Immutable
data class VideoMotionFrame(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val zoom: Float = 0f,
    val energy: Float = 0f,
    val isTracking: Boolean = false
)

enum class ModernLyricAnimationStyle(val label: String, val subtitle: String) {
    CINEMATIC("Cinematic", "3D depth tilt & smooth vertical scroll"),
    FLOW("Flow", "Fluid lateral wave-glide & luminous gradient"),
    PIXELATE("Pixelate", "Outgoing lyric shrinks, pixelates & fades out"),
    MINIMAL("Minimal", "Crisp fade cross-dissolve with zero tilt or drift");

    fun next(): ModernLyricAnimationStyle = entries[(ordinal + 1) % entries.size]
}

enum class ModernLyricWordMode(val label: String) {
    WORD_BY_WORD("Word by Word"),
    LINE_BY_LINE("Line by Line");

    fun next(): ModernLyricWordMode = entries[(ordinal + 1) % entries.size]
}

enum class ModernLyricNeonStyle(val label: String) {
    SMOOTH("Smooth Neon"),
    FLICKER("Flickering Neon");

    fun next(): ModernLyricNeonStyle = entries[(ordinal + 1) % entries.size]
}

enum class WordZoomLevel(
    val label: String,
    val multiplier: Float,
    val activeScale: Float,
    val bridgeScale: Float,
    val inactiveScale: Float
) {
    ZOOM_2X("2x", 2f, activeScale = 1.56f, bridgeScale = 0.94f, inactiveScale = 0.78f),
    ZOOM_3X("3x", 3f, activeScale = 1.86f, bridgeScale = 0.86f, inactiveScale = 0.62f),
    ZOOM_4X("4x", 4f, activeScale = 2.16f, bridgeScale = 0.80f, inactiveScale = 0.54f);

    fun next(): WordZoomLevel = entries[(ordinal + 1) % entries.size]
}

enum class DepthMaterial(val label: String) {
    SAND("Sand"),
    FIRE("Fire"),
    SMOKE("Smoke"),
    NONE("None");

    fun next(): DepthMaterial = entries[(ordinal + 1) % entries.size]
}

enum class FireOrigin(val label: String) {
    SIDES("Sides"),
    TOP("Top"),
    SIDES_AND_TOP("Sides & Top")
}

enum class RefillAudioDriver(val label: String) {
    NONE("Steady"),
    BASS("Bass"),
    HIHAT("Hi-Hat"),
    SNARE("Snare");

    fun next(): RefillAudioDriver = entries[(ordinal + 1) % entries.size]
}

enum class SandBassPulseMode(val label: String, val description: String) {
    RIPPLE("Ripple", "Bass hits radiate outward ripples across the sand."),
    WAVE("Wave", "Bass hits sweep sideways across the image in waves."),
    SWIRL("Swirl", "Bass hits spin sand outward with a playful hop.")
}

@Immutable
data class MaterialPhysicsConfig(
    val amount: Float = 1.0f,
    val weight: Float = 1.0f,
    val thickness: Float = 1.0f,
    val refillSpeed: Float = 1.0f,
    val refillAudioDriver: RefillAudioDriver = RefillAudioDriver.NONE,
    val opacity: Float = 0.78f
)

enum class RenderEngineMode(val label: String, val subtitle: String) {
    OPENGL("OpenGL ES", "GPU-accelerated shaders, real bloom & smooth 3D meters (Recommended)"),
    STANDARD("Standard Canvas", "Classic Compose 2D Canvas rendering")
}

val ALLOWED_FPS_OPTIONS = listOf(30, 60, 90)

@Immutable
data class VisualizerConfig(
    val renderEngineMode: RenderEngineMode = RenderEngineMode.OPENGL,
    val styleIndex: Int = 0,
    val colorScheme: VisualizerColorScheme = VisualizerColorScheme.ALBUM_ART,
    val backgroundHex: Long = 0xFF070911,
    val useOledBlackBg: Boolean = false,
    val showAlbumArtBg: Boolean = true,
    val albumArtVisibility: Float = 0.40f,
    val intensity: Float = 1.0f,
    val sensitivity: Float = 1.1f,
    val drumSensitivity: Float = 1.0f,
    val frequencyTilt: Float = 0.0f,
    val animationSpeed: Float = 1.0f,
    val targetFps: Int = 60,
    val glowBlur: Float = 0.19f,
    val brightness: Float = 0.80f,
    val transparency: Float = 0.9f,
    val depthStrength: Float = 0.20f,
    val depthTiltSensitivity: Float = 1.0f,
    val depthMovementAmount: Float = 1.0f,
    val depthMovementSpeed: Float = 1.0f,
    val depthMaterial: DepthMaterial = DepthMaterial.SAND,
    val depthMaterialOpacity: Float = 0.78f,
    val sandMatchArtworkColor: Boolean = true,
    val sandSpeed: Float = 1.0f,
    val sandBassPulseEnabled: Boolean = false,
    val sandBassPulseMode: SandBassPulseMode = SandBassPulseMode.RIPPLE,
    val sandBassPulseStrength: Float = 1.0f,
    val fireOrigin: FireOrigin = FireOrigin.SIDES_AND_TOP,
    val smokeDensity: Float = 0.85f,
    val gaussianSplatDensity: Float = 1.0f,
    val stereo3dDepthEnabled: Boolean = true,
    val playerMenuGlassEnabled: Boolean = true,
    val sandPhysics: MaterialPhysicsConfig = MaterialPhysicsConfig(amount = 1.0f, opacity = 0.78f),
    val firePhysics: MaterialPhysicsConfig = MaterialPhysicsConfig(amount = 0.55f, opacity = 0.45f),
    val smokePhysics: MaterialPhysicsConfig = MaterialPhysicsConfig(amount = 0.85f, opacity = 0.80f),
    val showTrackOverlay: Boolean = true,
    val showLyricsOverlay: Boolean = true,
    val showClockOverlay: Boolean = true,
    val lyricEngineStyle: LyricEngineStyle = LyricEngineStyle.MODERN,
    val modernLyricAnimationStyle: ModernLyricAnimationStyle = ModernLyricAnimationStyle.CINEMATIC,
    val modernLyricWordMode: ModernLyricWordMode = ModernLyricWordMode.WORD_BY_WORD,
    val modernLyricWordZoomEnabled: Boolean = true,
    val modernLyricNeonStyle: ModernLyricNeonStyle = ModernLyricNeonStyle.SMOOTH,
    val modernLyricIntensity: Float = 1.0f,
    val modernLyricSpeed: Float = 1.0f,
    val modernLyricAnimationsEnabled: Boolean = true,
    val modernLyricOffsetX: Float = 0f,
    val modernLyricOffsetY: Float = 0f,
    val modernLyricDragEnabled: Boolean = true,
    val modernLyricDoubleTapStyleEnabled: Boolean = true,
    val wordZoomLevel: WordZoomLevel = WordZoomLevel.ZOOM_2X,
    val wordGapScale: Float = 1.0f,
    val cinemaIntensity: Float = 1.0f,
    val cinemaSpeed: Float = 1.0f,
    val cinemaScale: Float = 1.0f,
    val cinemaSpacing: Float = 1.0f,
    val cinemaOpacity: Float = 0.95f,
    val cinemaMatchVideoMotion: Boolean = true,
    val cinemaColorMode: KineticLyricColorMode = KineticLyricColorMode.ARTWORK_NEON,
    val classicWordMode: ModernLyricWordMode = ModernLyricWordMode.LINE_BY_LINE,
    val lyricFontSize: LyricFontSize = LyricFontSize.NORMAL,
    val lyricFontFamily: LyricFontFamily = LyricFontFamily.DEFAULT,
    val lyricTransitionEffect: LyricTransitionEffect = LyricTransitionEffect.FLOW,
    val bigLyricAnimation: BigLyricAnimation = BigLyricAnimation.SCROLL_UP,
    val bigLyricColor: BigLyricColorOption = BigLyricColorOption.AUTO,
    val bigLyricTransparencyPercent: Int = 20,
    val lyricVisualEffect: LyricVisualEffect = LyricVisualEffect.NONE,
    val lyricCharPreZoomEnabled: Boolean = true,
    val bigLyricOffsetX: Float = 0f,
    val bigLyricOffsetY: Float = 0f,
    val themeStyle: AppThemeStyle = AppThemeStyle.DARK_STUDIO,
    val customAccentHex: Long = 0xFF00E5FF,
    val favoriteStyleIndices: Set<Int> = emptySet(),
    val favoritesOnlyMode: Boolean = false,
    val selectedVideoId: String = "bundled_storm_blue",
    val userVideos: List<VisualizerVideoItem> = emptyList(),
    val videoBrightness: Float = 0.80f,
    val videoBassBoostEnabled: Boolean = true,
    val videoBassBoostIntensity: Float = 0.55f,
    val reactiveBassEnabled: Boolean = true,
    val reactiveSnareEnabled: Boolean = true,
    val reactiveHiHatEnabled: Boolean = true,
    val reactiveVocalsEnabled: Boolean = true,
    val reactiveColorMode: ReactiveVisualizerColorMode = ReactiveVisualizerColorMode.VIDEO_ORIGINAL,
    val reactiveManualColorHex: Long = 0xFF38F2FF
) {
    val activeStyle: VisualizerStyle
        get() = VisualizerStyle.entries.getOrElse(styleIndex) { VisualizerStyle.CLASSIC_BARS }

    val effectiveAlbumArtVisibility: Float
        get() = if (!showAlbumArtBg) 0f else albumArtVisibility.coerceIn(0f, 1f)

    fun displayableStyles(): List<VisualizerStyle> {
        val favs = favoriteStyleIndices.filter { it in 0 until VisualizerStyle.entries.size }
        return if (favoritesOnlyMode && favs.isNotEmpty()) {
            VisualizerStyle.entries.filter { it.index in favs }
        } else {
            VisualizerStyle.entries
        }
    }

    fun allAvailableVideos(): List<VisualizerVideoItem> = BUNDLED_VISUALIZER_VIDEOS + userVideos

    fun activeVideo(): VisualizerVideoItem =
        allAvailableVideos().firstOrNull { it.id == selectedVideoId } ?: BUNDLED_VISUALIZER_VIDEOS.first()

    fun physicsFor(material: DepthMaterial): MaterialPhysicsConfig = when (material) {
        DepthMaterial.SAND -> sandPhysics
        DepthMaterial.FIRE -> firePhysics
        DepthMaterial.SMOKE -> smokePhysics
        DepthMaterial.NONE -> MaterialPhysicsConfig()
    }

    fun withMaterialPhysics(
        material: DepthMaterial,
        transform: (MaterialPhysicsConfig) -> MaterialPhysicsConfig
    ): VisualizerConfig = when (material) {
        DepthMaterial.SAND -> copy(sandPhysics = transform(sandPhysics))
        DepthMaterial.FIRE -> copy(firePhysics = transform(firePhysics))
        DepthMaterial.SMOKE -> copy(smokePhysics = transform(smokePhysics))
        DepthMaterial.NONE -> this
    }

    /**
     * Cycles modes within the active lyric style, then advances to the next style:
     * Classic (6 animations) -> Modern (4 animations) -> Kinetic (single style) -> Classic.
     */
    fun advanceLyricModeOrStyleOnDoubleTap(): LyricDoubleTapAdvance = when (lyricEngineStyle) {
        LyricEngineStyle.CLASSIC -> {
            val anims = BigLyricAnimation.entries
            val nextIdx = anims.indexOf(bigLyricAnimation) + 1
            if (nextIdx < anims.size) {
                val nextAnim = anims[nextIdx]
                LyricDoubleTapAdvance(
                    engineStyle = LyricEngineStyle.CLASSIC,
                    bigLyricAnimation = nextAnim,
                    modernLyricAnimationStyle = modernLyricAnimationStyle,
                    feedbackLabel = "Classic: ${nextAnim.label}"
                )
            } else {
                val firstModern = ModernLyricAnimationStyle.entries.first()
                LyricDoubleTapAdvance(
                    engineStyle = LyricEngineStyle.MODERN,
                    bigLyricAnimation = bigLyricAnimation,
                    modernLyricAnimationStyle = firstModern,
                    feedbackLabel = "Modern: ${firstModern.label}"
                )
            }
        }
        LyricEngineStyle.MODERN -> {
            val styles = ModernLyricAnimationStyle.entries
            val nextIdx = styles.indexOf(modernLyricAnimationStyle) + 1
            if (nextIdx < styles.size) {
                val nextModern = styles[nextIdx]
                LyricDoubleTapAdvance(
                    engineStyle = LyricEngineStyle.MODERN,
                    bigLyricAnimation = bigLyricAnimation,
                    modernLyricAnimationStyle = nextModern,
                    feedbackLabel = "Modern: ${nextModern.label}"
                )
            } else {
                LyricDoubleTapAdvance(
                    engineStyle = LyricEngineStyle.KINETIC,
                    bigLyricAnimation = bigLyricAnimation,
                    modernLyricAnimationStyle = modernLyricAnimationStyle,
                    feedbackLabel = "Kinetic"
                )
            }
        }
        LyricEngineStyle.KINETIC -> {
            val firstClassic = BigLyricAnimation.entries.first()
            LyricDoubleTapAdvance(
                engineStyle = LyricEngineStyle.CLASSIC,
                bigLyricAnimation = firstClassic,
                modernLyricAnimationStyle = modernLyricAnimationStyle,
                feedbackLabel = "Classic: ${firstClassic.label}"
            )
        }
    }
}
