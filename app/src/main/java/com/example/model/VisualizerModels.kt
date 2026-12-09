package com.example.model

import androidx.compose.runtime.Immutable

enum class VisualizerCategory(val label: String) {
    SPECTRUM("Spectrum"),
    RADIAL("Radial & Halo"),
    WAVEFORM("Waveform"),
    PARTICLES("Particles"),
    GEOMETRIC("Geometric"),
    PSYCHEDELIC("Psychedelic"),
    RETRO("Retro 2000s")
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
    CIRCULAR_SPECTRUM(3, "Circular Ring", VisualizerCategory.RADIAL, "360-degree radial spectrum bars"),
    DUAL_RING(4, "Dual Counter-Ring", VisualizerCategory.RADIAL, "Inner bass ring and outer treble corona"),
    RADIAL_SUNBURST(5, "Radial Sunburst", VisualizerCategory.RADIAL, "Beat-reactive star rays and energy core"),
    OSCILLOSCOPE(6, "Neon Oscilloscope", VisualizerCategory.WAVEFORM, "Crisp multi-trace time-domain scope"),
    RIBBON_FLOW(7, "Harmonic Ribbons", VisualizerCategory.WAVEFORM, "Layered sine-modulated silk waves"),
    TERRAIN_GRID(8, "Synthwave Terrain", VisualizerCategory.WAVEFORM, "3D perspective horizon grid wave"),
    PARTICLE_CONSTELLATION(9, "Constellation", VisualizerCategory.PARTICLES, "Connected nodes reacting to beat transients"),
    EMBER_VORTEX(10, "Ember Vortex", VisualizerCategory.PARTICLES, "Swirling orbital particles driven by mids"),
    KALEIDOSCOPE(11, "Prism Kaleidoscope", VisualizerCategory.GEOMETRIC, "Symmetric crystalline shards pulsing to audio"),
    HEX_MATRIX(12, "Hexagon Matrix", VisualizerCategory.GEOMETRIC, "Honeycomb audio-reactive cell grid"),
    PSYCHEDELIC_PLASMA(13, "Chroma Plasma", VisualizerCategory.PSYCHEDELIC, "Organic interference rings and hue shifts"),
    LAVA_AURORA(14, "Lava Aurora", VisualizerCategory.PSYCHEDELIC, "Fluid morphing chromatic energy fields"),
    WINAMP_PEAK(15, "2000s Peak Meter", VisualizerCategory.RETRO, "Retro green-amber-red segmented VU analyzer"),
    CRT_PHOSPHOR(16, "CRT Phosphor XY", VisualizerCategory.RETRO, "Vintage Lissajous phase & scanline scope"),
    PIXEL_MATRIX(17, "Dot Matrix VU", VisualizerCategory.RETRO, "Retro 16x12 hardware LED matrix display"),
    SOLAR_HALO(18, "Solar Halo", VisualizerCategory.RADIAL, "Luminous breathing aura expanding on bass"),
    ORBITAL_GYRO(19, "Orbital Gyro", VisualizerCategory.RADIAL, "Tilted 3D gyroscopic rings per frequency band"),
    AUTO_MINIMAL(20, "Auto Horizon", VisualizerCategory.RADIAL, "Low-distraction automotive pulse & horizon"),
    STEREO_LED_VERTICAL(21, "Stereo LED (Vertical)", VisualizerCategory.RETRO, "Vertical stereo blue LED meter with top 2 red peak LEDs"),
    STEREO_LED_HORIZONTAL(22, "Stereo LED (Horizontal)", VisualizerCategory.RETRO, "Horizontal stereo blue LED meter with top 2 red peak LEDs"),
    ANALOG_STEREO_VU(23, "Analog Stereo VU", VisualizerCategory.RETRO, "Warm backlit twin analog level meters with swinging needles"),
    VFD_STEREO_VU(24, "Cyan VFD Stereo VU", VisualizerCategory.RETRO, "Cyan & red backlit VFD stereo VU meters (stacked in portrait, side-by-side in landscape)"),
    GOLD_WATTS_VU(25, "Warm Watts Stereo VU", VisualizerCategory.RETRO, "Vintage golden-amber WATTS/dB stereo meters (stacked in portrait, side-by-side in landscape)"),
    STORM_VIOLET_ROSE(26, "Violet-Rose Lightning", VisualizerCategory.PSYCHEDELIC, "Deep indigo thunderclouds with crimson-rose lightning strikes on bass peaks"),
    STORM_CYBER_BLUE(27, "Abyssal Cyan Storm", VisualizerCategory.PSYCHEDELIC, "Dark storm banks lit by electric cyan spider-web arcs on bass peaks"),
    STORM_EMERALD_VOLT(28, "Emerald Volt Storm", VisualizerCategory.PSYCHEDELIC, "Jade thunderheads crackling with neon green lightning bolts on bass peaks"),
    STORM_MAGMA_PLASMA(29, "Crimson Plasma Storm", VisualizerCategory.PSYCHEDELIC, "Turbulent violet-crimson nebula torn by blazing magma lightning on bass peaks"),
    NEBULA_SMOKE(30, "Nebula Smoke", VisualizerCategory.PSYCHEDELIC, "Drifting volumetric purple and magenta smoke billowing out of darkness");

    val isStereoMeter: Boolean
        get() = this == STEREO_LED_VERTICAL ||
            this == STEREO_LED_HORIZONTAL ||
            this == ANALOG_STEREO_VU ||
            this == VFD_STEREO_VU ||
            this == GOLD_WATTS_VU

    val isAtmosphericShaderStyle: Boolean
        get() = this == STORM_VIOLET_ROSE ||
            this == STORM_CYBER_BLUE ||
            this == STORM_EMERALD_VOLT ||
            this == STORM_MAGMA_PLASMA ||
            this == NEBULA_SMOKE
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

enum class AppThemeStyle(val label: String, val subtitle: String) {
    DARK_STUDIO("Dark Studio", "Deep obsidian surface & luminous accents"),
    PURE_OLED("Pure Black OLED", "True #000000 black for zero glow bleed"),
    GLASS("Glassmorphic", "Translucent frosted panels & hairline light"),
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
    CLASSIC("Classic");

    fun next(): LyricEngineStyle = entries[(ordinal + 1) % entries.size]
}

enum class ModernLyricAnimationStyle(val label: String, val subtitle: String) {
    CINEMATIC("Cinematic", "Dramatic depth, focus blur & 3D emergence"),
    FLOW("Flow", "Fluid directional drift & luminous gradient"),
    PULSE("Pulse", "Beat-reactive scale punch & energy aura"),
    MINIMAL("Minimal", "Refined editorial focus with subtle lift");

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

val ALLOWED_FPS_OPTIONS = listOf(30, 60, 90)

@Immutable
data class VisualizerConfig(
    val styleIndex: Int = 0,
    val colorScheme: VisualizerColorScheme = VisualizerColorScheme.ALBUM_ART,
    val backgroundHex: Long = 0xFF070911,
    val useOledBlackBg: Boolean = false,
    val showAlbumArtBg: Boolean = true,
    val intensity: Float = 1.0f,
    val sensitivity: Float = 1.1f,
    val frequencyTilt: Float = 0.0f,
    val animationSpeed: Float = 1.0f,
    val targetFps: Int = 60,
    val glowBlur: Float = 0.72f,
    val brightness: Float = 1.0f,
    val transparency: Float = 0.9f,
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
    val lyricFontSize: LyricFontSize = LyricFontSize.NORMAL,
    val lyricFontFamily: LyricFontFamily = LyricFontFamily.DEFAULT,
    val lyricTransitionEffect: LyricTransitionEffect = LyricTransitionEffect.FLOW,
    val showBigVisualizerLyrics: Boolean = false,
    val bigLyricAnimation: BigLyricAnimation = BigLyricAnimation.SCROLL_UP,
    val bigLyricColor: BigLyricColorOption = BigLyricColorOption.AUTO,
    val bigLyricTransparencyPercent: Int = 20,
    val lyricVisualEffect: LyricVisualEffect = LyricVisualEffect.NONE,
    val bigLyricOffsetX: Float = 0f,
    val bigLyricOffsetY: Float = 0f,
    val themeStyle: AppThemeStyle = AppThemeStyle.DARK_STUDIO,
    val customAccentHex: Long = 0xFF00E5FF,
    val favoriteStyleIndices: Set<Int> = emptySet(),
    val favoritesOnlyMode: Boolean = false
) {
    val activeStyle: VisualizerStyle
        get() = VisualizerStyle.entries.getOrElse(styleIndex) { VisualizerStyle.CLASSIC_BARS }

    fun displayableStyles(): List<VisualizerStyle> {
        val favs = favoriteStyleIndices.filter { it in 0 until VisualizerStyle.entries.size }
        return if (favoritesOnlyMode && favs.isNotEmpty()) {
            VisualizerStyle.entries.filter { it.index in favs }
        } else {
            VisualizerStyle.entries
        }
    }
}
