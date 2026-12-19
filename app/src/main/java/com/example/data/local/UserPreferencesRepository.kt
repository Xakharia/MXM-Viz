package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ALLOWED_FPS_OPTIONS
import com.example.model.AppThemeStyle
import com.example.model.AudioInputSource
import com.example.model.BigLyricAnimation
import com.example.model.BigLyricColorOption
import com.example.model.DepthMaterial
import com.example.model.FireOrigin
import com.example.model.KineticLyricColorMode
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontFamily
import com.example.model.LyricFontSize
import com.example.model.LyricTransitionEffect
import com.example.model.LyricVisualEffect
import com.example.model.MaterialPhysicsConfig
import com.example.model.SandBassPulseMode
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.ReactiveVisualizerColorMode
import com.example.model.RefillAudioDriver
import com.example.model.RenderEngineMode
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.model.WordZoomLevel
import com.example.model.decodeUserVideoItems
import com.example.model.encodeUserVideoItems
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "aa_visualizer_prefs")

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val RENDER_ENGINE_MODE = stringPreferencesKey("render_engine_mode")
        val STYLE_INDEX = intPreferencesKey("style_index")
        val COLOR_SCHEME = stringPreferencesKey("color_scheme")
        val BACKGROUND_HEX = longPreferencesKey("background_hex")
        val OLED_BG = booleanPreferencesKey("oled_bg")
        val ALBUM_ART_BG = booleanPreferencesKey("album_art_bg")
        val ALBUM_ART_VISIBILITY = floatPreferencesKey("album_art_visibility")
        val INTENSITY = floatPreferencesKey("intensity")
        val SENSITIVITY = floatPreferencesKey("sensitivity")
        val DRUM_SENSITIVITY = floatPreferencesKey("drum_sensitivity")
        val FREQ_TILT = floatPreferencesKey("freq_tilt")
        val ANIM_SPEED = floatPreferencesKey("anim_speed")
        val TARGET_FPS = intPreferencesKey("target_fps")
        val GLOW_BLUR = floatPreferencesKey("glow_blur")
        val BRIGHTNESS = floatPreferencesKey("brightness")
        val TRANSPARENCY = floatPreferencesKey("transparency")
        val DEPTH_STRENGTH = floatPreferencesKey("depth_strength")
        val DEPTH_TILT_SENSITIVITY = floatPreferencesKey("depth_tilt_sensitivity")
        val DEPTH_MOVEMENT_AMOUNT = floatPreferencesKey("depth_movement_amount")
        val DEPTH_MOVEMENT_SPEED = floatPreferencesKey("depth_movement_speed")
        val DEPTH_MATERIAL = stringPreferencesKey("depth_material")
        val DEPTH_MATERIAL_OPACITY = floatPreferencesKey("depth_material_opacity")
        val SAND_MATCH_ARTWORK_COLOR = booleanPreferencesKey("sand_match_artwork_color")
        val FIRE_ORIGIN = stringPreferencesKey("fire_origin")
        val SMOKE_DENSITY = floatPreferencesKey("smoke_density")
        val GAUSSIAN_SPLAT_DENSITY = floatPreferencesKey("gaussian_splat_density")
        val STEREO_3D_DEPTH_ENABLED = booleanPreferencesKey("stereo_3d_depth_enabled")
        val PLAYER_MENU_GLASS_ENABLED = booleanPreferencesKey("player_menu_glass_enabled")
        val SAND_AMOUNT = floatPreferencesKey("sand_amount")
        val SAND_WEIGHT = floatPreferencesKey("sand_weight")
        val SAND_THICKNESS = floatPreferencesKey("sand_thickness")
        val SAND_REFILL_SPEED = floatPreferencesKey("sand_refill_speed")
        val SAND_REFILL_AUDIO = stringPreferencesKey("sand_refill_audio")
        val SAND_OPACITY = floatPreferencesKey("sand_opacity")
        val SAND_SPEED = floatPreferencesKey("sand_speed")
        val SAND_BASS_PULSE_ENABLED = booleanPreferencesKey("sand_bass_pulse_enabled")
        val SAND_BASS_PULSE_MODE = stringPreferencesKey("sand_bass_pulse_mode")
        val SAND_BASS_PULSE_STRENGTH = floatPreferencesKey("sand_bass_pulse_strength")
        val FIRE_AMOUNT = floatPreferencesKey("fire_amount")
        val FIRE_WEIGHT = floatPreferencesKey("fire_weight")
        val FIRE_THICKNESS = floatPreferencesKey("fire_thickness")
        val FIRE_REFILL_SPEED = floatPreferencesKey("fire_refill_speed")
        val FIRE_REFILL_AUDIO = stringPreferencesKey("fire_refill_audio")
        val FIRE_OPACITY = floatPreferencesKey("fire_opacity")
        val SMOKE_AMOUNT = floatPreferencesKey("smoke_amount")
        val SMOKE_WEIGHT = floatPreferencesKey("smoke_weight")
        val SMOKE_THICKNESS = floatPreferencesKey("smoke_thickness")
        val SMOKE_REFILL_SPEED = floatPreferencesKey("smoke_refill_speed")
        val SMOKE_REFILL_AUDIO = stringPreferencesKey("smoke_refill_audio")
        val SMOKE_OPACITY = floatPreferencesKey("smoke_opacity")
        val SHOW_TRACK = booleanPreferencesKey("show_track")
        val SHOW_LYRICS = booleanPreferencesKey("show_lyrics")
        val SHOW_CLOCK = booleanPreferencesKey("show_clock")
        val THEME_STYLE = stringPreferencesKey("theme_style")
        val ACCENT_HEX = longPreferencesKey("accent_hex")
        val FAVORITE_STYLES = stringSetPreferencesKey("favorite_styles")
        val FAVORITES_ONLY = booleanPreferencesKey("favorites_only")
        val SELECTED_VIDEO_ID = stringPreferencesKey("selected_video_id")
        val USER_VIDEOS_SERIALIZED = stringPreferencesKey("user_videos_serialized")
        val AUDIO_INPUT_SOURCE = stringPreferencesKey("audio_input_source")
        val AUTO_LYRICS_FETCH = booleanPreferencesKey("auto_lyrics_fetch")
        val FIRST_RUN_PERMISSIONS_PROMPTED = booleanPreferencesKey("first_run_permissions_prompted")
        val LYRIC_FONT_SIZE = stringPreferencesKey("lyric_font_size")
        val LYRIC_FONT_FAMILY = stringPreferencesKey("lyric_font_family")
        val LYRIC_TRANSITION_EFFECT = stringPreferencesKey("lyric_transition_effect")
        val BIG_LYRIC_ANIMATION = stringPreferencesKey("big_lyric_animation")
        val BIG_LYRIC_COLOR = stringPreferencesKey("big_lyric_color")
        val BIG_LYRIC_TRANSPARENCY_PERCENT = intPreferencesKey("big_lyric_transparency_percent")
        val LYRIC_VISUAL_EFFECT = stringPreferencesKey("lyric_visual_effect")
        val BIG_LYRIC_OFFSET_X = floatPreferencesKey("big_lyric_offset_x")
        val BIG_LYRIC_OFFSET_Y = floatPreferencesKey("big_lyric_offset_y")
        val LYRIC_ENGINE_STYLE = stringPreferencesKey("lyric_engine_style")
        val MODERN_LYRIC_ANIM_STYLE = stringPreferencesKey("modern_lyric_anim_style")
        val MODERN_LYRIC_WORD_MODE = stringPreferencesKey("modern_lyric_word_mode")
        val MODERN_LYRIC_WORD_ZOOM_ENABLED = booleanPreferencesKey("modern_lyric_word_zoom_enabled")
        val MODERN_LYRIC_NEON_STYLE = stringPreferencesKey("modern_lyric_neon_style")
        val MODERN_LYRIC_INTENSITY = floatPreferencesKey("modern_lyric_intensity")
        val MODERN_LYRIC_SPEED = floatPreferencesKey("modern_lyric_speed")
        val MODERN_LYRIC_ANIM_ENABLED = booleanPreferencesKey("modern_lyric_anim_enabled")
        val MODERN_LYRIC_OFFSET_X = floatPreferencesKey("modern_lyric_offset_x")
        val MODERN_LYRIC_OFFSET_Y = floatPreferencesKey("modern_lyric_offset_y")
        val MODERN_LYRIC_DRAG_ENABLED = booleanPreferencesKey("modern_lyric_drag_enabled")
        val MODERN_LYRIC_DOUBLE_TAP_STYLE_ENABLED = booleanPreferencesKey("modern_lyric_double_tap_style_enabled")
        val CINEMA_INTENSITY = floatPreferencesKey("cinema_intensity")
        val CINEMA_SPEED = floatPreferencesKey("cinema_speed")
        val CINEMA_SCALE = floatPreferencesKey("cinema_scale")
        val CINEMA_SPACING = floatPreferencesKey("cinema_spacing")
        val CINEMA_OPACITY = floatPreferencesKey("cinema_opacity")
        val CINEMA_MATCH_VIDEO_MOTION = booleanPreferencesKey("cinema_match_video_motion")
        val CINEMA_COLOR_MODE = stringPreferencesKey("cinema_color_mode")
        val CLASSIC_WORD_MODE = stringPreferencesKey("classic_word_mode")
        val WORD_ZOOM_LEVEL = stringPreferencesKey("word_zoom_level")
        val WORD_GAP_SCALE = floatPreferencesKey("word_gap_scale")
        val LYRIC_CHAR_PRE_ZOOM_ENABLED = booleanPreferencesKey("lyric_char_pre_zoom_enabled")
        val VIDEO_BRIGHTNESS = floatPreferencesKey("video_brightness")
        val VIDEO_BASS_BOOST_ENABLED = booleanPreferencesKey("video_bass_boost_enabled")
        val VIDEO_BASS_BOOST_INTENSITY = floatPreferencesKey("video_bass_boost_intensity")
        val REACTIVE_BASS_ENABLED = booleanPreferencesKey("reactive_bass_enabled")
        val REACTIVE_SNARE_ENABLED = booleanPreferencesKey("reactive_snare_enabled")
        val REACTIVE_HIHAT_ENABLED = booleanPreferencesKey("reactive_hihat_enabled")
        val REACTIVE_VOCALS_ENABLED = booleanPreferencesKey("reactive_vocals_enabled")
        val REACTIVE_COLOR_MODE = stringPreferencesKey("reactive_color_mode")
        val REACTIVE_MANUAL_COLOR_HEX = longPreferencesKey("reactive_manual_color_hex")
    }

    val visualizerConfig: Flow<VisualizerConfig> = context.dataStore.data.map { prefs ->
        buildConfig(prefs)
    }

    val audioInputSource: Flow<AudioInputSource> = context.dataStore.data.map { prefs ->
        prefs[Keys.AUDIO_INPUT_SOURCE]?.let {
            runCatching { AudioInputSource.valueOf(it) }.getOrNull()
        } ?: AudioInputSource.EXTERNAL_SESSION
    }

    val autoLyricsEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.AUTO_LYRICS_FETCH] ?: true }

    val firstRunPermissionsPrompted: Flow<Boolean> =
        context.dataStore.data.map { it[Keys.FIRST_RUN_PERMISSIONS_PROMPTED] ?: false }

    private fun buildConfig(prefs: Preferences): VisualizerConfig {
        val favSet = (prefs[Keys.FAVORITE_STYLES]?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet())
            .filter { it in 0..VisualizerStyle.entries.lastIndex }
            .toSet()
        val storedFps = prefs[Keys.TARGET_FPS] ?: 60
        val validFps = if (storedFps in ALLOWED_FPS_OPTIONS) storedFps else 60
        val safeStyleIdx = (prefs[Keys.STYLE_INDEX] ?: 0).coerceIn(0, VisualizerStyle.entries.lastIndex)
        val storedArtBool = prefs[Keys.ALBUM_ART_BG]
        val clampedArtVis = (prefs[Keys.ALBUM_ART_VISIBILITY]
            ?: if (storedArtBool == false) 0f else 0.40f).coerceIn(0f, 1f)
        return VisualizerConfig(
            renderEngineMode = prefs[Keys.RENDER_ENGINE_MODE]?.let {
                runCatching { RenderEngineMode.valueOf(it) }.getOrNull()
            } ?: RenderEngineMode.OPENGL,
            styleIndex = safeStyleIdx,
            colorScheme = prefs[Keys.COLOR_SCHEME]?.let {
                runCatching { VisualizerColorScheme.valueOf(it) }.getOrNull()
            } ?: VisualizerColorScheme.ALBUM_ART,
            backgroundHex = prefs[Keys.BACKGROUND_HEX] ?: 0xFF070911,
            useOledBlackBg = prefs[Keys.OLED_BG] ?: false,
            showAlbumArtBg = clampedArtVis > 0.005f,
            albumArtVisibility = clampedArtVis,
            intensity = prefs[Keys.INTENSITY] ?: 1.0f,
            sensitivity = prefs[Keys.SENSITIVITY] ?: 1.1f,
            drumSensitivity = (prefs[Keys.DRUM_SENSITIVITY] ?: 1.0f).coerceIn(0.3f, 2.5f),
            frequencyTilt = prefs[Keys.FREQ_TILT] ?: 0.0f,
            animationSpeed = prefs[Keys.ANIM_SPEED] ?: 1.0f,
            targetFps = validFps,
            glowBlur = (prefs[Keys.GLOW_BLUR] ?: 0.19f).coerceIn(0f, 1f),
            brightness = (prefs[Keys.BRIGHTNESS] ?: 0.80f).coerceIn(0.2f, 1.0f),
            transparency = prefs[Keys.TRANSPARENCY] ?: 0.9f,
            depthStrength = (prefs[Keys.DEPTH_STRENGTH] ?: 0.20f).coerceIn(0.0f, 2.0f),
            depthTiltSensitivity = (prefs[Keys.DEPTH_TILT_SENSITIVITY] ?: 1.0f).coerceIn(0.2f, 2.5f),
            depthMovementAmount = (prefs[Keys.DEPTH_MOVEMENT_AMOUNT] ?: 1.0f).coerceIn(0.0f, 2.0f),
            depthMovementSpeed = (prefs[Keys.DEPTH_MOVEMENT_SPEED] ?: 1.0f).coerceIn(0.2f, 2.5f),
            depthMaterial = prefs[Keys.DEPTH_MATERIAL]?.let {
                runCatching { DepthMaterial.valueOf(it) }.getOrNull()
            } ?: DepthMaterial.SAND,
            depthMaterialOpacity = (prefs[Keys.DEPTH_MATERIAL_OPACITY] ?: 0.78f).coerceIn(0.0f, 1.0f),
            sandMatchArtworkColor = prefs[Keys.SAND_MATCH_ARTWORK_COLOR] ?: true,
            sandSpeed = (prefs[Keys.SAND_SPEED] ?: 1.0f).coerceIn(0.0f, 2.0f),
            sandBassPulseEnabled = prefs[Keys.SAND_BASS_PULSE_ENABLED] ?: false,
            sandBassPulseMode = prefs[Keys.SAND_BASS_PULSE_MODE]?.let {
                runCatching { SandBassPulseMode.valueOf(it) }.getOrNull()
            } ?: SandBassPulseMode.RIPPLE,
            sandBassPulseStrength = (prefs[Keys.SAND_BASS_PULSE_STRENGTH] ?: 1.0f).coerceIn(0.2f, 2.0f),
            fireOrigin = prefs[Keys.FIRE_ORIGIN]?.let {
                runCatching { FireOrigin.valueOf(it) }.getOrNull()
            } ?: FireOrigin.SIDES_AND_TOP,
            smokeDensity = (prefs[Keys.SMOKE_DENSITY] ?: 0.85f).coerceIn(0.0f, 1.5f),
            gaussianSplatDensity = (prefs[Keys.GAUSSIAN_SPLAT_DENSITY] ?: 1.0f).coerceIn(0.60f, 1.40f),
            stereo3dDepthEnabled = prefs[Keys.STEREO_3D_DEPTH_ENABLED] ?: true,
            playerMenuGlassEnabled = prefs[Keys.PLAYER_MENU_GLASS_ENABLED] ?: true,
            sandPhysics = MaterialPhysicsConfig(
                amount = (prefs[Keys.SAND_AMOUNT] ?: 1.0f).coerceIn(0.1f, 1.5f),
                weight = (prefs[Keys.SAND_WEIGHT] ?: 1.0f).coerceIn(0.2f, 2.5f),
                thickness = (prefs[Keys.SAND_THICKNESS] ?: 1.0f).coerceIn(0.2f, 2.0f),
                refillSpeed = (prefs[Keys.SAND_REFILL_SPEED] ?: 1.0f).coerceIn(0.0f, 2.5f),
                refillAudioDriver = prefs[Keys.SAND_REFILL_AUDIO]?.let {
                    runCatching { RefillAudioDriver.valueOf(it) }.getOrNull()
                } ?: RefillAudioDriver.NONE,
                opacity = (prefs[Keys.SAND_OPACITY] ?: prefs[Keys.DEPTH_MATERIAL_OPACITY] ?: 0.78f).coerceIn(0.0f, 1.0f)
            ),
            firePhysics = MaterialPhysicsConfig(
                amount = (prefs[Keys.FIRE_AMOUNT] ?: 0.55f).coerceIn(0.1f, 1.5f),
                weight = (prefs[Keys.FIRE_WEIGHT] ?: 1.0f).coerceIn(0.2f, 2.5f),
                thickness = (prefs[Keys.FIRE_THICKNESS] ?: 1.0f).coerceIn(0.2f, 2.0f),
                refillSpeed = (prefs[Keys.FIRE_REFILL_SPEED] ?: 1.0f).coerceIn(0.0f, 2.5f),
                refillAudioDriver = prefs[Keys.FIRE_REFILL_AUDIO]?.let {
                    runCatching { RefillAudioDriver.valueOf(it) }.getOrNull()
                } ?: RefillAudioDriver.NONE,
                opacity = (prefs[Keys.FIRE_OPACITY] ?: 0.45f).coerceIn(0.0f, 1.0f)
            ),
            smokePhysics = MaterialPhysicsConfig(
                amount = (prefs[Keys.SMOKE_AMOUNT] ?: 0.85f).coerceIn(0.1f, 1.5f),
                weight = (prefs[Keys.SMOKE_WEIGHT] ?: 1.0f).coerceIn(0.2f, 2.5f),
                thickness = (prefs[Keys.SMOKE_THICKNESS] ?: 1.0f).coerceIn(0.2f, 2.0f),
                refillSpeed = (prefs[Keys.SMOKE_REFILL_SPEED] ?: 1.0f).coerceIn(0.0f, 2.5f),
                refillAudioDriver = prefs[Keys.SMOKE_REFILL_AUDIO]?.let {
                    runCatching { RefillAudioDriver.valueOf(it) }.getOrNull()
                } ?: RefillAudioDriver.NONE,
                opacity = (prefs[Keys.SMOKE_OPACITY] ?: 0.80f).coerceIn(0.0f, 1.0f)
            ),
            showTrackOverlay = prefs[Keys.SHOW_TRACK] ?: true,
            showLyricsOverlay = prefs[Keys.SHOW_LYRICS] ?: true,
            showClockOverlay = prefs[Keys.SHOW_CLOCK] ?: true,
            lyricEngineStyle = prefs[Keys.LYRIC_ENGINE_STYLE]?.let {
                runCatching { LyricEngineStyle.valueOf(it) }.getOrNull()
            } ?: LyricEngineStyle.MODERN,
            modernLyricAnimationStyle = prefs[Keys.MODERN_LYRIC_ANIM_STYLE]?.let { saved ->
                if (saved == "PULSE") ModernLyricAnimationStyle.PIXELATE
                else runCatching { ModernLyricAnimationStyle.valueOf(saved) }.getOrNull()
            } ?: ModernLyricAnimationStyle.CINEMATIC,
            modernLyricWordMode = prefs[Keys.MODERN_LYRIC_WORD_MODE]?.let {
                runCatching { ModernLyricWordMode.valueOf(it) }.getOrNull()
            } ?: ModernLyricWordMode.WORD_BY_WORD,
            modernLyricWordZoomEnabled = prefs[Keys.MODERN_LYRIC_WORD_ZOOM_ENABLED] ?: true,
            modernLyricNeonStyle = prefs[Keys.MODERN_LYRIC_NEON_STYLE]?.let {
                runCatching { ModernLyricNeonStyle.valueOf(it) }.getOrNull()
            } ?: ModernLyricNeonStyle.SMOOTH,
            modernLyricIntensity = (prefs[Keys.MODERN_LYRIC_INTENSITY] ?: 1.0f).coerceIn(0.2f, 1.5f),
            modernLyricSpeed = (prefs[Keys.MODERN_LYRIC_SPEED] ?: 1.0f).coerceIn(0.5f, 1.8f),
            modernLyricAnimationsEnabled = prefs[Keys.MODERN_LYRIC_ANIM_ENABLED] ?: true,
            modernLyricOffsetX = (prefs[Keys.MODERN_LYRIC_OFFSET_X] ?: 0f).coerceIn(-0.42f, 0.42f),
            modernLyricOffsetY = (prefs[Keys.MODERN_LYRIC_OFFSET_Y] ?: 0f).coerceIn(-0.42f, 0.42f),
            modernLyricDragEnabled = prefs[Keys.MODERN_LYRIC_DRAG_ENABLED] ?: true,
            modernLyricDoubleTapStyleEnabled = prefs[Keys.MODERN_LYRIC_DOUBLE_TAP_STYLE_ENABLED] ?: true,
            cinemaIntensity = (prefs[Keys.CINEMA_INTENSITY] ?: 1.0f).coerceIn(0.2f, 1.5f),
            cinemaSpeed = (prefs[Keys.CINEMA_SPEED] ?: 1.0f).coerceIn(0.5f, 1.8f),
            cinemaScale = (prefs[Keys.CINEMA_SCALE] ?: 1.0f).coerceIn(0.6f, 1.6f),
            cinemaSpacing = (prefs[Keys.CINEMA_SPACING] ?: 1.0f).coerceIn(0.6f, 1.6f),
            cinemaOpacity = (prefs[Keys.CINEMA_OPACITY] ?: 0.95f).coerceIn(0.35f, 1.0f),
            cinemaMatchVideoMotion = prefs[Keys.CINEMA_MATCH_VIDEO_MOTION] ?: true,
            cinemaColorMode = prefs[Keys.CINEMA_COLOR_MODE]?.let {
                runCatching { KineticLyricColorMode.valueOf(it) }.getOrNull()
            } ?: KineticLyricColorMode.ARTWORK_NEON,
            classicWordMode = prefs[Keys.CLASSIC_WORD_MODE]?.let {
                runCatching { ModernLyricWordMode.valueOf(it) }.getOrNull()
            } ?: ModernLyricWordMode.LINE_BY_LINE,
            wordZoomLevel = prefs[Keys.WORD_ZOOM_LEVEL]?.let {
                runCatching { WordZoomLevel.valueOf(it) }.getOrNull()
            } ?: WordZoomLevel.ZOOM_2X,
            wordGapScale = (prefs[Keys.WORD_GAP_SCALE] ?: 1.0f).coerceIn(0.5f, 2.5f),
            lyricFontSize = prefs[Keys.LYRIC_FONT_SIZE]?.let {
                runCatching { LyricFontSize.valueOf(it) }.getOrNull()
            } ?: LyricFontSize.NORMAL,
            lyricFontFamily = prefs[Keys.LYRIC_FONT_FAMILY]?.let {
                runCatching { LyricFontFamily.valueOf(it) }.getOrNull()
            } ?: LyricFontFamily.DEFAULT,
            lyricTransitionEffect = prefs[Keys.LYRIC_TRANSITION_EFFECT]?.let { saved ->
                if (saved == "FADE") LyricTransitionEffect.SCROLL_UP
                else runCatching { LyricTransitionEffect.valueOf(saved) }.getOrNull()
            } ?: LyricTransitionEffect.FLOW,
            bigLyricAnimation = prefs[Keys.BIG_LYRIC_ANIMATION]?.let { saved ->
                when (saved) {
                    "FADE" -> BigLyricAnimation.SCROLL_UP
                    "EXPLOSION" -> BigLyricAnimation.TOP_ZOOM_SCROLL
                    else -> runCatching { BigLyricAnimation.valueOf(saved) }.getOrNull()
                }
            } ?: BigLyricAnimation.SCROLL_UP,
            bigLyricColor = prefs[Keys.BIG_LYRIC_COLOR]?.let {
                runCatching { BigLyricColorOption.valueOf(it) }.getOrNull()
            } ?: BigLyricColorOption.AUTO,
            bigLyricTransparencyPercent = (prefs[Keys.BIG_LYRIC_TRANSPARENCY_PERCENT] ?: 20).coerceIn(0, 85),
            lyricVisualEffect = prefs[Keys.LYRIC_VISUAL_EFFECT]?.let {
                runCatching { LyricVisualEffect.valueOf(it) }.getOrNull()
            } ?: LyricVisualEffect.NONE,
            lyricCharPreZoomEnabled = prefs[Keys.LYRIC_CHAR_PRE_ZOOM_ENABLED] ?: true,
            bigLyricOffsetX = (prefs[Keys.BIG_LYRIC_OFFSET_X] ?: 0f).coerceIn(-0.42f, 0.42f),
            bigLyricOffsetY = (prefs[Keys.BIG_LYRIC_OFFSET_Y] ?: 0f).coerceIn(-0.42f, 0.42f),
            themeStyle = prefs[Keys.THEME_STYLE]?.let {
                runCatching { AppThemeStyle.valueOf(it) }.getOrNull()
            } ?: AppThemeStyle.DARK_STUDIO,
            customAccentHex = prefs[Keys.ACCENT_HEX] ?: 0xFF00E5FF,
            favoriteStyleIndices = favSet,
            favoritesOnlyMode = prefs[Keys.FAVORITES_ONLY] ?: false,
            selectedVideoId = prefs[Keys.SELECTED_VIDEO_ID]?.takeIf { it.isNotBlank() } ?: "bundled_storm_blue",
            userVideos = decodeUserVideoItems(prefs[Keys.USER_VIDEOS_SERIALIZED]),
            videoBrightness = (prefs[Keys.VIDEO_BRIGHTNESS] ?: 0.80f).coerceIn(0.20f, 1.00f),
            videoBassBoostEnabled = prefs[Keys.VIDEO_BASS_BOOST_ENABLED] ?: true,
            videoBassBoostIntensity = (prefs[Keys.VIDEO_BASS_BOOST_INTENSITY] ?: 0.55f).coerceIn(0f, 1f),
            reactiveBassEnabled = prefs[Keys.REACTIVE_BASS_ENABLED] ?: true,
            reactiveSnareEnabled = prefs[Keys.REACTIVE_SNARE_ENABLED] ?: true,
            reactiveHiHatEnabled = prefs[Keys.REACTIVE_HIHAT_ENABLED] ?: true,
            reactiveVocalsEnabled = prefs[Keys.REACTIVE_VOCALS_ENABLED] ?: true,
            reactiveColorMode = prefs[Keys.REACTIVE_COLOR_MODE]?.let {
                runCatching { ReactiveVisualizerColorMode.valueOf(it) }.getOrNull()
            } ?: ReactiveVisualizerColorMode.VIDEO_ORIGINAL,
            reactiveManualColorHex = prefs[Keys.REACTIVE_MANUAL_COLOR_HEX] ?: 0xFF38F2FF
        )
    }

    suspend fun updateVisualizerConfig(transform: (VisualizerConfig) -> VisualizerConfig) {
        context.dataStore.edit { prefs ->
            val current = buildConfig(prefs)
            val updated = transform(current)
            val validFps = if (updated.targetFps in ALLOWED_FPS_OPTIONS) updated.targetFps else 60
            prefs[Keys.RENDER_ENGINE_MODE] = updated.renderEngineMode.name
            prefs[Keys.STYLE_INDEX] = updated.styleIndex
            prefs[Keys.COLOR_SCHEME] = updated.colorScheme.name
            prefs[Keys.BACKGROUND_HEX] = updated.backgroundHex
            val effectiveArtVis = updated.effectiveAlbumArtVisibility
            prefs[Keys.OLED_BG] = updated.useOledBlackBg
            prefs[Keys.ALBUM_ART_BG] = effectiveArtVis > 0.005f
            prefs[Keys.ALBUM_ART_VISIBILITY] = effectiveArtVis
            prefs[Keys.INTENSITY] = updated.intensity
            prefs[Keys.SENSITIVITY] = updated.sensitivity
            prefs[Keys.DRUM_SENSITIVITY] = updated.drumSensitivity.coerceIn(0.3f, 2.5f)
            prefs[Keys.FREQ_TILT] = updated.frequencyTilt
            prefs[Keys.ANIM_SPEED] = updated.animationSpeed
            prefs[Keys.TARGET_FPS] = validFps
            prefs[Keys.GLOW_BLUR] = updated.glowBlur.coerceIn(0f, 1f)
            prefs[Keys.BRIGHTNESS] = updated.brightness
            prefs[Keys.TRANSPARENCY] = updated.transparency
            prefs[Keys.DEPTH_STRENGTH] = updated.depthStrength.coerceIn(0.0f, 2.0f)
            prefs[Keys.DEPTH_TILT_SENSITIVITY] = updated.depthTiltSensitivity.coerceIn(0.2f, 2.5f)
            prefs[Keys.DEPTH_MOVEMENT_AMOUNT] = updated.depthMovementAmount.coerceIn(0.0f, 2.0f)
            prefs[Keys.DEPTH_MOVEMENT_SPEED] = updated.depthMovementSpeed.coerceIn(0.2f, 2.5f)
            prefs[Keys.DEPTH_MATERIAL] = updated.depthMaterial.name
            prefs[Keys.DEPTH_MATERIAL_OPACITY] = updated.depthMaterialOpacity.coerceIn(0.0f, 1.0f)
            prefs[Keys.SAND_MATCH_ARTWORK_COLOR] = updated.sandMatchArtworkColor
            prefs[Keys.FIRE_ORIGIN] = updated.fireOrigin.name
            prefs[Keys.SMOKE_DENSITY] = updated.smokeDensity.coerceIn(0.0f, 1.5f)
            prefs[Keys.GAUSSIAN_SPLAT_DENSITY] = updated.gaussianSplatDensity.coerceIn(0.60f, 1.40f)
            prefs[Keys.STEREO_3D_DEPTH_ENABLED] = updated.stereo3dDepthEnabled
            prefs[Keys.PLAYER_MENU_GLASS_ENABLED] = updated.playerMenuGlassEnabled
            prefs[Keys.SAND_AMOUNT] = updated.sandPhysics.amount.coerceIn(0.1f, 1.5f)
            prefs[Keys.SAND_WEIGHT] = updated.sandPhysics.weight.coerceIn(0.2f, 2.5f)
            prefs[Keys.SAND_THICKNESS] = updated.sandPhysics.thickness.coerceIn(0.2f, 2.0f)
            prefs[Keys.SAND_REFILL_SPEED] = updated.sandPhysics.refillSpeed.coerceIn(0.0f, 2.5f)
            prefs[Keys.SAND_REFILL_AUDIO] = updated.sandPhysics.refillAudioDriver.name
            prefs[Keys.SAND_OPACITY] = updated.sandPhysics.opacity.coerceIn(0.0f, 1.0f)
            prefs[Keys.SAND_SPEED] = updated.sandSpeed.coerceIn(0.0f, 2.0f)
            prefs[Keys.SAND_BASS_PULSE_ENABLED] = updated.sandBassPulseEnabled
            prefs[Keys.SAND_BASS_PULSE_MODE] = updated.sandBassPulseMode.name
            prefs[Keys.SAND_BASS_PULSE_STRENGTH] = updated.sandBassPulseStrength.coerceIn(0.2f, 2.0f)
            prefs[Keys.FIRE_AMOUNT] = updated.firePhysics.amount.coerceIn(0.1f, 1.5f)
            prefs[Keys.FIRE_WEIGHT] = updated.firePhysics.weight.coerceIn(0.2f, 2.5f)
            prefs[Keys.FIRE_THICKNESS] = updated.firePhysics.thickness.coerceIn(0.2f, 2.0f)
            prefs[Keys.FIRE_REFILL_SPEED] = updated.firePhysics.refillSpeed.coerceIn(0.0f, 2.5f)
            prefs[Keys.FIRE_REFILL_AUDIO] = updated.firePhysics.refillAudioDriver.name
            prefs[Keys.FIRE_OPACITY] = updated.firePhysics.opacity.coerceIn(0.0f, 1.0f)
            prefs[Keys.SMOKE_AMOUNT] = updated.smokePhysics.amount.coerceIn(0.1f, 1.5f)
            prefs[Keys.SMOKE_WEIGHT] = updated.smokePhysics.weight.coerceIn(0.2f, 2.5f)
            prefs[Keys.SMOKE_THICKNESS] = updated.smokePhysics.thickness.coerceIn(0.2f, 2.0f)
            prefs[Keys.SMOKE_REFILL_SPEED] = updated.smokePhysics.refillSpeed.coerceIn(0.0f, 2.5f)
            prefs[Keys.SMOKE_REFILL_AUDIO] = updated.smokePhysics.refillAudioDriver.name
            prefs[Keys.SMOKE_OPACITY] = updated.smokePhysics.opacity.coerceIn(0.0f, 1.0f)
            prefs[Keys.SHOW_TRACK] = updated.showTrackOverlay
            prefs[Keys.SHOW_LYRICS] = updated.showLyricsOverlay
            prefs[Keys.SHOW_CLOCK] = updated.showClockOverlay
            prefs[Keys.LYRIC_ENGINE_STYLE] = updated.lyricEngineStyle.name
            prefs[Keys.MODERN_LYRIC_ANIM_STYLE] = updated.modernLyricAnimationStyle.name
            prefs[Keys.MODERN_LYRIC_WORD_MODE] = updated.modernLyricWordMode.name
            prefs[Keys.MODERN_LYRIC_WORD_ZOOM_ENABLED] = updated.modernLyricWordZoomEnabled
            prefs[Keys.MODERN_LYRIC_NEON_STYLE] = updated.modernLyricNeonStyle.name
            prefs[Keys.MODERN_LYRIC_INTENSITY] = updated.modernLyricIntensity.coerceIn(0.2f, 1.5f)
            prefs[Keys.MODERN_LYRIC_SPEED] = updated.modernLyricSpeed.coerceIn(0.5f, 1.8f)
            prefs[Keys.MODERN_LYRIC_ANIM_ENABLED] = updated.modernLyricAnimationsEnabled
            prefs[Keys.MODERN_LYRIC_OFFSET_X] = updated.modernLyricOffsetX.coerceIn(-0.42f, 0.42f)
            prefs[Keys.MODERN_LYRIC_OFFSET_Y] = updated.modernLyricOffsetY.coerceIn(-0.42f, 0.42f)
            prefs[Keys.MODERN_LYRIC_DRAG_ENABLED] = updated.modernLyricDragEnabled
            prefs[Keys.MODERN_LYRIC_DOUBLE_TAP_STYLE_ENABLED] = updated.modernLyricDoubleTapStyleEnabled
            prefs[Keys.CINEMA_INTENSITY] = updated.cinemaIntensity.coerceIn(0.2f, 1.5f)
            prefs[Keys.CINEMA_SPEED] = updated.cinemaSpeed.coerceIn(0.5f, 1.8f)
            prefs[Keys.CINEMA_SCALE] = updated.cinemaScale.coerceIn(0.6f, 1.6f)
            prefs[Keys.CINEMA_SPACING] = updated.cinemaSpacing.coerceIn(0.6f, 1.6f)
            prefs[Keys.CINEMA_OPACITY] = updated.cinemaOpacity.coerceIn(0.35f, 1.0f)
            prefs[Keys.CINEMA_MATCH_VIDEO_MOTION] = updated.cinemaMatchVideoMotion
            prefs[Keys.CINEMA_COLOR_MODE] = updated.cinemaColorMode.name
            prefs[Keys.CLASSIC_WORD_MODE] = updated.classicWordMode.name
            prefs[Keys.WORD_ZOOM_LEVEL] = updated.wordZoomLevel.name
            prefs[Keys.WORD_GAP_SCALE] = updated.wordGapScale.coerceIn(0.5f, 2.5f)
            prefs[Keys.LYRIC_FONT_SIZE] = updated.lyricFontSize.name
            prefs[Keys.LYRIC_FONT_FAMILY] = updated.lyricFontFamily.name
            prefs[Keys.LYRIC_TRANSITION_EFFECT] = updated.lyricTransitionEffect.name
            prefs[Keys.BIG_LYRIC_ANIMATION] = updated.bigLyricAnimation.name
            prefs[Keys.BIG_LYRIC_COLOR] = updated.bigLyricColor.name
            prefs[Keys.BIG_LYRIC_TRANSPARENCY_PERCENT] = updated.bigLyricTransparencyPercent.coerceIn(0, 85)
            prefs[Keys.LYRIC_VISUAL_EFFECT] = updated.lyricVisualEffect.name
            prefs[Keys.LYRIC_CHAR_PRE_ZOOM_ENABLED] = updated.lyricCharPreZoomEnabled
            prefs[Keys.BIG_LYRIC_OFFSET_X] = updated.bigLyricOffsetX.coerceIn(-0.42f, 0.42f)
            prefs[Keys.BIG_LYRIC_OFFSET_Y] = updated.bigLyricOffsetY.coerceIn(-0.42f, 0.42f)
            prefs[Keys.THEME_STYLE] = updated.themeStyle.name
            prefs[Keys.ACCENT_HEX] = updated.customAccentHex
            prefs[Keys.FAVORITE_STYLES] = updated.favoriteStyleIndices.map { it.toString() }.toSet()
            prefs[Keys.FAVORITES_ONLY] = updated.favoritesOnlyMode
            prefs[Keys.SELECTED_VIDEO_ID] = updated.selectedVideoId
            prefs[Keys.USER_VIDEOS_SERIALIZED] = encodeUserVideoItems(updated.userVideos)
            prefs[Keys.VIDEO_BRIGHTNESS] = updated.videoBrightness.coerceIn(0.20f, 1.00f)
            prefs[Keys.VIDEO_BASS_BOOST_ENABLED] = updated.videoBassBoostEnabled
            prefs[Keys.VIDEO_BASS_BOOST_INTENSITY] = updated.videoBassBoostIntensity.coerceIn(0f, 1f)
            prefs[Keys.REACTIVE_BASS_ENABLED] = updated.reactiveBassEnabled
            prefs[Keys.REACTIVE_SNARE_ENABLED] = updated.reactiveSnareEnabled
            prefs[Keys.REACTIVE_HIHAT_ENABLED] = updated.reactiveHiHatEnabled
            prefs[Keys.REACTIVE_VOCALS_ENABLED] = updated.reactiveVocalsEnabled
            prefs[Keys.REACTIVE_COLOR_MODE] = updated.reactiveColorMode.name
            prefs[Keys.REACTIVE_MANUAL_COLOR_HEX] = updated.reactiveManualColorHex
        }
    }

    suspend fun setAudioInputSource(source: AudioInputSource) {
        context.dataStore.edit { it[Keys.AUDIO_INPUT_SOURCE] = source.name }
    }

    suspend fun setAutoLyrics(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_LYRICS_FETCH] = enabled }
    }

    suspend fun markFirstRunPermissionsPrompted() {
        context.dataStore.edit { it[Keys.FIRST_RUN_PERMISSIONS_PROMPTED] = true }
    }
}
