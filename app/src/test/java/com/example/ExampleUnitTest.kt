package com.example

import android.media.session.PlaybackState
import com.example.audio.FftProcessor
import com.example.data.remote.LrcParser
import com.example.model.ALLOWED_FPS_OPTIONS
import com.example.model.AudioAnalysisFrame
import com.example.model.AudioInputSource
import com.example.model.BUNDLED_VISUALIZER_VIDEOS
import com.example.model.BigLyricAnimation
import com.example.model.BigLyricColorOption
import com.example.model.KineticLyricColorMode
import com.example.model.LyricDoubleTapAdvance
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontFamily
import com.example.model.LyricFontSize
import com.example.model.LyricLine
import com.example.model.LyricWord
import com.example.model.LyricTransitionEffect
import com.example.model.LyricVisualEffect
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.PlaybackStatus
import com.example.model.VisualizerCategory
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.model.VisualizerVideoItem
import com.example.model.WordZoomLevel
import com.example.model.decodeUserVideoItems
import com.example.model.encodeUserVideoItems
import com.example.service.MediaSessionBridge
import com.example.model.CinemaKineticPreset
import com.example.model.DepthMaterial
import com.example.model.FireOrigin
import com.example.model.VideoMotionFrame
import com.example.ui.lyrics.FOUR_WORD_GROUP_SIZE
import com.example.ui.lyrics.buildFourWordGroups
import com.example.ui.lyrics.buildTimedWordsForLine
import com.example.ui.lyrics.computeAverageWordDurationMs
import com.example.ui.lyrics.computeCharPreZoomWeights
import com.example.ui.lyrics.computeCinemaLineTransform
import com.example.ui.lyrics.computeFittedFourWordFontSp
import com.example.ui.lyrics.computeFittedMultiLineTextFontSp
import com.example.ui.lyrics.computeFittedMultiLineWordFontSp
import com.example.ui.lyrics.computeFittedSingleLineFontSp
import com.example.ui.lyrics.computeFourWordFocusState
import com.example.ui.lyrics.computeFourWordFocusWeightsForGroup
import com.example.ui.lyrics.computeFourWordGapSpFactor
import com.example.ui.lyrics.computeFourWordGroupScalesAndGaps
import com.example.ui.lyrics.computeFourWordPastWeightsForGroup
import com.example.ui.lyrics.computeSlidingFourWordWindowBounds
import com.example.ui.lyrics.computeSlowRandomRgbColors
import com.example.ui.lyrics.computeWrappedLyricsTargetScrollY
import com.example.ui.lyrics.computeWrappedWordGridPlan
import com.example.ui.lyrics.findActiveWordIndex
import com.example.model.MaterialPhysicsConfig
import com.example.model.RefillAudioDriver
import com.example.model.RenderEngineMode
import com.example.model.SandBassPulseMode
import com.example.ui.lyrics.Lyric3dTiltMath
import com.example.ui.lyrics.containsRtlScript
import com.example.ui.lyrics.easeInOutCubic
import com.example.ui.lyrics.resolveBigLyricColors
import com.example.ui.lyrics.resolveKineticArtworkNeonColors
import com.example.ui.lyrics.selectCinemaPresetForLine
import com.example.ui.theme.toComposeFontFamily
import com.example.ui.visualizer.DepthAdaptiveQuality
import com.example.ui.visualizer.DepthFieldProcessor
import com.example.ui.visualizer.DepthHeightField
import com.example.ui.visualizer.DepthTiltController
import com.example.ui.visualizer.FireSmokeParams
import com.example.ui.visualizer.FireSparkSystem
import com.example.ui.visualizer.FixedTimestepStepper
import com.example.ui.visualizer.FluidSolverMode
import com.example.ui.visualizer.GaussianSplatGenerator
import com.example.ui.visualizer.GlCapabilities
import com.example.ui.visualizer.GlEngineRouting
import com.example.ui.visualizer.GravityCalibrationMath
import com.example.ui.visualizer.GravityCalibrator
import com.example.ui.visualizer.SandPbdSimulation
import com.example.ui.visualizer.SandPhysicsParams
import com.example.ui.visualizer.StableFluidSolver2D
import com.example.model.ReactiveVisualizerColorMode
import com.example.ui.visualizer.StagePreviewArbitrator
import com.example.ui.visualizer.StereoMeterBallistics
import com.example.ui.visualizer.StereoTiltMath
import com.example.ui.visualizer.computeAudioModulatedRefillSpeed
import com.example.ui.visualizer.computeReactiveStemLevels
import com.example.ui.visualizer.computeVideoBrightnessAndFlash
import com.example.ui.visualizer.computeVideoFillTransform
import com.example.ui.visualizer.computeVideoMotionEstimate
import com.example.ui.visualizer.resolveEffectiveVisualizerPalette
import com.example.ui.visualizer.smoothAudioFrame
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

class ExampleUnitTest {

    @Test
    fun visualizerCollectionHas23UniqueStylesAndFavoritesFilteringWorks() {
        val styles = VisualizerStyle.entries
        assertEquals(23, styles.size)
        assertEquals(23, styles.map { it.index }.distinct().size)
        assertEquals(VisualizerStyle.STEREO_LED_VERTICAL, styles[11])
        assertEquals(VisualizerStyle.STEREO_LED_HORIZONTAL, styles[12])
        assertEquals(VisualizerStyle.VFD_STEREO_VU, styles[13])
        assertEquals(VisualizerStyle.GOLD_WATTS_VU, styles[14])
        assertEquals(VisualizerStyle.VIDEO_BACKGROUND, styles[15])
        assertEquals(VisualizerStyle.DEPTH_STAGE, styles[16])
        assertEquals(VisualizerStyle.GAUSSIAN_3D_SPLAT, styles[17])
        assertEquals(VisualizerStyle.STEREO_NEON_DOTS, styles[18])
        assertEquals(VisualizerStyle.STEREO_VFD_TAPE, styles[19])
        assertEquals(VisualizerStyle.STEREO_CONSOLE_GREEN, styles[20])
        assertEquals(VisualizerStyle.RADIAL_FUME, styles[21])
        assertEquals(VisualizerStyle.SAPPHIRE_WISP, styles[22])
        assertEquals(VisualizerCategory.VIDEO, VisualizerStyle.VIDEO_BACKGROUND.category)
        assertEquals(VisualizerCategory.DEPTH, VisualizerStyle.DEPTH_STAGE.category)
        assertEquals(VisualizerCategory.RETRO, VisualizerStyle.STEREO_NEON_DOTS.category)
        assertEquals(VisualizerCategory.RETRO, VisualizerStyle.STEREO_VFD_TAPE.category)
        assertEquals(VisualizerCategory.RETRO, VisualizerStyle.STEREO_CONSOLE_GREEN.category)
        assertEquals(VisualizerCategory.PSYCHEDELIC, VisualizerStyle.RADIAL_FUME.category)
        assertEquals(VisualizerCategory.RADIAL, VisualizerStyle.SAPPHIRE_WISP.category)
        assertTrue(VisualizerStyle.RADIAL_FUME.isReactiveStemStyle)
        assertTrue(VisualizerStyle.SAPPHIRE_WISP.isReactiveStemStyle)
        assertTrue(VisualizerStyle.STEREO_NEON_DOTS.isStereoMeter)
        assertTrue(VisualizerStyle.STEREO_VFD_TAPE.isStereoMeter)
        assertTrue(VisualizerStyle.STEREO_CONSOLE_GREEN.isStereoMeter)
        assertTrue(VisualizerStyle.STEREO_NEON_DOTS.supportsAlbumArtBackdrop)
        assertTrue(VisualizerStyle.STEREO_VFD_TAPE.supportsAlbumArtBackdrop)
        assertTrue(VisualizerStyle.STEREO_CONSOLE_GREEN.supportsAlbumArtBackdrop)
        assertTrue(VisualizerStyle.VIDEO_BACKGROUND.isVideoBackground)
        assertTrue(VisualizerStyle.DEPTH_STAGE.isDepthStage)
        assertTrue(VisualizerStyle.GAUSSIAN_3D_SPLAT.isGaussianSplat)

        val removedNames = setOf(
            "STORM_VIOLET_ROSE",
            "STORM_CYBER_BLUE",
            "STORM_EMERALD_VOLT",
            "STORM_MAGMA_PLASMA",
            "NEBULA_SMOKE",
            "ANALOG_STEREO_VU",
            "RADIAL_SUNBURST",
            "TERRAIN_GRID",
            "EMBER_VORTEX",
            "LAVA_AURORA",
            "SOLAR_HALO",
            "ORBITAL_GYRO",
            "CIRCULAR_SPECTRUM",
            "DUAL_RING",
            "KALEIDOSCOPE",
            "HEX_MATRIX"
        )
        assertTrue(styles.none { it.name in removedNames })

        val cfgAll = VisualizerConfig(favoriteStyleIndices = setOf(2, 5, 14, 16), favoritesOnlyMode = false)
        assertEquals(23, cfgAll.displayableStyles().size)

        val cfgFavOnly = cfgAll.copy(favoritesOnlyMode = true)
        assertEquals(listOf(2, 5, 14, 16), cfgFavOnly.displayableStyles().map { it.index })

        val cfgEmptyFavFallback = VisualizerConfig(favoriteStyleIndices = emptySet(), favoritesOnlyMode = true)
        assertEquals(23, cfgEmptyFavFallback.displayableStyles().size)
    }

    @Test
    fun videoBackgroundTransformAutoRotatesMismatchingOrientationsAndFillsScreen() {
        // 16:9 landscape video in portrait screen -> rotates 90 degrees
        val landscapeInPortrait = computeVideoFillTransform(
            viewWidth = 1080f,
            viewHeight = 2400f,
            videoWidth = 1920f,
            videoHeight = 1080f
        )
        assertEquals(90f, landscapeInPortrait.rotationDegrees, 0.01f)
        assertTrue(landscapeInPortrait.scaleX > 0f && landscapeInPortrait.scaleY > 0f)

        // 9:16 portrait video in landscape screen -> rotates 90 degrees
        val portraitInLandscape = computeVideoFillTransform(
            viewWidth = 2400f,
            viewHeight = 1080f,
            videoWidth = 1080f,
            videoHeight = 1920f
        )
        assertEquals(90f, portraitInLandscape.rotationDegrees, 0.01f)
        assertTrue(portraitInLandscape.scaleX > 0f && portraitInLandscape.scaleY > 0f)

        // Same orientation -> no rotation
        val sameLandscape = computeVideoFillTransform(
            viewWidth = 2400f,
            viewHeight = 1080f,
            videoWidth = 1920f,
            videoHeight = 1080f
        )
        assertEquals(0f, sameLandscape.rotationDegrees, 0.01f)
    }

    @Test
    fun bundledAndUserVideoItemsSerializeAndResolveProperly() {
        assertEquals(4, BUNDLED_VISUALIZER_VIDEOS.size)
        assertTrue(BUNDLED_VISUALIZER_VIDEOS.any { it.id == "bundled_radial_fume" && it.title == "Radial Fume" })
        assertTrue(BUNDLED_VISUALIZER_VIDEOS.any { it.id == "bundled_sapphire_wisp" && it.title == "Sapphire Wisp" })
        val userItems = listOf(
            VisualizerVideoItem(
                id = "user_1",
                title = "My Neon Loop",
                isBundled = false,
                filePath = "/data/user/0/com.example/files/visualizer_videos/loop.mp4",
                durationMs = 12_500L
            )
        )
        val decoded = decodeUserVideoItems(encodeUserVideoItems(userItems))
        assertEquals(userItems, decoded)

        val cfg = VisualizerConfig(userVideos = decoded, selectedVideoId = "user_1")
        assertEquals(5, cfg.allAvailableVideos().size)
        assertEquals("My Neon Loop", cfg.activeVideo().title)

        val fallbackCfg = cfg.copy(selectedVideoId = "missing_id")
        assertEquals(BUNDLED_VISUALIZER_VIDEOS.first().id, fallbackCfg.activeVideo().id)
    }

    @Test
    fun fpsOptionsAndColorSchemesAreValid() {
        assertEquals(listOf(30, 60, 90), ALLOWED_FPS_OPTIONS)
        assertEquals(60, VisualizerConfig().targetFps)
        assertEquals(VisualizerColorScheme.ALBUM_ART, VisualizerConfig().colorScheme)
        assertEquals(0.19f, VisualizerConfig().glowBlur, 0.001f)
        assertEquals(0.80f, VisualizerConfig().brightness, 0.001f)
        assertTrue(VisualizerColorScheme.entries.size >= 2)
    }

    @Test
    fun mediaSessionPlaybackStatesMapAccurately() {
        assertEquals(PlaybackStatus.PLAYING, MediaSessionBridge.mapPlaybackState(PlaybackState.STATE_PLAYING))
        assertEquals(PlaybackStatus.PLAYING, MediaSessionBridge.mapPlaybackState(PlaybackState.STATE_FAST_FORWARDING))
        assertEquals(PlaybackStatus.PLAYING, MediaSessionBridge.mapPlaybackState(PlaybackState.STATE_REWINDING))
        assertEquals(PlaybackStatus.PAUSED, MediaSessionBridge.mapPlaybackState(PlaybackState.STATE_PAUSED))
        assertEquals(PlaybackStatus.PAUSED, MediaSessionBridge.mapPlaybackState(PlaybackState.STATE_BUFFERING))
        assertEquals(PlaybackStatus.STOPPED, MediaSessionBridge.mapPlaybackState(PlaybackState.STATE_STOPPED))
        assertEquals(PlaybackStatus.STOPPED, MediaSessionBridge.mapPlaybackState(PlaybackState.STATE_NONE))
        assertEquals(PlaybackStatus.IDLE, MediaSessionBridge.mapPlaybackState(null))
    }

    @Test
    fun defaultInputSourceIsExternalPlayerSessionAndNoSampleSourceExists() {
        assertEquals(AudioInputSource.EXTERNAL_SESSION, AudioInputSource.entries.first())
        assertTrue(AudioInputSource.entries.none { it.name.contains("BUILTIN") })
    }

    @Test
    fun lrcParserExtractsSyncedLinesInOrderAndComputesEndTimes() {
        val sampleLrc = """
            [00:12.50]First line here
            [00:05.20]Intro line
            [00:16.00]
            [01:02.00]Chorus begins
        """.trimIndent()
        val parsed = LrcParser.parse(sampleLrc, null, 180)
        assertEquals(3, parsed.size)
        assertEquals(5_200L, parsed[0].timeMs)
        assertEquals("Intro line", parsed[0].text)
        assertEquals(12_500L, parsed[1].timeMs)
        // Explicit blank timestamp [00:16.00] marks the end of "First line here"
        assertEquals(16_000L, parsed[1].endTimeMs)
        assertEquals(62_000L, parsed[2].timeMs)
        assertTrue((parsed[2].endTimeMs ?: 0L) > 62_000L)
    }

    @Test
    fun fftProcessorDetectsAudioEnergy() {
        val fft = FftProcessor(1024, 44100)
        val pcm = ShortArray(1024) { i ->
            (sin(2.0 * PI * 440.0 * i / 44100.0) * 16000.0).toInt().toShort()
        }
        val frame = fft.processPcm16(pcm, pcm.size)
        assertTrue(frame.rms > 0.1f)
        assertTrue(frame.spectrum.any { it > 0.1f })
    }

    @Test
    fun stereoInterleavedPcmComputesExactLeftAndRightChannelDb() {
        val fft = FftProcessor(1024, 44100)
        // Left channel: full-scale 1 kHz sine (~0 dBFS); Right channel: silent (-60 dBFS)
        val pcmLeftOnly = ShortArray(1024 * 2) { idx ->
            val frameIdx = idx / 2
            val ch = idx % 2
            if (ch == 0) {
                (sin(2.0 * PI * 1000.0 * frameIdx / 44100.0) * 32767.0).toInt().toShort()
            } else {
                0
            }
        }
        val leftFrame = fft.processInterleavedPcm16(pcmLeftOnly, pcmLeftOnly.size, channels = 2)
        assertTrue(leftFrame.isTrueStereo)
        assertTrue("Expected leftDb ~ 0 dB, got ${leftFrame.leftDb}", leftFrame.leftDb >= -0.5f)
        assertEquals(-60f, leftFrame.rightDb, 0.01f)
        assertTrue(leftFrame.leftLevel >= 0.98f)
        assertEquals(0f, leftFrame.rightLevel, 0.001f)

        // Left channel: silent (-60 dBFS); Right channel: half amplitude (-6.02 dBFS)
        val pcmRightHalf = ShortArray(1024 * 2) { idx ->
            val ch = idx % 2
            if (ch == 1 && idx / 2 == 100) 16384 else 0
        }
        val rightFrame = fft.processInterleavedPcm16(pcmRightHalf, pcmRightHalf.size, channels = 2)
        assertTrue(rightFrame.isTrueStereo)
        assertEquals(-60f, rightFrame.leftDb, 0.01f)
        assertTrue("Expected rightDb ~ -6.02 dB, got ${rightFrame.rightDb}", rightFrame.rightDb in -6.2f..-5.9f)
        assertEquals(0f, rightFrame.leftLevel, 0.001f)
        assertTrue("Expected rightLevel ~ 0.875, got ${rightFrame.rightLevel}", rightFrame.rightLevel in 0.86f..0.89f)
    }

    @Test
    fun monoVisualizerBytesHonestyFlagsNonStereoAndMatchesLeftRightDb() {
        val fft = FftProcessor(1024, 44100)
        val fftBytes = ByteArray(128) { 10 }
        // Place peak at index 13 (not a multiple of 8) to verify full-buffer peak scan
        val waveBytes = ByteArray(1024) { idx -> if (idx == 13) 192.toByte() else 128.toByte() }
        val monoFrame = fft.processFftBytes(fftBytes, waveBytes)
        assertEquals(false, monoFrame.isTrueStereo)
        assertEquals(monoFrame.leftDb, monoFrame.rightDb, 0.001f)
        assertEquals(monoFrame.leftLevel, monoFrame.rightLevel, 0.001f)
        assertTrue("Expected ~ -6.02 dB from sample 13, got ${monoFrame.leftDb}", monoFrame.leftDb in -6.5f..-5.8f)

        val measuredFrame = fft.processFftBytes(
            fftBytes,
            waveBytes,
            measuredPeakDb = -12.4f,
            measuredRmsDb = -19.8f
        )
        assertEquals(-12.4f, measuredFrame.leftDb, 0.01f)
        assertEquals(-12.4f, measuredFrame.rightDb, 0.01f)
        assertEquals(-19.8f, measuredFrame.leftRmsDb, 0.01f)
        assertEquals(-19.8f, measuredFrame.rightRmsDb, 0.01f)
    }

    @Test
    fun peakVsRmsDistinguishesInstantaneousSpikesFromAverageSignalEnergy() {
        val fft = FftProcessor(1024, 44100)
        // Left: full-scale sine wave (Peak ~ 0 dB, RMS ~ -3.01 dB)
        // Right: single transient impulse at half scale (Peak ~ -6.02 dB, RMS much lower ~ -36 dB)
        val pcmStereo = ShortArray(1024 * 2) { idx ->
            val frameIdx = idx / 2
            val ch = idx % 2
            if (ch == 0) {
                (sin(2.0 * PI * 1000.0 * frameIdx / 44100.0) * 32767.0).toInt().toShort()
            } else {
                if (frameIdx == 100) 16384 else 0
            }
        }
        val frame = fft.processInterleavedPcm16(pcmStereo, pcmStereo.size, channels = 2)
        assertTrue(frame.isTrueStereo)
        // Left channel sine: Peak ~ 0 dB, RMS ~ -3.01 dB
        assertTrue("Expected left Peak ~ 0 dB, got ${frame.leftDb}", frame.leftDb >= -0.5f)
        assertTrue("Expected left RMS ~ -3.01 dB, got ${frame.leftRmsDb}", frame.leftRmsDb in -3.5f..-2.6f)
        assertTrue(frame.leftRmsDb < frame.leftDb)

        // Right channel impulse: Peak ~ -6.02 dB, RMS < -30 dB
        assertTrue("Expected right Peak ~ -6.02 dB, got ${frame.rightDb}", frame.rightDb in -6.2f..-5.9f)
        assertTrue("Expected right RMS < -30 dB for single impulse, got ${frame.rightRmsDb}", frame.rightRmsDb < -30f)
        assertTrue(frame.rightRmsLevel < frame.rightLevel)

        // Mono visualizer byte fallback: transient spike yields higher Peak than RMS
        val fftBytes = ByteArray(128) { 10 }
        val transientWave = ByteArray(1024) { idx -> if (idx == 13) 192.toByte() else 128.toByte() }
        val monoTransient = fft.processFftBytes(fftBytes, transientWave)
        assertTrue("Expected mono Peak ~ -6.02 dB, got ${monoTransient.peakDb}", monoTransient.peakDb in -6.5f..-5.8f)
        assertTrue("Expected mono RMS < -30 dB, got ${monoTransient.rmsDb}", monoTransient.rmsDb < -30f)
        assertTrue(monoTransient.leftRmsLevel < monoTransient.leftLevel)
    }

    @Test
    fun lyricFontSizesEffectsAndRtlDetectionWorkCorrectly() {
        assertEquals(LyricFontSize.BIG, LyricFontSize.NORMAL.next())
        assertEquals(LyricFontSize.VERY_BIG, LyricFontSize.BIG.next())
        assertEquals(LyricFontSize.NORMAL, LyricFontSize.VERY_BIG.next())

        assertEquals(LyricTransitionEffect.FLOW, VisualizerConfig().lyricTransitionEffect)

        assertEquals(LyricTransitionEffect.SCROLL_UP, LyricTransitionEffect.NORMAL.next())
        assertEquals(LyricTransitionEffect.SLIDE_RTL, LyricTransitionEffect.SCROLL_UP.next())
        assertEquals(LyricTransitionEffect.FLOW, LyricTransitionEffect.SLIDE_RTL.next())
        assertEquals(LyricTransitionEffect.NORMAL, LyricTransitionEffect.FLOW.next())

        // Farsi & Arabic detection
        assertTrue(containsRtlScript("سلام دنیا"))
        assertTrue(containsRtlScript("پژمان و گلبانگ"))
        assertTrue(containsRtlScript("مرحبا بالعالم"))
        assertFalse(containsRtlScript("Hello world 123"))
    }

    @Test
    fun bigVisualizerLyricsDefaultsAndAutoContrastWork() {
        val cfg = VisualizerConfig()
        assertEquals(BigLyricAnimation.SCROLL_UP, cfg.bigLyricAnimation)
        assertEquals(BigLyricColorOption.AUTO, cfg.bigLyricColor)
        assertEquals(20, cfg.bigLyricTransparencyPercent)

        // Verify all 6 big lyric animations cycle cleanly
        assertEquals(6, BigLyricAnimation.entries.size)
        assertEquals(BigLyricAnimation.TOP_ZOOM_SCROLL, BigLyricAnimation.SCROLL_UP.next())
        assertEquals(BigLyricAnimation.FLY_IN_OUT, BigLyricAnimation.TOP_ZOOM_SCROLL.next())
        assertEquals(BigLyricAnimation.ROTATE, BigLyricAnimation.FLY_IN_OUT.next())
        assertEquals(BigLyricAnimation.DISTORTION, BigLyricAnimation.ROTATE.next())
        assertEquals(BigLyricAnimation.BOUNCE, BigLyricAnimation.DISTORTION.next())
        assertEquals(BigLyricAnimation.SCROLL_UP, BigLyricAnimation.BOUNCE.next())

        // Auto color picks high-luminance ink on dark background
        val onDark = resolveBigLyricColors(
            config = cfg.copy(useOledBlackBg = true),
            albumBitmap = null,
            albumPrimary = Color(0xFF102030),
            albumSecondary = null
        )
        assertTrue(onDark.textColor.luminance() > 0.5f)

        // Auto color picks dark obsidian ink on bright golden meter background
        val onGoldMeter = resolveBigLyricColors(
            config = cfg.copy(styleIndex = VisualizerStyle.GOLD_WATTS_VU.index),
            albumBitmap = null,
            albumPrimary = Color(0xFFFFD54F),
            albumSecondary = null
        )
        assertTrue(onGoldMeter.textColor.luminance() < 0.25f)
    }

    @Test
    fun lyricFontFamiliesIncludeRobotoModernAntiquaOutfitAndPixel() {
        assertEquals(
            listOf(
                LyricFontFamily.DEFAULT,
                LyricFontFamily.ROBOTO,
                LyricFontFamily.MODERN_ANTIQUA,
                LyricFontFamily.OUTFIT,
                LyricFontFamily.PIXEL
            ),
            LyricFontFamily.entries
        )
        assertEquals(LyricFontFamily.DEFAULT, VisualizerConfig().lyricFontFamily)
        assertEquals(FontFamily.SansSerif, LyricFontFamily.DEFAULT.toComposeFontFamily())
        assertEquals(LyricFontFamily.ROBOTO, LyricFontFamily.DEFAULT.next())
        assertEquals(LyricFontFamily.MODERN_ANTIQUA, LyricFontFamily.ROBOTO.next())
        assertEquals(LyricFontFamily.OUTFIT, LyricFontFamily.MODERN_ANTIQUA.next())
        assertEquals(LyricFontFamily.PIXEL, LyricFontFamily.OUTFIT.next())
        assertEquals(LyricFontFamily.DEFAULT, LyricFontFamily.PIXEL.next())
    }

    @Test
    fun lyricVisualEffectsAndDragPositionDefaultsWorkCorrectly() {
        assertEquals(
            listOf(
                LyricVisualEffect.NONE,
                LyricVisualEffect.FIRE,
                LyricVisualEffect.WATER_DROP,
                LyricVisualEffect.FROZEN,
                LyricVisualEffect.SMOKE,
                LyricVisualEffect.MIST
            ),
            LyricVisualEffect.entries
        )
        assertEquals(LyricVisualEffect.FIRE, LyricVisualEffect.NONE.next())
        assertEquals(LyricVisualEffect.WATER_DROP, LyricVisualEffect.FIRE.next())
        assertEquals(LyricVisualEffect.FROZEN, LyricVisualEffect.WATER_DROP.next())
        assertEquals(LyricVisualEffect.SMOKE, LyricVisualEffect.FROZEN.next())
        assertEquals(LyricVisualEffect.MIST, LyricVisualEffect.SMOKE.next())
        assertEquals(LyricVisualEffect.NONE, LyricVisualEffect.MIST.next())

        val cfg = VisualizerConfig()
        assertEquals(LyricVisualEffect.NONE, cfg.lyricVisualEffect)
        assertEquals(0f, cfg.bigLyricOffsetX, 0.0001f)
        assertEquals(0f, cfg.bigLyricOffsetY, 0.0001f)
    }

    @Test
    fun smoothAudioFrameInterpolatesFluidlyWithinBounds() {
        val current = AudioAnalysisFrame(
            spectrum = FloatArray(64) { 0f },
            waveform = FloatArray(128) { 0f },
            bass = 0f,
            mid = 0f,
            treble = 0f,
            rms = 0f,
            beatIntensity = 0f,
            leftLevel = 0.8f,
            rightLevel = 0.8f,
            leftDb = -2f,
            rightDb = -2f
        )
        val target = AudioAnalysisFrame(
            spectrum = FloatArray(64) { 1f },
            waveform = FloatArray(128) { idx -> if (idx % 2 == 0) 0.9f else -0.9f },
            bass = 1f,
            mid = 0.7f,
            treble = 0.5f,
            rms = 0.8f,
            beatIntensity = 1f,
            leftLevel = 0f,
            rightLevel = 0f,
            leftDb = -60f,
            rightDb = -60f
        )

        val smoothed = smoothAudioFrame(current, target, dtSec = 1f / 60f)
        assertTrue(smoothed.spectrum.all { !it.isNaN() && it in 0.05f..0.95f })
        assertTrue(smoothed.waveform.all { !it.isNaN() && it in -1f..1f })
        assertTrue(smoothed.bass in 0.05f..0.95f)
        assertTrue(smoothed.mid in 0.05f..0.7f)
        assertTrue(smoothed.treble in 0.05f..0.5f)
        assertTrue(smoothed.rms in 0.05f..0.8f)
        assertTrue(smoothed.beatIntensity in 0.05f..0.95f)
        // Stereo levels pass through unsmoothed for instant volume-change response
        assertEquals(0f, smoothed.leftLevel, 0.0001f)
        assertEquals(0f, smoothed.rightLevel, 0.0001f)
        assertEquals(-60f, smoothed.leftDb, 0.0001f)
    }

    @Test
    fun modernKineticEngineIsDefaultAndCyclesStylesAndModesCleanly() {
        val cfg = VisualizerConfig()
        assertEquals(LyricEngineStyle.MODERN, cfg.lyricEngineStyle)
        assertEquals(ModernLyricAnimationStyle.CINEMATIC, cfg.modernLyricAnimationStyle)
        assertEquals(ModernLyricWordMode.WORD_BY_WORD, cfg.modernLyricWordMode)
        assertEquals(ModernLyricWordMode.LINE_BY_LINE, cfg.classicWordMode)
        assertTrue(cfg.modernLyricWordZoomEnabled)
        assertEquals(ModernLyricNeonStyle.SMOOTH, cfg.modernLyricNeonStyle)
        assertEquals(1.0f, cfg.modernLyricIntensity, 0.001f)
        assertEquals(1.0f, cfg.modernLyricSpeed, 0.001f)
        assertTrue(cfg.modernLyricAnimationsEnabled)
        assertTrue(cfg.modernLyricDragEnabled)
        assertTrue(cfg.modernLyricDoubleTapStyleEnabled)
        assertEquals(0f, cfg.modernLyricOffsetX, 0.0001f)
        assertEquals(0f, cfg.modernLyricOffsetY, 0.0001f)

        assertEquals(ModernLyricNeonStyle.FLICKER, ModernLyricNeonStyle.SMOOTH.next())
        assertEquals(ModernLyricNeonStyle.SMOOTH, ModernLyricNeonStyle.FLICKER.next())

        assertEquals(
            listOf(
                ModernLyricAnimationStyle.CINEMATIC,
                ModernLyricAnimationStyle.FLOW,
                ModernLyricAnimationStyle.PIXELATE,
                ModernLyricAnimationStyle.MINIMAL
            ),
            ModernLyricAnimationStyle.entries
        )
        assertEquals(ModernLyricAnimationStyle.FLOW, ModernLyricAnimationStyle.CINEMATIC.next())
        assertEquals(ModernLyricAnimationStyle.PIXELATE, ModernLyricAnimationStyle.FLOW.next())
        assertEquals(ModernLyricAnimationStyle.MINIMAL, ModernLyricAnimationStyle.PIXELATE.next())
        assertEquals(ModernLyricAnimationStyle.CINEMATIC, ModernLyricAnimationStyle.MINIMAL.next())

        assertEquals(ModernLyricWordMode.LINE_BY_LINE, ModernLyricWordMode.WORD_BY_WORD.next())
        assertEquals(ModernLyricWordMode.WORD_BY_WORD, ModernLyricWordMode.LINE_BY_LINE.next())
    }

    @Test
    fun doubleTapLyricAdvancesAllClassicThenAllModernThenSingleKineticThenWraps() {
        var cfg = VisualizerConfig(
            lyricEngineStyle = LyricEngineStyle.CLASSIC,
            bigLyricAnimation = BigLyricAnimation.SCROLL_UP,
            modernLyricAnimationStyle = ModernLyricAnimationStyle.PIXELATE
        )
        fun step(): LyricDoubleTapAdvance {
            val adv = cfg.advanceLyricModeOrStyleOnDoubleTap()
            cfg = cfg.copy(
                lyricEngineStyle = adv.engineStyle,
                bigLyricAnimation = adv.bigLyricAnimation,
                modernLyricAnimationStyle = adv.modernLyricAnimationStyle
            )
            return adv
        }

        // Classic: 5 advances through remaining Classic animations, then 6th moves to Modern CINEMATIC
        val expectedClassicAnims = listOf(
            BigLyricAnimation.TOP_ZOOM_SCROLL,
            BigLyricAnimation.FLY_IN_OUT,
            BigLyricAnimation.ROTATE,
            BigLyricAnimation.DISTORTION,
            BigLyricAnimation.BOUNCE
        )
        expectedClassicAnims.forEach { expected ->
            val adv = step()
            assertEquals(LyricEngineStyle.CLASSIC, adv.engineStyle)
            assertEquals(expected, adv.bigLyricAnimation)
        }

        val intoModern = step()
        assertEquals(LyricEngineStyle.MODERN, intoModern.engineStyle)
        assertEquals(ModernLyricAnimationStyle.CINEMATIC, intoModern.modernLyricAnimationStyle)

        // Modern: 3 advances through remaining Modern styles, then 4th moves to Kinetic
        val expectedModernStyles = listOf(
            ModernLyricAnimationStyle.FLOW,
            ModernLyricAnimationStyle.PIXELATE,
            ModernLyricAnimationStyle.MINIMAL
        )
        expectedModernStyles.forEach { expected ->
            val adv = step()
            assertEquals(LyricEngineStyle.MODERN, adv.engineStyle)
            assertEquals(expected, adv.modernLyricAnimationStyle)
        }

        val intoKinetic = step()
        assertEquals(LyricEngineStyle.KINETIC, intoKinetic.engineStyle)

        // Kinetic: acts as a single style -> 1 double tap wraps back to Classic SCROLL_UP
        val backToClassic = step()
        assertEquals(LyricEngineStyle.CLASSIC, backToClassic.engineStyle)
        assertEquals(BigLyricAnimation.SCROLL_UP, backToClassic.bigLyricAnimation)
    }

    @Test
    fun enhancedLrcWordTimestampsAndBuildTimedWordsWorkWithoutFakeTimingForPlainLyrics() {
        val elrc = """
            [00:10.00]<00:10.00>Feel <00:10.45>the <00:10.90>THUNDER! <00:11.60>inside
            [00:14.00]Standard line without inline tags
        """.trimIndent()
        val parsed = LrcParser.parse(elrc, null, 180)
        assertEquals(2, parsed.size)

        val elrcLine = parsed[0]
        assertEquals("Feel the THUNDER! inside", elrcLine.text)
        assertEquals(4, elrcLine.words.size)
        assertEquals(10_000L, elrcLine.words[0].timeMs)
        assertEquals(10_450L, elrcLine.words[1].timeMs)
        assertFalse(elrcLine.words[1].isEmphasized)
        assertEquals(10_900L, elrcLine.words[2].timeMs)
        assertEquals("THUNDER!", elrcLine.words[2].text)
        assertTrue(elrcLine.words[2].isEmphasized)

        // Exact ELRC words returned directly
        assertEquals(elrcLine.words, buildTimedWordsForLine(elrcLine, isSynced = true))

        // Synced line without ELRC tags derives ordered slots inside [timeMs, endTimeMs]
        val derived = buildTimedWordsForLine(parsed[1], isSynced = true)
        assertEquals(5, derived.size)
        assertTrue(derived.first().timeMs >= parsed[1].timeMs)
        for (i in 1 until derived.size) {
            assertTrue(derived[i].timeMs >= derived[i - 1].timeMs)
        }

        // Plain unsynced lyrics must never fabricate word-by-word timing
        val plainLine = LyricLine(timeMs = 0L, text = "Plain unsynced line", endTimeMs = null)
        assertTrue(buildTimedWordsForLine(plainLine, isSynced = false).isEmpty())
    }

    @Test
    fun fourWordGroupingEaseInOutOverlapAndSingleLineFitWorkCorrectly() {
        val tenWordLine = LyricLine(
            timeMs = 1000L,
            text = "Dancing through neon lights tonight feel every beat come alive",
            endTimeMs = 11_000L
        )
        val timedWords = buildTimedWordsForLine(tenWordLine, isSynced = true)
        assertEquals(10, timedWords.size)

        val groups = buildFourWordGroups(timedWords)
        assertEquals(3, groups.size)
        assertEquals(4, FOUR_WORD_GROUP_SIZE)
        assertEquals(0..3, groups[0].startWordIndex..groups[0].endWordIndexInclusive)
        assertEquals(4..7, groups[1].startWordIndex..groups[1].endWordIndexInclusive)
        assertEquals(8..9, groups[2].startWordIndex..groups[2].endWordIndexInclusive)
        assertEquals(2, groups[2].wordCount)

        assertTrue(buildFourWordGroups(emptyList()).isEmpty())
        assertTrue(buildTimedWordsForLine(tenWordLine, isSynced = false).isEmpty())

        // easeInOutCubic symmetry & endpoints
        assertEquals(0f, easeInOutCubic(0f), 0.0001f)
        assertEquals(0.5f, easeInOutCubic(0.5f), 0.0001f)
        assertEquals(1f, easeInOutCubic(1f), 0.0001f)
        assertEquals(1f, easeInOutCubic(0.27f) + easeInOutCubic(0.73f), 0.0001f)

        // Uniform 1000ms words to verify symmetric overlapping zoom-out/zoom-in around boundary
        val evenWords = List(6) { idx ->
            LyricWord(
                timeMs = 1000L + idx * 1000L,
                endTimeMs = 2000L + idx * 1000L,
                text = "W$idx",
                isEmphasized = false
            )
        }
        val evenGroups = buildFourWordGroups(evenWords)
        assertEquals(2, evenGroups.size)

        // At exact boundary 2000ms between W0 and W1: both equal 0.5f (smooth overlapping crossfade)
        val atBoundary01 = computeFourWordFocusWeightsForGroup(evenWords, evenGroups[0], nowMs = 2000L, speed = 1.0f)
        assertEquals(0.5f, atBoundary01[0], 0.01f)
        assertEquals(0.5f, atBoundary01[1], 0.01f)
        assertEquals(1.0f, atBoundary01[0] + atBoundary01[1], 0.01f)
        assertEquals(0f, atBoundary01[2], 0.001f)
        assertEquals(0f, atBoundary01[3], 0.001f)

        // Slightly before boundary (1920ms): W0 easing out, W1 easing in, sum == 1
        val preBoundary01 = computeFourWordFocusWeightsForGroup(evenWords, evenGroups[0], nowMs = 1920L, speed = 1.0f)
        assertTrue(preBoundary01[0] in 0.52f..0.99f)
        assertTrue(preBoundary01[1] in 0.01f..0.48f)
        assertEquals(1.0f, preBoundary01[0] + preBoundary01[1], 0.01f)

        // After 4th word (at W4 start 5000ms), focus advances from group 0 to group 1
        val duringGroup0 = computeFourWordFocusState(evenWords, evenGroups, nowMs = 4500L, speed = 1.0f)
        assertEquals(3, duringGroup0.activeWordIndex)
        assertEquals(0, duringGroup0.activeGroupIndex)

        val enterGroup1 = computeFourWordFocusState(evenWords, evenGroups, nowMs = 5000L, speed = 1.0f)
        assertEquals(4, enterGroup1.activeWordIndex)
        assertEquals(1, enterGroup1.activeGroupIndex)

        // Line-by-line pre-run single-line font fit still decreases cleanly without increasing above targetBaseSp
        val longAndShort = listOf("Hi", "This is a much longer lyric line that needs scaling down cleanly")
        val fittedSmallScreen = computeFittedSingleLineFontSp(
            allTexts = longAndShort,
            maxWidthPx = 420f,
            maxHeightPx = 120f,
            targetBaseSp = 32f,
            zoomHeadroom = 1.18f
        ) { txt, sp -> (txt.length * sp * 0.58f) to (sp * 1.25f) }
        assertTrue("Expected fitted size < 32f, got $fittedSmallScreen", fittedSmallScreen < 32f)
        val longestWidthWithZoom = (longAndShort[1].length * fittedSmallScreen * 0.58f) * 1.18f
        assertTrue("Expected widest line + zoom ($longestWidthWithZoom) <= 420f", longestWidthWithZoom <= 422f)

        val fittedHugeScreen = computeFittedSingleLineFontSp(
            allTexts = listOf("Short line"),
            maxWidthPx = 2000f,
            maxHeightPx = 500f,
            targetBaseSp = 26f,
            zoomHeadroom = 1.18f
        ) { txt, sp -> (txt.length * sp * 0.58f) to (sp * 1.25f) }
        assertEquals(26f, fittedHugeScreen, 0.01f)
    }

    @Test
    fun cinemaKineticEnginePresetsAndTimestampTransformsWorkDeterministically() {
        val cfg = VisualizerConfig()
        assertEquals(listOf(LyricEngineStyle.MODERN, LyricEngineStyle.CLASSIC, LyricEngineStyle.KINETIC), LyricEngineStyle.entries)
        assertEquals("Kinetic", LyricEngineStyle.KINETIC.label)
        assertEquals(1.0f, cfg.cinemaIntensity, 0.001f)
        assertEquals(1.0f, cfg.cinemaSpeed, 0.001f)
        assertEquals(1.0f, cfg.cinemaScale, 0.001f)
        assertEquals(1.0f, cfg.cinemaSpacing, 0.001f)
        assertEquals(0.95f, cfg.cinemaOpacity, 0.001f)
        assertTrue(cfg.cinemaMatchVideoMotion)
        assertEquals(KineticLyricColorMode.ARTWORK_NEON, cfg.cinemaColorMode)
        assertEquals(
            listOf(KineticLyricColorMode.ARTWORK_NEON, KineticLyricColorMode.WHITE, KineticLyricColorMode.SLOW_RGB),
            KineticLyricColorMode.entries
        )

        val darkBlue = Color(0xFF1E3A5F)
        val (neonPrimary, neonSecondary) = resolveKineticArtworkNeonColors(
            albumPrimary = darkBlue,
            albumSecondary = Color(0xFF702840)
        )
        assertTrue(
            "Expected boosted bright neon primary",
            maxOf(neonPrimary.red, neonPrimary.green, neonPrimary.blue) >= 0.94f &&
                neonPrimary.luminance() > darkBlue.luminance() * 3f
        )
        assertTrue("Expected distinct secondary neon color", neonPrimary != neonSecondary)

        val (rgbT0, _) = computeSlowRandomRgbColors(1.00f)
        val (rgbT05, _) = computeSlowRandomRgbColors(1.05f)
        val (rgbLater, _) = computeSlowRandomRgbColors(5.20f)
        assertTrue(
            "Slow RGB should drift smoothly frame-to-frame",
            kotlin.math.abs(rgbT0.red - rgbT05.red) < 0.08f &&
                kotlin.math.abs(rgbT0.green - rgbT05.green) < 0.08f &&
                kotlin.math.abs(rgbT0.blue - rgbT05.blue) < 0.08f
        )
        assertTrue("Slow RGB should reach a new color after a full period", rgbT0 != rgbLater)

        // Variety engine never repeats adjacent presets and covers all 6 presets
        val sequence = (0 until 24).map { selectCinemaPresetForLine(it) }
        assertEquals(CinemaKineticPreset.entries.toSet(), sequence.toSet())
        for (i in 1 until sequence.size) {
            assertTrue("Adjacent presets at ${i - 1} and $i should differ", sequence[i] != sequence[i - 1])
        }

        // Before line cue -> opacity 0; Midpoint -> visible & deterministic
        val preCue = computeCinemaLineTransform(
            nowMs = 900L,
            lineStartMs = 1000L,
            lineEndMs = 5000L,
            lineIndex = 0,
            preset = CinemaKineticPreset.OVERSIZED_CROP_ZOOM,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1920f,
            intensity = 1.0f,
            speed = 1.0f,
            baseScale = 1.0f,
            spacing = 1.0f,
            baseOpacity = 0.9f,
            beatIntensity = 0.5f,
            bassIntensity = 0.4f
        )
        assertEquals(0f, preCue.opacity, 0.001f)
        assertTrue(preCue.isOversizedCrop)

        val midA = computeCinemaLineTransform(
            nowMs = 3000L,
            lineStartMs = 1000L,
            lineEndMs = 5000L,
            lineIndex = 1,
            preset = CinemaKineticPreset.CROSS_SLIDE_SPLIT,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1920f,
            intensity = 1.0f,
            speed = 1.0f,
            baseScale = 1.2f,
            spacing = 1.1f,
            baseOpacity = 0.9f,
            beatIntensity = 0.8f,
            bassIntensity = 0.6f
        )
        assertTrue(midA.opacity > 0.7f)

        val withVideoTrack = computeCinemaLineTransform(
            nowMs = 3000L,
            lineStartMs = 1000L,
            lineEndMs = 5000L,
            lineIndex = 1,
            preset = CinemaKineticPreset.CROSS_SLIDE_SPLIT,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1920f,
            intensity = 1.0f,
            speed = 1.0f,
            baseScale = 1.2f,
            spacing = 1.1f,
            baseOpacity = 0.9f,
            beatIntensity = 0.8f,
            bassIntensity = 0.6f,
            videoMotion = VideoMotionFrame(dx = 0.6f, dy = -0.3f, zoom = 0.4f, energy = 0.7f, isTracking = true)
        )
        assertTrue(withVideoTrack.translationX > midA.translationX)
        assertTrue(withVideoTrack.translationY < midA.translationY)
        assertTrue(withVideoTrack.scale > midA.scale)
    }

    @Test
    fun videoMotionEstimatorDetectsStaticPanAnd90DegreeRotation() {
        val w = 24
        val h = 16
        val staticFrame = FloatArray(w * h) { idx ->
            val x = idx % w
            sin(x * 0.45).toFloat() * 0.5f + 0.5f
        }
        val staticEst = computeVideoMotionEstimate(staticFrame, staticFrame.copyOf(), w, h, rotationDegrees = 0f)
        assertTrue(staticEst.isTracking)
        assertEquals(0f, staticEst.dx, 0.001f)
        assertEquals(0f, staticEst.dy, 0.001f)
        assertEquals(0f, staticEst.energy, 0.001f)

        // Shift smooth textured wave pattern +0.8 px in +X -> optical flow detects horizontal pan
        val shiftedFrame = FloatArray(w * h) { idx ->
            val x = (idx % w) - 0.8
            sin(x * 0.45).toFloat() * 0.5f + 0.5f
        }
        val panEst = computeVideoMotionEstimate(staticFrame, shiftedFrame, w, h, rotationDegrees = 0f)
        assertTrue("Expected positive dx for +X texture shift, got ${panEst.dx}", panEst.dx > 0.05f)
        assertTrue(panEst.energy > 0f)

        // When TextureView rotates 90 deg CW, raw +X texture motion maps to screen +Y (dy)
        val rotatedEst = computeVideoMotionEstimate(staticFrame, shiftedFrame, w, h, rotationDegrees = 90f)
        assertTrue("Expected positive screen dy when rotated 90 deg, got ${rotatedEst.dy}", rotatedEst.dy > 0.05f)
    }

    @Test
    fun fourWordZoomLevelsFitPortraitAndLandscapeWithoutOverlapOrClipping() {
        val cfg = VisualizerConfig()
        assertEquals(WordZoomLevel.ZOOM_2X, cfg.wordZoomLevel)
        assertEquals(1.0f, cfg.wordGapScale, 0.001f)
        assertEquals(WordZoomLevel.ZOOM_3X, WordZoomLevel.ZOOM_2X.next())
        assertEquals(WordZoomLevel.ZOOM_4X, WordZoomLevel.ZOOM_3X.next())
        assertEquals(WordZoomLevel.ZOOM_2X, WordZoomLevel.ZOOM_4X.next())

        // Exact 2x / 3x / 4x relative scale separation between active word and resting words
        assertEquals(2.0f, WordZoomLevel.ZOOM_2X.activeScale / WordZoomLevel.ZOOM_2X.inactiveScale, 0.01f)
        assertEquals(3.0f, WordZoomLevel.ZOOM_3X.activeScale / WordZoomLevel.ZOOM_3X.inactiveScale, 0.01f)
        assertEquals(4.0f, WordZoomLevel.ZOOM_4X.activeScale / WordZoomLevel.ZOOM_4X.inactiveScale, 0.01f)

        // Gap multiplier interpolates smoothly with focus and wordGapScale
        val activeAdjGap = computeFourWordGapSpFactor(pairPeakFocus = 1.0f, wordZoomEnabled = true, zoomLevel = WordZoomLevel.ZOOM_3X, wordGapScale = 1.5f)
        val farGap = computeFourWordGapSpFactor(pairPeakFocus = 0.0f, wordZoomEnabled = true, zoomLevel = WordZoomLevel.ZOOM_3X, wordGapScale = 1.5f)
        assertTrue(activeAdjGap > farGap)

        // Narrow portrait screen at 4x zoom + wide word gap forces non-focused words to zoom out so group never clips
        val groupWordsPx = floatArrayOf(110f, 125f, 130f, 118f)
        val narrowWidthPx = 420f
        val planPortrait = computeFourWordGroupScalesAndGaps(
            wordWidthsPx = groupWordsPx,
            maxWordHeightPx = 36f,
            focusWeights = floatArrayOf(0f, 0f, 1f, 0f),
            maxWidthPx = narrowWidthPx,
            maxHeightPx = 240f,
            fontSp = 28f,
            density = 1f,
            wordZoomEnabled = true,
            wordZoomLevel = WordZoomLevel.ZOOM_4X,
            wordGapScale = 2.0f
        )
        assertEquals(4, planPortrait.scales.size)
        assertEquals(3, planPortrait.gapsPx.size)

        var totalPortraitW = 0f
        for (i in groupWordsPx.indices) {
            totalPortraitW += groupWordsPx[i] * planPortrait.scales[i]
            if (i > 0) {
                assertTrue("Expected positive non-overlapping gap", planPortrait.gapsPx[i - 1] > 0f)
                totalPortraitW += planPortrait.gapsPx[i - 1]
            }
        }
        assertTrue(
            "Expected portrait fitted width ($totalPortraitW) <= safe budget (${narrowWidthPx * 0.95f})",
            totalPortraitW <= narrowWidthPx * 0.95f + 0.5f
        )
        assertTrue(planPortrait.scales[2] > planPortrait.scales[0])
        assertTrue(planPortrait.scales[0] < WordZoomLevel.ZOOM_4X.inactiveScale)

        // Mid-crossfade (word 1 easing out & word 2 easing in at 0.5/0.5) on short landscape screen fits height AND width
        val compactHeightPx = 64f
        val planLandscape = computeFourWordGroupScalesAndGaps(
            wordWidthsPx = groupWordsPx,
            maxWordHeightPx = 40f,
            focusWeights = floatArrayOf(0f, 0.5f, 0.5f, 0f),
            maxWidthPx = 760f,
            maxHeightPx = compactHeightPx,
            fontSp = 30f,
            density = 1f,
            wordZoomEnabled = true,
            wordZoomLevel = WordZoomLevel.ZOOM_4X,
            wordGapScale = 2.5f
        )
        var totalLandscapeW = 0f
        for (i in groupWordsPx.indices) {
            assertTrue(
                "Word $i scaled height (${40f * planLandscape.scales[i]}) must fit compact landscape ($compactHeightPx)",
                40f * planLandscape.scales[i] <= compactHeightPx * 0.95f + 0.5f
            )
            totalLandscapeW += groupWordsPx[i] * planLandscape.scales[i]
            if (i > 0) totalLandscapeW += planLandscape.gapsPx[i - 1]
        }
        assertTrue(totalLandscapeW <= 760f * 0.95f + 0.5f)

        // 4-word font fitter scales down to fit 4-word chunks in tight boxes and detects RTL text cleanly
        val fittedFourSp = computeFittedFourWordFontSp(
            allTexts = listOf("Dancing through neon lights tonight together forever"),
            maxWidthPx = 360f,
            maxHeightPx = 110f,
            targetBaseSp = 34f,
            wordZoomEnabled = true,
            wordZoomLevel = WordZoomLevel.ZOOM_3X,
            wordGapScale = 1.4f,
            density = 1f
        ) { word, sp -> (word.length * sp * 0.58f) to (sp * 1.2f) }
        assertTrue("Expected fitted 4-word sp < 34f on narrow viewport, got $fittedFourSp", fittedFourSp < 34f)
        assertTrue(containsRtlScript("شعر عربي جميل"))
        assertFalse(containsRtlScript("Four word lyrics"))
    }

    @Test
    fun drumDetectionSeparatesKickSnareAndHatWithCooldownsAndUnsmoothedPassThrough() {
        val fft = FftProcessor(fftSize = 1024, sampleRate = 44100)
        val silence = ShortArray(1024)

        // Silence never triggers any drum hit
        val silentFrame1 = fft.processInterleavedPcm16(silence, silence.size, channels = 1, nowMs = 1000L)
        val silentFrame2 = fft.processInterleavedPcm16(silence, silence.size, channels = 1, nowMs = 1030L)
        assertEquals(0, silentFrame1.kickCount)
        assertEquals(0, silentFrame2.snareCount)
        assertEquals(0, silentFrame2.hatCount)
        assertEquals(0f, silentFrame2.kick, 0.001f)

        // Kick onset (70 Hz in 35-130 Hz) triggers kick without false-triggering snare
        val kickPcm = ShortArray(1024) { i ->
            (sin(2.0 * PI * 70.0 * i / 44100.0) * 28000.0).toInt().toShort()
        }
        val kickHit = fft.processInterleavedPcm16(kickPcm, kickPcm.size, channels = 1, nowMs = 1200L)
        assertEquals(1, kickHit.kickCount)
        assertEquals(1f, kickHit.kick, 0.001f)
        assertEquals(0, kickHit.snareCount)

        // Cooldown prevents re-trigger within 180ms; silence after decays kick envelope by elapsed ms
        val kickDecayed = fft.processInterleavedPcm16(silence, silence.size, channels = 1, nowMs = 1260L)
        assertEquals(1, kickDecayed.kickCount)
        assertTrue("Expected kick envelope to decay below 1.0, got ${kickDecayed.kick}", kickDecayed.kick in 0.1f..0.9f)

        // Snare onset requires BOTH 180-400 Hz AND 1200-4000 Hz together (260 Hz + 2400 Hz)
        val snarePcm = ShortArray(1024) { i ->
            val low = sin(2.0 * PI * 260.0 * i / 44100.0) * 16000.0
            val high = sin(2.0 * PI * 2400.0 * i / 44100.0) * 16000.0
            (low + high).toInt().toShort()
        }
        fft.processInterleavedPcm16(silence, silence.size, channels = 1, nowMs = 1400L)
        val snareHit = fft.processInterleavedPcm16(snarePcm, snarePcm.size, channels = 1, nowMs = 1500L)
        assertEquals(1, snareHit.snareCount)
        assertEquals(1f, snareHit.snare, 0.001f)

        // Hi-hat onset (10.5 kHz in 8000-15000 Hz)
        val hatPcm = ShortArray(1024) { i ->
            (sin(2.0 * PI * 10500.0 * i / 44100.0) * 24000.0).toInt().toShort()
        }
        fft.processInterleavedPcm16(silence, silence.size, channels = 1, nowMs = 1600L)
        val hatHit = fft.processInterleavedPcm16(hatPcm, hatPcm.size, channels = 1, nowMs = 1650L)
        assertEquals(1, hatHit.hatCount)
        assertEquals(1f, hatHit.hat, 0.001f)

        // Separate processFftBytes path preserves independent history & calculates Hz/bin from real capture size
        val captureSize = 1024
        val sampleRateHz = 44100f
        val binHz = sampleRateHz / captureSize.toFloat() // ~43.066 Hz/bin
        val silentFft = ByteArray(captureSize)
        val waveActive = ByteArray(captureSize) { idx -> if (idx % 2 == 0) 200.toByte() else 56.toByte() }
        fft.processFftBytes(silentFft, ByteArray(captureSize) { 128.toByte() }, sampleRateHz = sampleRateHz, fftCaptureSize = captureSize, nowMs = 2000L)

        // Inject bin around 86 Hz (kick bin ~2)
        val kickBin = (86f / binHz).toInt()
        val kickFft = ByteArray(captureSize).apply {
            this[kickBin * 2] = 90.toByte()
        }
        val fftKickFrame = fft.processFftBytes(kickFft, waveActive, sampleRateHz = sampleRateHz, fftCaptureSize = captureSize, nowMs = 2250L)
        assertEquals(1, fftKickFrame.kickCount)
        assertEquals(1f, fftKickFrame.kick, 0.001f)

        // Inject high hat bin around 10,000 Hz
        val hatBin = (10000f / binHz).toInt()
        val hatFft = ByteArray(captureSize).apply {
            this[hatBin * 2] = 90.toByte()
        }
        val fftHatFrame = fft.processFftBytes(hatFft, waveActive, sampleRateHz = sampleRateHz, fftCaptureSize = captureSize, nowMs = 2350L)
        assertEquals(1, fftHatFrame.hatCount)
        assertEquals(1f, fftHatFrame.hat, 0.001f)

        // smoothAudioFrame must pass drum envelopes & counts through unsmoothed
        val smoothed = smoothAudioFrame(
            current = AudioAnalysisFrame(kick = 0f, snare = 0f, hat = 0f, kickCount = 0, snareCount = 0, hatCount = 0),
            target = AudioAnalysisFrame(kick = 0.92f, snare = 0.77f, hat = 0.64f, kickCount = 4, snareCount = 3, hatCount = 7),
            dtSec = 1f / 60f
        )
        assertEquals(0.92f, smoothed.kick, 0.0001f)
        assertEquals(0.77f, smoothed.snare, 0.0001f)
        assertEquals(0.64f, smoothed.hat, 0.0001f)
        assertEquals(4, smoothed.kickCount)
        assertEquals(3, smoothed.snareCount)
        assertEquals(7, smoothed.hatCount)
    }

    @Test
    fun depthMeshMaterialsSparksTiltAndAdaptivePerformanceScalingWorkCorrectly() {
        val cfg = VisualizerConfig()
        assertEquals(0.20f, cfg.depthStrength, 0.001f)
        assertEquals(1.0f, cfg.depthMovementAmount, 0.001f)
        assertEquals(1.0f, cfg.depthMovementSpeed, 0.001f)
        assertEquals(DepthMaterial.SAND, cfg.depthMaterial)
        assertEquals(0.78f, cfg.depthMaterialOpacity, 0.001f)
        assertEquals(0.78f, cfg.sandPhysics.opacity, 0.001f)
        assertTrue(cfg.sandMatchArtworkColor)
        assertEquals(FireOrigin.SIDES_AND_TOP, cfg.fireOrigin)
        assertEquals(0.55f, cfg.firePhysics.amount, 0.001f)
        assertEquals(0.45f, cfg.firePhysics.opacity, 0.001f)
        assertEquals(0.85f, cfg.smokePhysics.amount, 0.001f)
        assertEquals(0.80f, cfg.smokePhysics.opacity, 0.001f)
        assertEquals(0.85f, cfg.smokeDensity, 0.001f)
        assertEquals(1.0f, cfg.drumSensitivity, 0.001f)

        assertEquals(4, DepthMaterial.entries.size)
        assertEquals(DepthMaterial.FIRE, DepthMaterial.SAND.next())
        assertEquals(DepthMaterial.SMOKE, DepthMaterial.FIRE.next())
        assertEquals(DepthMaterial.NONE, DepthMaterial.SMOKE.next())
        assertEquals(DepthMaterial.SAND, DepthMaterial.NONE.next())

        // Sharp bottom textured image mesh: 128x128 indexed grid with normalized UVs & overscan margin
        val fallbackGrad = DepthFieldProcessor.generateFallbackGradientData(
            texSize = DepthFieldProcessor.IMAGE_MESH_SIDE,
            primaryRgb = floatArrayOf(0f, 0.9f, 1f),
            secondaryRgb = floatArrayOf(0.5f, 0.25f, 1f)
        )
        val geom = DepthFieldProcessor.buildImageGeometry(
            luma = fallbackGrad.luma,
            gridSide = DepthFieldProcessor.IMAGE_MESH_SIDE
        )
        assertEquals(128, geom.side)
        assertEquals(128 * 128, geom.vertexCount)
        assertEquals(127 * 127 * 6, geom.indexCount)
        assertEquals(DepthFieldProcessor.IMAGE_FLOATS_PER_VERTEX, geom.floatsPerVertex)
        assertTrue(geom.vertices[2] in 0f..1f) // u
        assertTrue(geom.vertices[3] in 0f..1f) // v

        // Plane scale matches tan(22 deg) * camDist * max(1, aspect) * 1.0 (can be < 1.0 in portrait)
        val portraitScale = DepthFieldProcessor.computeSafePlaneScale(0f, 0f, 0.56f, camDist = 2.05f)
        val squareScale = DepthFieldProcessor.computeSafePlaneScale(1f, 1f, 1.0f, camDist = 2.05f)
        val landscapeScale = DepthFieldProcessor.computeSafePlaneScale(2f, 2f, 1.8f, camDist = 2.05f)
        assertEquals(portraitScale, squareScale, 0.001f)
        assertTrue("Portrait planeScale ($portraitScale) should be < 1.0", portraitScale in 0.80f..0.86f)
        assertTrue("Landscape planeScale ($landscapeScale) should exceed portrait", landscapeScale > portraitScale)

        // Independent top-layer Sand (19,600 grains in 4 strata)
        val sandMesh = DepthFieldProcessor.buildSandGrainMesh()
        assertEquals(19_600, sandMesh.grainCount)
        assertEquals(DepthFieldProcessor.SAND_FLOATS_PER_VERTEX, sandMesh.floatsPerGrain)

        // Blurred luma (radius 2) + center bias (0.20) + 2%/98% stretch gives full 0..1 range & center > corner
        val side = 32
        val luma = FloatArray(side * side) { idx ->
            val x = idx % side
            val y = idx / side
            if (x in 12..20 && y in 12..20) 1f else 0.1f
        }
        val depthMap = DepthFieldProcessor.estimateDepthFromLumaWithCenterBias(luma, side, blurRadius = 2)
        val centerDepth = depthMap[(side / 2) * side + (side / 2)]
        val cornerDepth = depthMap[0]
        assertTrue("Expected stretched cornerDepth ~0, got $cornerDepth", cornerDepth <= 0.05f)
        assertTrue("Expected stretched centerDepth ~1, got $centerDepth", centerDepth >= 0.95f)

        // Sand collision detail + cavity map turns dark creases into pockets with high cavity
        val creaseLuma = FloatArray(side * side) { idx ->
            val x = idx % side
            val y = idx / side
            if (x in 14..17 && y in 14..17) 0.05f else 0.85f
        }
        val flatImageDepth = FloatArray(side * side) { 0.5f }
        val (sandCreaseHeight, sandCreaseCavity) = DepthFieldProcessor.buildSandCollisionAndCavityMaps(
            luma = creaseLuma,
            imageDepth = flatImageDepth,
            side = side
        )
        val creaseIdx = 15 * side + 15
        val outerIdx = 2 * side + 2
        assertTrue("Dark crease should lower sandHeight (${sandCreaseHeight[creaseIdx]} < ${sandCreaseHeight[outerIdx]})",
            sandCreaseHeight[creaseIdx] < sandCreaseHeight[outerIdx] - 0.15f)
        assertTrue("Dark crease should produce high cavity (${sandCreaseCavity[creaseIdx]})",
            sandCreaseCavity[creaseIdx] > 0.35f)
        assertEquals(0f, sandCreaseCavity[outerIdx], 0.05f)

        // DepthTiltController: automatic left-right motion activates ONLY after 5s of standing still
        DepthTiltController.resetDragTilt()
        DepthTiltController.resetSimulation(initialStillSeconds = 0f)
        repeat(60) { // ~2.4 seconds still -> still below 5s threshold
            DepthTiltController.stepFrame(
                sensorX = 0f,
                sensorY = 0f,
                dtSec = 0.04f,
                movementAmount = 1.0f,
                movementSpeed = 1.0f
            )
        }
        assertTrue("Expected autoMotionBlend ~0 before 5s, got ${DepthTiltController.autoMotionBlend}", DepthTiltController.autoMotionBlend < 0.05f)

        repeat(100) { // push past 5.0 seconds still -> auto parallax kicks in
            DepthTiltController.stepFrame(
                sensorX = 0f,
                sensorY = 0f,
                dtSec = 0.05f,
                movementAmount = 1.0f,
                movementSpeed = 1.0f
            )
        }
        assertTrue("Expected stillSeconds >= 5s, got ${DepthTiltController.stillSeconds}", DepthTiltController.stillSeconds >= 5.0f)
        assertTrue("Expected autoMotionBlend > 0.7 after 5s still, got ${DepthTiltController.autoMotionBlend}", DepthTiltController.autoMotionBlend > 0.7f)

        // Phone sensor movement immediately resets stillness timer & clamps camera yaw/pitch to +-0.25 rad
        DepthTiltController.stepFrame(sensorX = 0.12f, sensorY = 0.05f, dtSec = 0.016f, movementAmount = 1.0f, movementSpeed = 1.0f)
        assertEquals(0f, DepthTiltController.stillSeconds, 0.001f)
        assertEquals(0.12f, DepthTiltController.userTiltX, 0.001f)
        assertEquals(0.05f, DepthTiltController.userTiltY, 0.001f)
        val (clampedYaw, clampedPitch) = DepthTiltController.stepFrame(sensorX = 0.55f, sensorY = -0.45f, dtSec = 0.016f, movementAmount = 1.0f, movementSpeed = 1.0f)
        assertEquals(0.25f, clampedYaw, 0.001f)
        assertEquals(-0.25f, clampedPitch, 0.001f)

        val beforeSandNonce = DepthTiltController.resetSandNonce
        DepthTiltController.requestResetSand()
        assertEquals(beforeSandNonce + 1, DepthTiltController.resetSandNonce)

        // Two-finger pinch zoom clamps smoothly to [0.55, 2.60] and resets cleanly to 1.0
        DepthTiltController.resetZoom()
        assertEquals(1.0f, DepthTiltController.userZoom, 0.001f)
        DepthTiltController.addZoomScale(1.8f)
        assertEquals(1.8f, DepthTiltController.userZoom, 0.001f)
        DepthTiltController.addZoomScale(5.0f)
        assertEquals(2.60f, DepthTiltController.userZoom, 0.001f)
        DepthTiltController.addZoomScale(0.1f)
        assertEquals(0.55f, DepthTiltController.userZoom, 0.001f)
        DepthTiltController.resetZoom()
        assertEquals(1.0f, DepthTiltController.userZoom, 0.001f)

        // Fire spark system spawns bursts and steps upward + fades
        val sparks = FireSparkSystem(maxSparks = 32)
        sparks.spawnBurst(count = 10, depthStrength = 1.0f, intensity = 1.0f)
        val activeAtStart = sparks.stepAndBuildBuffer(dtSec = 0.016f, phase = 0.1f)
        assertEquals(10, activeAtStart)
        val y0 = sparks.vertexBuffer.get(1)
        val life0 = sparks.vertexBuffer.get(3)
        sparks.stepAndBuildBuffer(dtSec = 0.25f, phase = 0.4f)
        val y1 = sparks.vertexBuffer.get(1)
        val life1 = sparks.vertexBuffer.get(3)
        assertTrue("Expected spark to rise (y1=$y1 > y0=$y0)", y1 > y0)
        assertTrue("Expected spark life to fade (life1=$life1 < life0=$life0)", life1 < life0)

        // Adaptive Quality drops particle count, fire layers, & smoke layer count on FPS drops, and recovers on smooth FPS
        val quality = DepthAdaptiveQuality()
        assertEquals(0, quality.qualityTier)
        assertEquals(19_600, quality.activeParticleCount(19_600))
        assertEquals(6, quality.activeSmokeLayers)
        assertEquals(4, quality.activeFireLayers)

        // Simulate sustained slow frames (~22 FPS on 60 FPS target)
        repeat(150) {
            quality.recordFrame(frameIntervalMs = 45f, targetFps = 60)
        }
        assertEquals(3, quality.qualityTier)
        assertEquals(4_900, quality.activeParticleCount(19_600))
        assertEquals(2, quality.activeSmokeLayers)
        assertEquals(1, quality.activeFireLayers)

        // Simulate sustained smooth 60 FPS frames -> steps back up cleanly to Tier 0
        repeat(800) {
            quality.recordFrame(frameIntervalMs = 16.5f, targetFps = 60)
        }
        assertEquals(0, quality.qualityTier)
        assertEquals(19_600, quality.activeParticleCount(19_600))
        assertEquals(6, quality.activeSmokeLayers)
        assertEquals(4, quality.activeFireLayers)
    }

    @Test
    fun commonPhysicsCalibrationRotationFixedTimestepAndAudioRefillWorkCorrectly() {
        // 1. Rotation-compensated gravity remapping (upward sensor reaction -> downward screen gravity)
        val rot0 = GravityCalibrationMath.sensorAccelerationToGravityDown(sensorX = -3.0f, sensorY = 2.0f, sensorZ = 9.0f, displayRotation = 0)
        assertEquals(3.0f, rot0.first, 0.001f)
        assertEquals(-2.0f, rot0.second, 0.001f)
        assertEquals(-9.0f, rot0.third, 0.001f)

        val rot90 = GravityCalibrationMath.sensorAccelerationToGravityDown(sensorX = -3.0f, sensorY = 2.0f, sensorZ = 9.0f, displayRotation = 1)
        assertEquals(2.0f, rot90.first, 0.001f)
        assertEquals(3.0f, rot90.second, 0.001f)
        assertEquals(-9.0f, rot90.third, 0.001f)

        val rot180 = GravityCalibrationMath.sensorAccelerationToGravityDown(sensorX = -3.0f, sensorY = 2.0f, sensorZ = 9.0f, displayRotation = 2)
        assertEquals(-3.0f, rot180.first, 0.001f)
        assertEquals(2.0f, rot180.second, 0.001f)
        assertEquals(-9.0f, rot180.third, 0.001f)

        val rot270 = GravityCalibrationMath.sensorAccelerationToGravityDown(sensorX = -3.0f, sensorY = 2.0f, sensorZ = 9.0f, displayRotation = 3)
        assertEquals(-2.0f, rot270.first, 0.001f)
        assertEquals(-3.0f, rot270.second, 0.001f)
        assertEquals(-9.0f, rot270.third, 0.001f)

        // 2. GravityCalibrator treats opening held angle (e.g. 45 deg upright in hand/mount) as level (0, 0, -1)
        val cal = GravityCalibrator()
        val opening = cal.updateFromGravityDown(downX = 0f, downY = -0.707f, downZ = -0.707f, tiltSensitivity = 1.0f)
        assertTrue(cal.isCalibrated())
        assertEquals(0f, opening.gx, 0.001f)
        assertEquals(0f, opening.gy, 0.001f)
        assertEquals(-1f, opening.gz, 0.001f)

        // Tilting phone right edge down gives positive gx; higher sensitivity scales response larger
        val gentleRight = cal.updateFromGravityDown(downX = 0.35f, downY = -0.66f, downZ = -0.66f, tiltSensitivity = 1.0f, smoothAlpha = 1.0f)
        assertTrue("Expected positive gx on right tilt, got ${gentleRight.gx}", gentleRight.gx > 0.2f)
        val highSensRight = cal.updateFromGravityDown(downX = 0.35f, downY = -0.66f, downZ = -0.66f, tiltSensitivity = 2.0f, smoothAlpha = 1.0f)
        assertTrue("Expected higher gx (${highSensRight.gx}) at 2.0x sensitivity than (${gentleRight.gx}) at 1.0x", highSensRight.gx > gentleRight.gx + 0.1f)

        // Recalibrate treats the new angled hold as level again
        cal.recalibrate()
        assertFalse(cal.isCalibrated())
        val recalLevel = cal.updateFromGravityDown(downX = 0.35f, downY = -0.66f, downZ = -0.66f, tiltSensitivity = 1.0f)
        assertEquals(0f, recalLevel.gx, 0.001f)
        assertEquals(0f, recalLevel.gy, 0.001f)
        assertEquals(-1f, recalLevel.gz, 0.001f)

        // 3. FixedTimestepStepper runs identical total simulated time regardless of 30 / 60 / 90 FPS
        fun totalSimStepsForFps(fps: Int, durationSec: Float): Float {
            val stepper = FixedTimestepStepper()
            val dt = 1f / fps.toFloat()
            val frames = (fps * durationSec).toInt()
            var totalFixedTime = 0f
            repeat(frames) {
                stepper.advance(dt) { fixedDt -> totalFixedTime += fixedDt }
            }
            return totalFixedTime
        }
        val t30 = totalSimStepsForFps(30, 1.0f)
        val t60 = totalSimStepsForFps(60, 1.0f)
        val t90 = totalSimStepsForFps(90, 1.0f)
        assertEquals(1.0f, t30, 0.03f)
        assertEquals(1.0f, t60, 0.03f)
        assertEquals(1.0f, t90, 0.03f)

        // 4. Audio-driven refill speed modulation + MaterialPhysicsConfig storage on VisualizerConfig
        assertEquals(1.0f, computeAudioModulatedRefillSpeed(1.0f, RefillAudioDriver.NONE, bass = 0.9f, snare = 0.9f, hat = 0.9f), 0.001f)
        val bassBoosted = computeAudioModulatedRefillSpeed(1.0f, RefillAudioDriver.BASS, bass = 0.95f, snare = 0f, hat = 0f)
        val bassQuiet = computeAudioModulatedRefillSpeed(1.0f, RefillAudioDriver.BASS, bass = 0.02f, snare = 0f, hat = 0f)
        assertTrue(bassBoosted > bassQuiet * 5f)
        assertTrue(computeAudioModulatedRefillSpeed(1.0f, RefillAudioDriver.HIHAT, bass = 0f, snare = 0f, hat = 1.0f) > 2.5f)
        assertTrue(computeAudioModulatedRefillSpeed(1.0f, RefillAudioDriver.SNARE, bass = 0f, snare = 1.0f, hat = 0f) > 2.5f)

        val baseCfg = VisualizerConfig()
        assertEquals(1.0f, baseCfg.depthTiltSensitivity, 0.001f)
        val tuned = baseCfg.withMaterialPhysics(DepthMaterial.SAND) {
            it.copy(amount = 1.3f, weight = 1.8f, thickness = 0.7f, refillSpeed = 1.5f, refillAudioDriver = RefillAudioDriver.BASS)
        }
        assertEquals(MaterialPhysicsConfig(1.3f, 1.8f, 0.7f, 1.5f, RefillAudioDriver.BASS), tuned.physicsFor(DepthMaterial.SAND))
        assertEquals(1.0f, tuned.physicsFor(DepthMaterial.SMOKE).weight, 0.001f)
    }

    @Test
    fun sandPbdPhysicsSupportsSolidWallsNormalSlopeSlidingCavitiesAndVerticalDrums() {
        // 1. Gentle centered mound heightfield with solid walls & constant grain count
        val side = 32
        val heights = FloatArray(side * side) { idx ->
            val x = (idx % side) / (side - 1f) * 2f - 1f
            val y = (idx / side) / (side - 1f) * 2f - 1f
            (0.25f + 0.35f * kotlin.math.exp(-(x * x + y * y) * 1.5f)).coerceIn(0f, 1f)
        }
        val hf = DepthHeightField(side, heights)
        val sim = SandPbdSimulation(maxGrains = 240)
        sim.setHeightField(hf)

        // Include portrait planeScale (< 1.0) to ensure invPlane = 1 / max(0.1, planeScale) works cleanly
        val levelParams = SandPhysicsParams(
            depthStrength = 1.0f,
            planeScale = 0.928f,
            boundX = 0.98f,
            boundY = 0.98f,
            gravityX = 0f,
            gravityY = 0f,
            gravityZ = -1f,
            weight = 1.0f,
            thickness = 1.0f,
            amount = 1.0f,
            refillSpeed = 0f
        )
        sim.initializeSeedField(levelParams, fillRatio = 1.0f)
        assertEquals(240, sim.activeOnStageCount)

        // Steep right tilt hits the solid wall at +0.98; count stays constant & inward wall velocity is removed
        val steepTiltParams = levelParams.copy(gravityX = 0.92f, gravityY = 0f, gravityZ = -0.39f)
        repeat(180) { sim.step(1f / 60f, steepTiltParams) }
        assertEquals("Solid walls must keep all grains on stage", 240, sim.activeOnStageCount)
        var clampedAtRightWall = 0
        for (i in 0 until sim.maxGrains) {
            assertTrue("posX[${i}]=${sim.posX[i]} must stay in [-0.98, 0.98]", sim.posX[i] in -0.9801f..0.9801f)
            assertTrue("posY[${i}]=${sim.posY[i]} must stay in [-0.98, 0.98]", sim.posY[i] in -0.9801f..0.9801f)
            if (sim.posX[i] >= SandPbdSimulation.WALL_LIMIT - 1e-5f) {
                clampedAtRightWall++
                assertTrue("Right wall velocity must not push into wall, got ${sim.velX[i]}", sim.velX[i] <= 0.0001f)
            }
        }
        assertTrue("Steep tilt should pile grains against right solid wall", clampedAtRightWall > 10)

        // Reset scatters grains evenly across [-0.98, 0.98] with zero velocity
        sim.reset(levelParams)
        assertEquals(240, sim.activeOnStageCount)
        assertTrue(sim.posX.min() < -0.5f && sim.posX.max() > 0.5f)
        assertEquals(0f, sim.velZ[0], 0.0001f)

        // 2. 3D Surface normal collision causes downhill sliding under level gravity past ~20 deg slope
        val slopeSim = SandPbdSimulation(maxGrains = 1)
        val planeScaleSlope = 0.928f
        // Ramp dropping toward +X: world height drops so dhdx < 0, steep enough (~35 deg) to exceed ~20 deg friction
        val slopeHeights = FloatArray(side * side) { idx ->
            val xNorm = (idx % side) / (side - 1f) * 2f - 1f // -1..+1
            (0.5f - xNorm * 0.55f).coerceIn(0f, 1f)
        }
        slopeSim.setHeightField(DepthHeightField(side, slopeHeights))
        val slopeParams = levelParams.copy(planeScale = planeScaleSlope, depthStrength = 1.6f)
        slopeSim.posX[0] = 0f
        slopeSim.posY[0] = 0f
        slopeSim.posZ[0] = DepthHeightField(side, slopeHeights).sampleWorldZ(0f, 0f, slopeParams.depthStrength) + slopeSim.radius[0]
        slopeSim.velX[0] = 0f; slopeSim.velY[0] = 0f; slopeSim.velZ[0] = 0f
        slopeSim.state[0] = SandPbdSimulation.STATE_ON_STAGE
        repeat(40) { slopeSim.step(1f / 60f, slopeParams, solverIterations = 1) }
        assertTrue("Grains on >20 deg slope must slide downhill (+X) via 3D surface normal, posX=${slopeSim.posX[0]}",
            slopeSim.posX[0] > 0.03f)

        // 3. Cavity reduces tilt/drum forces and boosts friction so grains stay trapped in pockets
        val flatHeights = FloatArray(side * side) { 0.5f }
        val highCavity = FloatArray(side * side) { 1.0f }
        val openSim = SandPbdSimulation(maxGrains = 1).apply {
            setHeightField(DepthHeightField(side, flatHeights, FloatArray(side * side) { 0f }))
            posX[0] = 0f; posY[0] = 0f; posZ[0] = 0.5f * 0.58f + radius[0]
            velX[0] = 0f; velY[0] = 0f; velZ[0] = 0f; state[0] = SandPbdSimulation.STATE_ON_STAGE
        }
        val cavitySim = SandPbdSimulation(maxGrains = 1).apply {
            setHeightField(DepthHeightField(side, flatHeights, highCavity))
            posX[0] = 0f; posY[0] = 0f; posZ[0] = 0.5f * 0.58f + radius[0]
            velX[0] = 0f; velY[0] = 0f; velZ[0] = 0f; state[0] = SandPbdSimulation.STATE_ON_STAGE
        }
        val moderateTilt = levelParams.copy(gravityX = 0.42f, gravityY = 0f, gravityZ = -0.90f)
        repeat(45) {
            openSim.step(1f / 60f, moderateTilt, solverIterations = 1)
            cavitySim.step(1f / 60f, moderateTilt, solverIterations = 1)
        }
        assertTrue("Open grain (${openSim.posX[0]}) should slide much farther than cavity grain (${cavitySim.posX[0]})",
            openSim.posX[0] > cavitySim.posX[0] + 0.05f)

        // 4. Kick bounces straight up only (zero sideways push); Snare lifts without pushing outward
        val drumSim = SandPbdSimulation(maxGrains = 16)
        drumSim.setHeightField(DepthHeightField(side, flatHeights))
        drumSim.initializeSeedField(levelParams, fillRatio = 1.0f)
        drumSim.triggerKickImpulse(strength = 1.0f, intensity = 1.0f)
        for (i in 0 until drumSim.maxGrains) {
            assertTrue("Kick must lift velZ (${drumSim.velZ[i]})", drumSim.velZ[i] > 0.15f)
            assertEquals("Kick must NOT push sideways X", 0f, drumSim.velX[i], 0.0001f)
            assertEquals("Kick must NOT push sideways Y", 0f, drumSim.velY[i], 0.0001f)
        }

        // Snare on a flat surface lifts grains inside ring vertically without radial horizontal velocity
        val snareSim = SandPbdSimulation(maxGrains = 1).apply {
            setHeightField(DepthHeightField(side, flatHeights))
            posX[0] = 0.06f; posY[0] = 0f; posZ[0] = 0.5f * 0.58f + radius[0]
            velX[0] = 0f; velY[0] = 0f; velZ[0] = 0f; state[0] = SandPbdSimulation.STATE_ON_STAGE
        }
        snareSim.triggerSnareShockwave(strength = 1.0f, intensity = 1.0f)
        snareSim.step(1f / 60f, levelParams, solverIterations = 1)
        assertTrue("Snare shockwave radius must expand on step", snareSim.snareWaveRadius > 0.03f)
        assertEquals("Snare must NOT push horizontally X", 0f, snareSim.velX[0], 0.0001f)
        assertEquals("Snare must NOT push horizontally Y", 0f, snareSim.velY[0], 0.0001f)
        assertTrue("Snare must lift grain upward Z, got ${snareSim.velZ[0]}", snareSim.velZ[0] > 0.05f)

        // Render buffer packs cleanly in unified 12-float stride
        val packArr = FloatArray(sim.maxGrains * SandPbdSimulation.FLOATS_PER_GRAIN)
        val packBuf = ByteBuffer.allocateDirect(packArr.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val packedCount = sim.packRenderBuffer(packArr, packBuf)
        assertEquals(sim.activeOnStageCount, packedCount)
    }

    @Test
    fun glEngineRoutingEs3CapabilitiesPreviewArbitrationAndDefaultsWork() {
        GlEngineRouting.restoreDefaultPortedStylesForTest()
        StagePreviewArbitrator.clearAllForTest()

        val defaults = VisualizerConfig()
        assertTrue(defaults.playerMenuGlassEnabled)
        assertTrue(defaults.stereo3dDepthEnabled)
        assertEquals(1.0f, defaults.gaussianSplatDensity, 0.001f)

        // All non-video styles default to OpenGL ES 3.0+ when OPENGL engine mode is selected
        for (style in VisualizerStyle.entries) {
            val cfg = VisualizerConfig(styleIndex = style.index, renderEngineMode = RenderEngineMode.OPENGL)
            val resolved = GlEngineRouting.resolveEffectiveEngine(cfg, glStartupFailed = false)
            if (style.isVideoBackground) {
                assertEquals(RenderEngineMode.STANDARD, resolved)
            } else {
                assertEquals("Style ${style.name} should route to OPENGL", RenderEngineMode.OPENGL, resolved)
            }
        }

        // Depth Family always uses OpenGL even if user chooses STANDARD, unless GL startup failed
        val depthStd = VisualizerConfig(styleIndex = VisualizerStyle.DEPTH_STAGE.index, renderEngineMode = RenderEngineMode.STANDARD)
        assertEquals(RenderEngineMode.OPENGL, GlEngineRouting.resolveEffectiveEngine(depthStd, glStartupFailed = false))
        assertEquals(RenderEngineMode.STANDARD, GlEngineRouting.resolveEffectiveEngine(depthStd, glStartupFailed = true))

        val splatStd = VisualizerConfig(styleIndex = VisualizerStyle.GAUSSIAN_3D_SPLAT.index, renderEngineMode = RenderEngineMode.STANDARD)
        assertEquals(RenderEngineMode.OPENGL, GlEngineRouting.resolveEffectiveEngine(splatStd, glStartupFailed = false))

        // Capability struct reports ES 3.x & compute capability accurately
        val es30 = GlCapabilities(esMajor = 3, esMinor = 0, hasEs3 = true, hasCompute = false)
        val es32 = GlCapabilities(esMajor = 3, esMinor = 2, hasEs3 = true, hasCompute = true)
        assertTrue(es30.hasEs3 && !es30.hasCompute)
        assertTrue(es32.hasEs3 && es32.hasCompute)

        // StagePreviewArbitrator pauses background stage while any sheet preview holds a token
        assertFalse(StagePreviewArbitrator.hasActivePreview.value)
        StagePreviewArbitrator.acquire("visualizer_sheet")
        assertTrue(StagePreviewArbitrator.hasActivePreview.value)
        StagePreviewArbitrator.acquire("settings_screen")
        assertTrue(StagePreviewArbitrator.hasActivePreview.value)
        StagePreviewArbitrator.release("visualizer_sheet")
        assertTrue(StagePreviewArbitrator.hasActivePreview.value)
        StagePreviewArbitrator.release("settings_screen")
        assertFalse(StagePreviewArbitrator.hasActivePreview.value)
    }

    @Test
    fun stereo3dTiltNeedleShadowsUncroppedArtworkAndCapabilityFlagsWork() {
        // Style capability flags drive clean contextual menus
        assertFalse(VisualizerStyle.DEPTH_STAGE.supportsGlowBlur)
        assertFalse(VisualizerStyle.GAUSSIAN_3D_SPLAT.supportsGlowBlur)
        assertTrue(VisualizerStyle.VFD_STEREO_VU.supportsAlbumArtBackdrop)
        assertTrue(VisualizerStyle.GOLD_WATTS_VU.supportsAlbumArtBackdrop)
        assertTrue(VisualizerStyle.CLASSIC_BARS.supportsFrequencyTilt)
        assertFalse(VisualizerStyle.OSCILLOSCOPE.supportsFrequencyTilt)
        assertFalse(VisualizerStyle.GOLD_WATTS_VU.supportsAnimationSpeed)

        // Tilting phone shifts both pixel needle shadow and normalized 3D GL shadow offset
        val levelPx = StereoTiltMath.computeNeedleShadowOffsetPx(0f, 0f, arcRadiusPx = 180f, stereo3dEnabled = true)
        val rightTiltPx = StereoTiltMath.computeNeedleShadowOffsetPx(0.75f, 0f, arcRadiusPx = 180f, stereo3dEnabled = true)
        val upTiltPx = StereoTiltMath.computeNeedleShadowOffsetPx(0f, -0.75f, arcRadiusPx = 180f, stereo3dEnabled = true)
        val disabledTiltPx = StereoTiltMath.computeNeedleShadowOffsetPx(0.75f, -0.75f, arcRadiusPx = 180f, stereo3dEnabled = false)

        assertTrue(rightTiltPx.x > levelPx.x + 5f)
        assertTrue(upTiltPx.y > levelPx.y + 5f)
        assertEquals(levelPx.x, disabledTiltPx.x, 0.001f)
        assertEquals(levelPx.y, disabledTiltPx.y, 0.001f)

        val normLevel = StereoTiltMath.computeNormalizedShadowOffset(0f, 0f, stereo3dEnabled = true)
        val normTilt = StereoTiltMath.computeNormalizedShadowOffset(0.8f, 0.6f, stereo3dEnabled = true)
        assertTrue(normTilt.first > normLevel.first + 0.015f)
        assertTrue(normTilt.second > normLevel.second + 0.015f)

        // Uncropped letterboxed/pillarboxed dims keep 100% of artwork edges inside the frustum
        val squareOnPortrait = DepthFieldProcessor.computeUncroppedPlaneDims(
            artworkAspect = 1.0f,
            viewportAspect = 9f / 19.5f,
            depthStrength = 1.0f
        )
        assertEquals(squareOnPortrait.first, squareOnPortrait.second, 0.001f)
        val wideOnPortrait = DepthFieldProcessor.computeUncroppedPlaneDims(
            artworkAspect = 16f / 9f,
            viewportAspect = 9f / 19.5f,
            depthStrength = 1.0f
        )
        assertTrue(wideOnPortrait.first > wideOnPortrait.second * 1.6f)
        val tallOnLandscape = DepthFieldProcessor.computeUncroppedPlaneDims(
            artworkAspect = 0.7f,
            viewportAspect = 19.5f / 9f,
            depthStrength = 1.0f
        )
        assertTrue(tallOnLandscape.first < tallOnLandscape.second)

        // Stereo VU slots stay stacked in portrait and side-by-side in landscape while matching card proportions
        val portraitSlots = StereoTiltMath.computeSlotBoundsList(1080f, 2340f)
        val landscapeSlots = StereoTiltMath.computeSlotBoundsList(2340f, 1080f)
        assertEquals(2, portraitSlots.size)
        assertEquals(2, landscapeSlots.size)
        assertTrue("Portrait stacks L above R", portraitSlots[0].first.top < portraitSlots[1].first.top)
        assertTrue("Landscape places L beside R", landscapeSlots[0].first.left < landscapeSlots[1].first.left)
        val portraitAspect = portraitSlots[0].first.width / portraitSlots[0].first.height
        val landscapeAspect = landscapeSlots[0].first.width / landscapeSlots[0].first.height
        assertEquals(portraitAspect, landscapeAspect, 0.02f)
    }

    @Test
    fun gaussianSplatGeneratorCreatesBucketSorted50kCloud() {
        val side = 32
        val total = side * side
        val luma = FloatArray(total) { idx ->
            val x = (idx % side) / (side - 1f)
            val y = (idx / side) / (side - 1f)
            (0.2f + 0.6f * x * y).coerceIn(0f, 1f)
        }
        val rgb = FloatArray(total * 3) { idx ->
            luma[idx / 3]
        }

        val cloud = GaussianSplatGenerator.generateFromField(
            rgb = rgb,
            luma = luma,
            fieldSide = side,
            artworkAspect = 1.25f,
            splatCount = GaussianSplatGenerator.DEFAULT_SPLAT_COUNT
        )
        assertEquals(50_000, cloud.splatCount)
        assertEquals(GaussianSplatGenerator.FLOATS_PER_SPLAT, cloud.floatsPerSplat)
        assertEquals(50_000 * GaussianSplatGenerator.FLOATS_PER_SPLAT, cloud.floats.size)
        assertEquals(1.25f, cloud.artworkAspect, 0.001f)

        // Verify bucket-sorted depth order (non-decreasing depth bucket progression across quarters)
        val stride = cloud.floatsPerSplat
        val firstDepth = cloud.floats[2]
        val midDepth = cloud.floats[(cloud.splatCount / 2) * stride + 2]
        val lastDepth = cloud.floats[(cloud.splatCount - 1) * stride + 2]
        assertTrue("Expected sorted depth progression $firstDepth <= $midDepth <= $lastDepth", firstDepth <= midDepth + 0.02f && midDepth <= lastDepth + 0.02f)

        val directBuf = GaussianSplatGenerator.toDirectFloatBuffer(cloud)
        assertEquals(cloud.floats.size, directBuf.remaining())

        // Outer border pixels attenuate 3D extrusion depth smoothly relative to center without harsh zero-pinch distortion
        var edgeDepthSum = 0f
        var edgeCount = 0
        var centerDepthSum = 0f
        var centerCount = 0
        for (i in 0 until cloud.splatCount) {
            val nx = cloud.floats[i * stride]
            val ny = cloud.floats[i * stride + 1]
            val d = cloud.floats[i * stride + 2]
            if (kotlin.math.abs(nx) > 0.96f || kotlin.math.abs(ny) > 0.96f) {
                edgeDepthSum += d
                edgeCount++
            } else if (kotlin.math.abs(nx) < 0.25f && kotlin.math.abs(ny) < 0.25f) {
                centerDepthSum += d
                centerCount++
            }
        }
        assertTrue(edgeCount > 100 && centerCount > 100)
        val edgeAvg = edgeDepthSum / edgeCount
        val centerAvg = centerDepthSum / centerCount
        assertTrue("Edge 3D depth ($edgeAvg) should taper smoothly below center ($centerAvg)", edgeAvg < centerAvg * 0.85f)
    }

    @Test
    fun fireSmokeStableFluidsAndGaussianSideOutflowMaterialsWorkCorrectly() {
        // 1. Slow-burn Fire emits from top/sides, burns upward, and ignores drum/beat triggers
        val topFire = StableFluidSolver2D(width = 32, height = 64)
        val topFireParams = FireSmokeParams(mode = FluidSolverMode.FIRE, fireOrigin = FireOrigin.TOP, gravityX = 0f, gravityY = -1f)
        repeat(35) { topFire.step(1f / 45f, topFireParams) }
        val topHeadroomSum = (50 until 62).sumOf { y ->
            (6 until 26).sumOf { x -> topFire.primaryField[y * 32 + x].toDouble() }
        }
        assertTrue("Top fire must burn upward into upper headroom rows 50..61 (sum=$topHeadroomSum)", topHeadroomSum > 0.15)

        val sideFire = StableFluidSolver2D(width = 32, height = 64)
        val sideFireParams = FireSmokeParams(mode = FluidSolverMode.FIRE, fireOrigin = FireOrigin.SIDES, gravityX = 0f, gravityY = -1f)
        repeat(35) { sideFire.step(1f / 45f, sideFireParams) }
        val sideColsSum = (12 until 48).sumOf { y ->
            sideFire.primaryField[y * 32 + 2].toDouble() + sideFire.primaryField[y * 32 + 29].toDouble()
        }
        assertTrue("Sides fire must burn along outer side columns (sum=$sideColsSum)", sideColsSum > 0.25)

        topFire.triggerKick(FluidSolverMode.FIRE, strength = 1.0f, intensity = 1.0f)
        topFire.triggerSnare(FluidSolverMode.FIRE, strength = 1.0f, intensity = 1.0f)
        assertEquals("Fire ignores kick color burst", 0f, topFire.auxFieldA.max(), 0.0001f)
        assertEquals("Fire ignores snare color burst", 0f, topFire.auxFieldB.max(), 0.0001f)

        // 2. Heavy-gas Smoke reacts to tilting/gravity only and ignores beat triggers
        val smokeNoBeat = StableFluidSolver2D(width = 32, height = 64)
        smokeNoBeat.step(1f / 45f, FireSmokeParams(mode = FluidSolverMode.SMOKE, gravityX = 0f, gravityY = -1f))
        val velSnapshotBeforeDrums = smokeNoBeat.velX.copyOf()
        smokeNoBeat.triggerKick(FluidSolverMode.SMOKE, strength = 1.0f, intensity = 1.0f)
        smokeNoBeat.triggerSnare(FluidSolverMode.SMOKE, strength = 1.0f, intensity = 1.0f)
        smokeNoBeat.triggerHatWisp(FluidSolverMode.SMOKE, strength = 1.0f)
        assertTrue("Smoke ignores kick/snare/hat impulses", smokeNoBeat.velX.contentEquals(velSnapshotBeforeDrums))

        val smokeSolver = StableFluidSolver2D(width = 32, height = 64)
        val smokeParams = FireSmokeParams(mode = FluidSolverMode.SMOKE, gravityX = 0.7f, gravityY = -0.7f, tiltVelX = 1.8f, tiltVelY = 0f)
        repeat(10) { smokeSolver.step(1f / 45f, smokeParams) }
        assertTrue("Heavy smoke density persists across steps", smokeSolver.primaryField.max() > 0.15f)
        val maxVel = smokeSolver.velX.maxOf { kotlin.math.abs(it) }
        assertTrue("Smoke tilting produces heavy lateral flow ($maxVel)", maxVel > 0.8f)

        val rgba = ByteBuffer.allocateDirect(32 * 64 * 4)
        smokeSolver.packRgbaBytes(rgba, FluidSolverMode.SMOKE)
        assertEquals(32 * 64 * 4, rgba.remaining())

        // 3. Gaussian Side-Outflow Smoke keeps the center artwork clear while emitting along left/right edges
        val sideSmoke = StableFluidSolver2D(width = 32, height = 64)
        val sideSmokeParams = FireSmokeParams(mode = FluidSolverMode.SMOKE, sideOutflowOnly = true)
        repeat(12) { sideSmoke.step(1f / 45f, sideSmokeParams) }
        val midRow = 32 * 32
        val centerDensity = sideSmoke.primaryField[midRow + 16]
        val edgeMax = (0..7).maxOf { x -> maxOf(sideSmoke.primaryField[midRow + x], sideSmoke.primaryField[midRow + (31 - x)]) }
        assertTrue("Side smoke center interior must remain clean ($centerDensity)", centerDensity <= 0.01f)
        assertTrue("Side smoke edges must emit visible density ($edgeMax)", edgeMax > 0.08f)

        // 4. Gaussian Side-Only Sand seeds along left/right edges & drifts outward beyond +/-0.98
        val sideSand = SandPbdSimulation(maxGrains = 160)
        val sideSandParams = SandPhysicsParams(
            boundX = SandPbdSimulation.SIDE_OUTFLOW_LIMIT,
            boundY = SandPbdSimulation.WALL_LIMIT,
            gravityZ = -1f,
            sideEmissionOnly = true
        )
        sideSand.initializeSeedField(sideSandParams, fillRatio = 1.0f)
        for (i in 0 until sideSand.maxGrains) {
            val ax = kotlin.math.abs(sideSand.posX[i])
            assertTrue("Gaussian side sand seed posX[$i]=${sideSand.posX[i]} must lie near edges", ax > 0.78f)
        }
        repeat(35) { sideSand.step(1f / 60f, sideSandParams, solverIterations = 1) }
        val driftedBeyondArtEdge = (0 until sideSand.maxGrains).count { kotlin.math.abs(sideSand.posX[it]) > 0.98f }
        assertTrue("Side sand should separate & drift past +/-0.98 edge ($driftedBeyondArtEdge)", driftedBeyondArtEdge > 15)
    }

    @Test
    fun fourWordPastWordsStayZoomedWhileFadingOut() {
        val line = LyricLine(timeMs = 1000L, text = "One Two Three Four", endTimeMs = 5000L)
        val words = buildTimedWordsForLine(line, isSynced = true)
        val groups = buildFourWordGroups(words)
        assertEquals(1, groups.size)

        // At 3200ms word 2 ("Three") is active; words 0 & 1 are past words
        val focus = computeFourWordFocusWeightsForGroup(words, groups[0], nowMs = 3200L)
        val past = computeFourWordPastWeightsForGroup(words, groups[0], nowMs = 3200L)
        assertTrue("First word must be marked past (${past[0]})", past[0] > 0.95f)
        assertTrue("Active word must not be past (${past[2]})", past[2] < 0.05f)
        assertEquals(0f, past[3], 0.01f)

        val plan = computeFourWordGroupScalesAndGaps(
            wordWidthsPx = FloatArray(4) { 100f },
            maxWordHeightPx = 40f,
            focusWeights = focus,
            maxWidthPx = 2000f,
            maxHeightPx = 400f,
            fontSp = 24f,
            density = 1f,
            wordZoomEnabled = true,
            wordZoomLevel = WordZoomLevel.ZOOM_2X,
            wordGapScale = 1.0f,
            pastWeights = past
        )
        assertEquals(plan.scales[2], plan.scales[0], 0.05f)
        assertTrue("Future resting word stays smaller (${plan.scales[3]} < ${plan.scales[0]})", plan.scales[3] < plan.scales[0] - 0.5f)
    }

    @Test
    fun globalLyric3dTiltMathShiftsShadowExtrusionAndWeightHighlight() {
        val levelShadow = Lyric3dTiltMath.computeCastShadowOffsetDp(0f, 0f)
        val rightShadow = Lyric3dTiltMath.computeCastShadowOffsetDp(0.25f, -0.25f)
        assertTrue("Tilting phone right/down increases cast shadow offset", rightShadow.first > levelShadow.first + 5f && rightShadow.second > levelShadow.second + 5f)

        val levelExt = Lyric3dTiltMath.computeExtrusionOffsetDp(0f, 0f)
        val tiltedExt = Lyric3dTiltMath.computeExtrusionOffsetDp(-0.25f, 0.25f)
        assertTrue(tiltedExt.first < levelExt.first && tiltedExt.second < levelExt.second)

        val (rotY, rotX, parallax) = Lyric3dTiltMath.computeTiltAnglesDeg(0.20f, -0.15f, depthStrength = 1.5f)
        assertTrue(rotY < -4f && rotX > 3f && parallax > 0.05f)

        val levelBias = Lyric3dTiltMath.computeWeightTextureHighlightBias(0f, 0f)
        val tiltBias = Lyric3dTiltMath.computeWeightTextureHighlightBias(0.2f, 0.2f)
        assertTrue(tiltBias.first < levelBias.first && tiltBias.second > levelBias.second)
    }

    @Test
    fun slidingFourWordWindowRevealsFifthOnThirdWordAndKeepsZoomedWordsBright() {
        // 7 words: indices 0..6
        assertEquals(0 to 3, computeSlidingFourWordWindowBounds(7, activeWordIdx = 0))
        assertEquals(0 to 3, computeSlidingFourWordWindowBounds(7, activeWordIdx = 1))
        // Reaching 3rd word (index 2) scrolls out word 1 (0) and shows word 5 (4)
        assertEquals(1 to 4, computeSlidingFourWordWindowBounds(7, activeWordIdx = 2))
        // Reaching 4th word (index 3) scrolls out word 2 (1) and shows word 6 (5)
        assertEquals(2 to 5, computeSlidingFourWordWindowBounds(7, activeWordIdx = 3))
        // Reaching 5th word (index 4) scrolls out word 3 (2) and shows word 7 (6)
        assertEquals(3 to 6, computeSlidingFourWordWindowBounds(7, activeWordIdx = 4))
        // End of sentence clamps cleanly to last 4 words
        assertEquals(3 to 6, computeSlidingFourWordWindowBounds(7, activeWordIdx = 5))
        assertEquals(3 to 6, computeSlidingFourWordWindowBounds(7, activeWordIdx = 6))

        // Short <= 4 word lines keep full range
        assertEquals(0 to 2, computeSlidingFourWordWindowBounds(3, activeWordIdx = 2))

        val line = LyricLine(
            timeMs = 1000L,
            text = "One Two Three Four Five Six Seven",
            endTimeMs = 8000L
        )
        val words = buildTimedWordsForLine(line, isSynced = true)
        assertEquals(0, findActiveWordIndex(words, 1200L))
        assertEquals(2, findActiveWordIndex(words, 3200L))
        assertEquals(4, findActiveWordIndex(words, 5200L))
    }

    @Test
    fun stereoMeterBallisticsSmoothSwingAndFpsIndependenceWorkCorrectly() {
        val stepFrame = AudioAnalysisFrame(
            leftLevel = 0.92f,
            rightLevel = 0.45f,
            leftRmsLevel = 0.90f,
            rightRmsLevel = 0.40f,
            leftDb = -1.2f,
            rightDb = -8.5f,
            leftRmsDb = -2.0f,
            rightRmsDb = -10.5f,
            isTrueStereo = true
        )

        // Analog VU spring-damper starts at 0, accelerates steadily (no 78% instant snap), and produces subtle motion trail
        val rms60 = StereoMeterBallistics()
        val firstStep = rms60.stepRms(stepFrame, intensity = 1.0f, dtSec = 1f / 60f)
        assertTrue("First 16.6ms step should start moving smoothly, got ${firstStep.leftNeedle}", firstStep.leftNeedle in 0.01f..0.10f)
        assertTrue("Trail needle lags slightly behind leading needle during fast upward swing", firstStep.leftTrailNeedle < firstStep.leftNeedle)

        repeat(2) { rms60.stepRms(stepFrame, intensity = 1.0f, dtSec = 1f / 60f) } // 3 x 16.67ms = 50ms total

        // FPS-independence check: 6 x 8.33ms (120Hz) and 1 x 50ms sub-stepped match 3 x 16.67ms (60Hz)
        val rms120 = StereoMeterBallistics()
        repeat(6) { rms120.stepRms(stepFrame, intensity = 1.0f, dtSec = 1f / 120f) }

        val rmsSingle50 = StereoMeterBallistics()
        rmsSingle50.stepRms(stepFrame, intensity = 1.0f, dtSec = 0.05f)

        assertEquals(rms60.leftNeedle, rms120.leftNeedle, 0.01f)
        assertEquals(rms60.leftNeedle, rmsSingle50.leftNeedle, 0.01f)

        // After ~350ms, needle settles steadily near target 0.90 without wild oscillation
        repeat(18) { rms60.stepRms(stepFrame, intensity = 1.0f, dtSec = 1f / 60f) }
        assertTrue("Settled VU needle should reach near target (${rms60.leftNeedle})", rms60.leftNeedle in 0.84f..0.95f)

        // LED ballistics: fast attack, very quick turn-off on volume drop, and peak hold > 0
        val led = StereoMeterBallistics()
        val atkRes = led.stepPeak(stepFrame, intensity = 1.0f, dtSec = 1f / 60f)
        assertTrue("LED attacks quickly toward 0.92 (${atkRes.left})", atkRes.left in 0.25f..0.55f)
        assertEquals(0.92f, atkRes.leftPeak, 0.001f)

        repeat(6) { led.stepPeak(stepFrame, intensity = 1.0f, dtSec = 1f / 60f) }
        val silence = AudioAnalysisFrame(leftDb = -60f, rightDb = -60f, isTrueStereo = true)
        val decay1 = led.stepPeak(silence, intensity = 1.0f, dtSec = 1f / 60f)
        assertTrue("LED drops very quickly on silence (${decay1.left})", decay1.left in 0.40f..0.58f)
        // Peak hold remains above decaying bar while hold timer is active
        assertTrue("Peak hold stays pinned briefly (${decay1.leftPeak} >= ${decay1.left})", decay1.leftPeak >= decay1.left)
        repeat(5) { led.stepPeak(silence, intensity = 1.0f, dtSec = 1f / 60f) }
        assertTrue("LED nearly turns off within ~100ms of silence (${led.leftLed})", led.leftLed < 0.06f)

        // Magnetic downward pull pulls settled VU needle down sharply without bottom bounce, and Red MAX LED tracks max deflection only
        val maxFrame = AudioAnalysisFrame(leftRmsLevel = 0.99f, rightRmsLevel = 0.65f, isTrueStereo = true)
        repeat(24) { rms60.stepRms(maxFrame, intensity = 1.0f, dtSec = 1f / 60f) }
        assertTrue("Left max-VU red LED lights only when hitting max (${rms60.leftMaxLed})", rms60.leftMaxLed > 0.85f)
        assertTrue("Right channel below max keeps red LED off (${rms60.rightMaxLed})", rms60.rightMaxLed < 0.05f)
        val settledMax = rms60.leftNeedle
        repeat(8) { rms60.stepRms(silence, intensity = 1.0f, dtSec = 1f / 60f) }
        assertTrue("Magnetic downward pull drops needle rapidly (${rms60.leftNeedle} from $settledMax)", rms60.leftNeedle < settledMax * 0.25f)
        assertTrue("Magnetic pull clamps cleanly at 0 without negative bounce (${rms60.leftNeedle})", rms60.leftNeedle >= 0f)
        assertTrue("Max-VU red LED turns off very quickly on drop (${rms60.leftMaxLed})", rms60.leftMaxLed < 0.05f)

        // Glow pass + foreground pass within 0.5ms deduplicates cleanly
        val dt1 = led.resolveCanvasDtSec(100_000_000L)
        val dtDup = led.resolveCanvasDtSec(100_500_000L)
        val dtNext = led.resolveCanvasDtSec(116_666_667L)
        assertTrue(dt1 != null)
        assertEquals(null, dtDup)
        assertTrue(dtNext != null && dtNext in 0.014f..0.020f)
    }

    @Test
    fun artworkVisibilityAndCharPreZoomConfigDefaultsWorkCorrectly() {
        val defaults = VisualizerConfig()
        assertEquals(0.40f, defaults.albumArtVisibility, 0.0001f)
        assertTrue(defaults.lyricCharPreZoomEnabled)
        assertEquals(0.40f, defaults.effectiveAlbumArtVisibility, 0.0001f)

        val disabledArt = defaults.copy(showAlbumArtBg = false, albumArtVisibility = 0.85f)
        assertEquals(0f, disabledArt.effectiveAlbumArtVisibility, 0.0001f)

        val fullArt = defaults.copy(albumArtVisibility = 1.0f)
        assertEquals(1.0f, fullArt.effectiveAlbumArtVisibility, 0.0001f)

        // All 21 visualizers expose artwork backdrop control
        assertTrue(VisualizerStyle.entries.all { it.supportsAlbumArtBackdrop })
    }

    @Test
    fun averageWordDurationAndCharPreZoomWeightsWorkCorrectly() {
        val line = LyricLine(timeMs = 1000L, text = "Hello World Shining", endTimeMs = 2800L)
        val words = buildTimedWordsForLine(line, isSynced = true)
        assertEquals(3, words.size)

        val avgDur = computeAverageWordDurationMs(words)
        assertTrue("Average word duration should lie in 220..900ms ($avgDur)", avgDur in 220L..900L)

        val secondWordStart = words[1].timeMs // "World" (5 letters)
        // Before lead window opens: all character pre-zoom weights are 0
        val beforeLead = computeCharPreZoomWeights(secondWordStart, avgDur, 5, secondWordStart - avgDur - 50L)
        assertTrue(beforeLead.all { it == 0f })

        // Halfway through lead window: earlier letters lead later letters monotonically
        val midLead = computeCharPreZoomWeights(secondWordStart, avgDur, 5, secondWordStart - avgDur / 2L)
        assertTrue("First char should lead last char (${midLead[0]} > ${midLead[4]})", midLead[0] > midLead[4])
        assertTrue("First char should be near full pre-zoom (${midLead[0]})", midLead[0] > 0.75f)

        // On exact word timestamp: every character has zoomed to 1.0
        val onBeat = computeCharPreZoomWeights(secondWordStart, avgDur, 5, secondWordStart)
        assertTrue(onBeat.all { it == 1f })
    }

    @Test
    fun stereoVuMaxLedWidenedMarginLightsCorrectly() {
        val ballistics = StereoMeterBallistics()
        // Left at 0.81f (inside widened >= 0.80 margin), Right at 0.65f (safe below threshold)
        val nearMaxFrame = AudioAnalysisFrame(leftRmsLevel = 0.81f, rightRmsLevel = 0.65f, isTrueStereo = true)
        repeat(24) { ballistics.stepRms(nearMaxFrame, intensity = 1.0f, dtSec = 1f / 60f) }
        assertTrue("Widened VU max margin should light red LED at 0.81f (${ballistics.leftMaxLed})", ballistics.leftMaxLed > 0.85f)
        assertTrue("Right channel at 0.65f stays unlit (${ballistics.rightMaxLed})", ballistics.rightMaxLed < 0.05f)
    }

    @Test
    fun videoBrightnessDefault20To100RangeAndBassBoostPulseWorkCorrectly() {
        val defaults = VisualizerConfig()
        assertEquals(0.80f, defaults.videoBrightness, 0.001f)
        assertTrue(defaults.videoBassBoostEnabled)
        assertEquals(0.55f, defaults.videoBassBoostIntensity, 0.001f)

        // With bass boost off: 80% brightness yields dimAlpha 0.20 and 0 flash
        val quiet80 = computeVideoBrightnessAndFlash(
            baseBrightness = 0.80f,
            bassEnergy = 0f,
            kickEnergy = 0f,
            isBeat = false,
            bassBoostEnabled = false,
            boostIntensity = 1.0f
        )
        assertEquals(0.20f, quiet80.dimAlpha, 0.001f)
        assertEquals(0f, quiet80.flashAlpha, 0.001f)

        // At minimum 20% brightness: dimAlpha clamps at 0.80
        val min20 = computeVideoBrightnessAndFlash(
            baseBrightness = 0.05f,
            bassEnergy = 0f,
            kickEnergy = 0f,
            isBeat = false,
            bassBoostEnabled = false,
            boostIntensity = 0.5f
        )
        assertEquals(0.80f, min20.dimAlpha, 0.001f)

        // On bass/kick hit with bass boost on: scrim lifts (dimAlpha drops) and flash overlay pulses upward
        val bassHit = computeVideoBrightnessAndFlash(
            baseBrightness = 0.60f,
            bassEnergy = 0.90f,
            kickEnergy = 1.0f,
            isBeat = true,
            bassBoostEnabled = true,
            boostIntensity = 0.85f
        )
        assertTrue("Bass hit reduces dimming (${bassHit.dimAlpha})", bassHit.dimAlpha < 0.40f)
        assertTrue("Bass hit boosts luminous flash (${bassHit.flashAlpha})", bassHit.flashAlpha > 0.20f)
        assertTrue("Bass hit subtly scales video (${bassHit.effectiveScale})", bassHit.effectiveScale > 1.0f)
    }

    @Test
    fun reactiveStemVisualizersFilterAudioBandsAndResolveColorModes() {
        val fft = FftProcessor(1024, 44100)
        // 1 kHz vocal tone triggers vocal energy while keeping sub-bass kick/hat silent
        val vocalPcm = ShortArray(1024) { i ->
            (sin(2.0 * PI * 1000.0 * i / 44100.0) * 20000.0).toInt().toShort()
        }
        val vocalFrame = fft.processInterleavedPcm16(vocalPcm, vocalPcm.size, channels = 1)
        assertTrue("1 kHz signal yields high vocal band energy (${vocalFrame.vocal})", vocalFrame.vocal > 0.45f)

        val fullFrame = AudioAnalysisFrame(
            bass = 0.80f,
            mid = 0.60f,
            treble = 0.55f,
            kick = 0.90f,
            snare = 0.70f,
            hat = 0.65f,
            vocal = 0.75f
        )
        val allOn = computeReactiveStemLevels(fullFrame, VisualizerConfig(styleIndex = VisualizerStyle.RADIAL_FUME.index))
        assertTrue(allOn.bass > 0.5f && allOn.snare > 0.5f && allOn.hiHat > 0.5f && allOn.vocal > 0.5f)

        val vocalsOnly = computeReactiveStemLevels(
            fullFrame,
            VisualizerConfig(
                styleIndex = VisualizerStyle.SAPPHIRE_WISP.index,
                reactiveBassEnabled = false,
                reactiveSnareEnabled = false,
                reactiveHiHatEnabled = false,
                reactiveVocalsEnabled = true
            )
        )
        assertEquals(0f, vocalsOnly.bass, 0.0001f)
        assertEquals(0f, vocalsOnly.snare, 0.0001f)
        assertEquals(0f, vocalsOnly.hiHat, 0.0001f)
        assertTrue(vocalsOnly.vocal > 0.5f)

        // Color modes: Video Original vs Album Art vs Manual
        assertEquals(ReactiveVisualizerColorMode.VIDEO_ORIGINAL, VisualizerConfig().reactiveColorMode)
        val fumeOriginal = resolveEffectiveVisualizerPalette(
            VisualizerConfig(styleIndex = VisualizerStyle.RADIAL_FUME.index, brightness = 1f, transparency = 1f)
        )
        val wispOriginal = resolveEffectiveVisualizerPalette(
            VisualizerConfig(styleIndex = VisualizerStyle.SAPPHIRE_WISP.index, brightness = 1f, transparency = 1f)
        )
        assertTrue("Radial Fume original preserves slate-teal hue", fumeOriginal.primary.green > fumeOriginal.primary.red)
        assertTrue("Sapphire Wisp original preserves deep sapphire-blue hue", wispOriginal.primary.blue > wispOriginal.primary.red * 2f)

        val albumOverride = resolveEffectiveVisualizerPalette(
            VisualizerConfig(
                styleIndex = VisualizerStyle.RADIAL_FUME.index,
                reactiveColorMode = ReactiveVisualizerColorMode.ALBUM_ART,
                brightness = 1f,
                transparency = 1f
            ),
            albumPrimary = Color(0xFFFF4081),
            albumSecondary = Color(0xFFFFC400)
        )
        assertTrue("Album Art mode applies extracted primary color", albumOverride.primary.red > 0.9f)

        val manualOverride = resolveEffectiveVisualizerPalette(
            VisualizerConfig(
                styleIndex = VisualizerStyle.SAPPHIRE_WISP.index,
                reactiveColorMode = ReactiveVisualizerColorMode.MANUAL,
                reactiveManualColorHex = 0xFF00E676,
                brightness = 1f,
                transparency = 1f
            )
        )
        assertTrue("Manual mode applies user manual green color", manualOverride.primary.green > 0.85f && manualOverride.primary.red < 0.1f)
    }

    @Test
    fun wrappedWordByWordRemovesFourWordCapKeepsZoomAndScrollsSmoothly() {
        val eightWords = FloatArray(8) { 92f }
        val eightHeights = FloatArray(8) { 32f }
        val focus = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f)
        val past = floatArrayOf(1f, 1f, 1f, 0f, 0f, 0f, 0f, 0f)

        val plan = computeWrappedWordGridPlan(
            wordWidthsPx = eightWords,
            wordHeightsPx = eightHeights,
            focusWeights = focus,
            pastWeights = past,
            maxWidthPx = 420f,
            maxSingleRowHeightPx = 300f,
            fontSp = 24f,
            density = 1f,
            wordZoomEnabled = true,
            wordZoomLevel = WordZoomLevel.ZOOM_2X,
            wordGapScale = 1.0f,
            isRtl = false,
            animationsEnabled = true
        )

        // All 8 words placed (no 4-word cutoff) across multiple rows
        assertEquals(8, plan.placements.size)
        assertTrue("Long sentence wraps onto multiple rows (${plan.rowHeightsPx.size})", plan.rowHeightsPx.size >= 2)
        // Previously sung words 0..2 remain zoomed in alongside active word 3
        for (i in 0..3) {
            assertEquals(WordZoomLevel.ZOOM_2X.activeScale, plan.scales[i], 0.02f)
        }
        for (i in 4..7) {
            assertEquals(WordZoomLevel.ZOOM_2X.inactiveScale, plan.scales[i], 0.02f)
        }

        // Static slot invariance: advancing focus/past weights never shifts word positions or row heights
        val laterPlan = computeWrappedWordGridPlan(
            wordWidthsPx = eightWords,
            wordHeightsPx = eightHeights,
            focusWeights = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f),
            pastWeights = floatArrayOf(1f, 1f, 1f, 1f, 1f, 1f, 1f, 0f),
            maxWidthPx = 420f,
            maxSingleRowHeightPx = 300f,
            fontSp = 24f,
            density = 1f,
            wordZoomEnabled = true,
            wordZoomLevel = WordZoomLevel.ZOOM_2X,
            wordGapScale = 1.0f,
            isRtl = false,
            animationsEnabled = true
        )
        assertEquals(plan.totalContentHeightPx, laterPlan.totalContentHeightPx, 0.001f)
        assertEquals(plan.placements, laterPlan.placements)

        // RTL wrapping places first Arabic/Persian word on the right edge of its row (positive offsetFromCenter)
        val rtlPlan = computeWrappedWordGridPlan(
            wordWidthsPx = eightWords,
            wordHeightsPx = eightHeights,
            focusWeights = focus,
            pastWeights = past,
            maxWidthPx = 420f,
            maxSingleRowHeightPx = 300f,
            fontSp = 24f,
            density = 1f,
            wordZoomEnabled = true,
            wordZoomLevel = WordZoomLevel.ZOOM_2X,
            wordGapScale = 1.0f,
            isRtl = true,
            animationsEnabled = true
        )
        assertTrue("RTL first word starts right of center", rtlPlan.placements[0].offsetFromCenterXPx > 0f)

        // Vertical scroll: row 0 keeps scrollY == 0; deep active row scrolls upward smoothly to stay in viewport
        val scrollAtTop = computeWrappedLyricsTargetScrollY(
            rowTopsPx = plan.rowTopsPx,
            rowHeightsPx = plan.rowHeightsPx,
            totalContentHeightPx = plan.totalContentHeightPx,
            viewportHeightPx = plan.rowHeightsPx[0] * 1.15f,
            activeRowIndex = 0
        )
        assertEquals(0f, scrollAtTop, 0.5f)

        val lastRow = plan.rowTopsPx.lastIndex
        val scrollAtBottom = computeWrappedLyricsTargetScrollY(
            rowTopsPx = plan.rowTopsPx,
            rowHeightsPx = plan.rowHeightsPx,
            totalContentHeightPx = plan.totalContentHeightPx,
            viewportHeightPx = plan.rowHeightsPx[0] * 1.15f,
            activeRowIndex = lastRow
        )
        assertTrue("Overflowing bottom row scrolls earlier rows upward ($scrollAtBottom)", scrollAtBottom > 0f)

        // Multi-line word fitter keeps comfortable font size on generous viewport instead of crushing into 1 row
        val multiWordSp = computeFittedMultiLineWordFontSp(
            allTexts = listOf("One Two Three Four Five Six Seven Eight Nine Ten"),
            maxWidthPx = 420f,
            maxHeightPx = 280f,
            targetBaseSp = 30f,
            wordZoomEnabled = true,
            wordZoomLevel = WordZoomLevel.ZOOM_2X,
            wordGapScale = 1.0f,
            density = 1f
        ) { word, sp -> (word.length * sp * 0.58f) to (sp * 1.2f) }
        assertTrue("Multi-line fitter preserves readable font sp >= 18 ($multiWordSp)", multiWordSp >= 18f)

        // Multi-line text fitter allows wrapping to avoid single-line tiny 9sp cramping
        val multiLineTextSp = computeFittedMultiLineTextFontSp(
            allTexts = listOf("Dancing through the endless neon city lights tonight with you forevermore"),
            maxWidthPx = 380f,
            maxHeightPx = 220f,
            targetBaseSp = 28f,
            minSp = 13f,
            measureWrappedLine = { text, sp, maxW ->
                val lineLen = max(1, (maxW / (sp * 0.58f)).toInt())
                val linesNeeded = ((text.length + lineLen - 1) / lineLen).coerceAtLeast(1)
                linesNeeded to (linesNeeded * sp * 1.24f)
            },
            measureWordWidth = { w, sp -> w.length * sp * 0.58f }
        )
        assertTrue("Multi-line text fitter stays readable >= 20sp ($multiLineTextSp)", multiLineTextSp >= 20f)
    }

    @Test
    fun gaussianSmoothDepthRemovesStepCliffsWhilePreservingRelief() {
        val side = 48
        // Sharp synthetic step edge in luma (0 vs 1): smooth depth estimator must avoid harsh vertical cliffs
        val luma = FloatArray(side * side) { idx ->
            val x = idx % side
            val y = idx / side
            if (x in 16..31 && y in 16..31) 1.0f else 0.0f
        }
        val smoothDepth = GaussianSplatGenerator.estimateSmoothGaussianDepth(luma, side)
        assertEquals(side * side, smoothDepth.size)

        var maxAdjacentDelta = 0f
        for (y in 1 until side - 1) {
            for (x in 1 until side - 1) {
                val c = smoothDepth[y * side + x]
                val right = smoothDepth[y * side + (x + 1)]
                val down = smoothDepth[(y + 1) * side + x]
                maxAdjacentDelta = max(maxAdjacentDelta, kotlin.math.abs(c - right))
                maxAdjacentDelta = max(maxAdjacentDelta, kotlin.math.abs(c - down))
            }
        }
        assertTrue("Smooth Gaussian depth prevents sharp Z tearing cliffs ($maxAdjacentDelta)", maxAdjacentDelta < 0.14f)
        val centerDepth = smoothDepth[(side / 2) * side + (side / 2)]
        val outerDepth = smoothDepth[2 * side + 2]
        assertTrue("Center foreground relief remains ahead of dark outer background ($centerDepth > $outerDepth)", centerDepth > outerDepth + 0.10f)
    }

    @Test
    fun sandSpeedFreezeAndBassPulseModesWorkCorrectly() {
        val side = 32
        val flatHeights = FloatArray(side * side) { 0.5f }
        val baseTilt = SandPhysicsParams(
            depthStrength = 0.25f,
            gravityX = 0.8f,
            gravityY = 0f,
            gravityZ = -0.6f,
            thickness = 0.6f
        )

        // speed = 0x completely freezes sand even under strong tilt & kick
        val frozenSim = SandPbdSimulation(maxGrains = 24).apply {
            setHeightField(DepthHeightField(side, flatHeights))
            initializeSeedField(baseTilt.copy(speed = 0f), fillRatio = 1.0f)
        }
        val initialX = frozenSim.posX.copyOf()
        val initialZ = frozenSim.posZ.copyOf()
        repeat(20) { frozenSim.step(1f / 60f, baseTilt.copy(speed = 0f), solverIterations = 1) }
        assertTrue("Sand at 0x speed must remain frozen on X", frozenSim.posX.contentEquals(initialX))
        assertTrue("Sand at 0x speed must remain frozen on Z", frozenSim.posZ.contentEquals(initialZ))

        // speed = 2x moves sand farther than speed = 1x in the same wall time
        val normalSim = SandPbdSimulation(maxGrains = 1).apply {
            setHeightField(DepthHeightField(side, flatHeights))
            posX[0] = 0f; posY[0] = 0f; posZ[0] = 0.5f * 0.25f * 0.58f + radius[0]
            velX[0] = 0f; velY[0] = 0f; velZ[0] = 0f; state[0] = SandPbdSimulation.STATE_ON_STAGE
        }
        val fastSim = SandPbdSimulation(maxGrains = 1).apply {
            setHeightField(DepthHeightField(side, flatHeights))
            posX[0] = 0f; posY[0] = 0f; posZ[0] = 0.5f * 0.25f * 0.58f + radius[0]
            velX[0] = 0f; velY[0] = 0f; velZ[0] = 0f; state[0] = SandPbdSimulation.STATE_ON_STAGE
        }
        repeat(20) {
            normalSim.step(1f / 60f, baseTilt.copy(speed = 1.0f), solverIterations = 1)
            fastSim.step(1f / 60f, baseTilt.copy(speed = 2.0f), solverIterations = 1)
        }
        assertTrue("2x sand speed (${fastSim.posX[0]}) should outpace 1x (${normalSim.posX[0]})", fastSim.posX[0] > normalSim.posX[0] + 0.05f)

        // RIPPLE mode pushes outward radially from center
        val rippleSim = SandPbdSimulation(maxGrains = 1).apply {
            setHeightField(DepthHeightField(side, flatHeights))
            posX[0] = 0.5f; posY[0] = 0f; posZ[0] = 0.5f * 0.25f * 0.58f + radius[0]
            velX[0] = 0f; velY[0] = 0f; velZ[0] = 0f; state[0] = SandPbdSimulation.STATE_ON_STAGE
        }
        rippleSim.triggerKickImpulse(1.0f, 1.0f, bassPulseEnabled = true, bassPulseMode = SandBassPulseMode.RIPPLE, bassPulseStrength = 1.0f)
        assertTrue("Ripple mode pushes outward (+X)", rippleSim.velX[0] > 0.2f)

        // WAVE mode alternates horizontal direction on consecutive bass kicks
        val waveSim = SandPbdSimulation(maxGrains = 1).apply {
            setHeightField(DepthHeightField(side, flatHeights))
            posX[0] = 0f; posY[0] = 0f; posZ[0] = 0.5f * 0.25f * 0.58f + radius[0]
            velX[0] = 0f; velY[0] = 0f; velZ[0] = 0f; state[0] = SandPbdSimulation.STATE_ON_STAGE
        }
        waveSim.triggerKickImpulse(1.0f, 1.0f, bassPulseEnabled = true, bassPulseMode = SandBassPulseMode.WAVE, bassPulseStrength = 1.0f)
        val firstWaveVx = waveSim.velX[0]
        waveSim.velX[0] = 0f
        waveSim.triggerKickImpulse(1.0f, 1.0f, bassPulseEnabled = true, bassPulseMode = SandBassPulseMode.WAVE, bassPulseStrength = 1.0f)
        val secondWaveVx = waveSim.velX[0]
        assertTrue("Wave mode alternates sign ($firstWaveVx vs $secondWaveVx)", firstWaveVx * secondWaveVx < 0f)

        // SWIRL mode imparts tangential velocity perpendicular to radial vector
        val swirlSim = SandPbdSimulation(maxGrains = 1).apply {
            setHeightField(DepthHeightField(side, flatHeights))
            posX[0] = 0.5f; posY[0] = 0f; posZ[0] = 0.5f * 0.25f * 0.58f + radius[0]
            velX[0] = 0f; velY[0] = 0f; velZ[0] = 0f; state[0] = SandPbdSimulation.STATE_ON_STAGE
        }
        swirlSim.triggerKickImpulse(1.0f, 1.0f, bassPulseEnabled = true, bassPulseMode = SandBassPulseMode.SWIRL, bassPulseStrength = 1.0f)
        assertTrue("Swirl mode imparts strong tangential +Y velocity at (+0.5, 0)", swirlSim.velY[0] > 0.35f)
    }

    @Test
    fun smokeRandomEntranceCyclesEveryFourSecondsAndMorphsAroundObstacles() {
        val defaultCfg = VisualizerConfig()
        assertEquals("Default smoke opacity boosted to 80%", 0.80f, defaultCfg.smokePhysics.opacity, 0.001f)
        assertEquals("Default sand speed is 1.0x", 1.0f, defaultCfg.sandSpeed, 0.001f)
        assertEquals("Default sand bass pulse is off", false, defaultCfg.sandBassPulseEnabled)

        val solver = StableFluidSolver2D(width = 32, height = 64)
        val obsSide = 32
        val obstacle = FloatArray(obsSide * obsSide) { idx ->
            val x = idx % obsSide
            val y = idx / obsSide
            if (x in 11..20 && y in 11..20) 1.0f else 0.05f
        }
        solver.setObstacleField(obstacle, obsSide)
        val params = FireSmokeParams(
            mode = FluidSolverMode.SMOKE,
            sideOutflowOnly = false,
            amount = 0.85f,
            artRectUMin = 0.18f,
            artRectVMin = 0.16f,
            artRectUMax = 0.82f,
            artRectVMax = 0.84f
        )

        solver.step(0.025f, params)
        val startEdge = solver.smokeEntranceEdge
        // Step ~1.5s: still in first 4-second cycle, plume visible
        repeat(59) { solver.step(0.025f, params) }
        assertEquals("Entrance should stay constant before 4 seconds", 0, solver.smokeCycleCount)
        assertTrue("Smoke plume density must be clearly visible (${solver.primaryField.max()})", solver.primaryField.max() > 0.25f)

        // Step past 4.0s total (105 more steps * 0.025s = 2.625s -> total 4.125s)
        repeat(105) { solver.step(0.025f, params) }
        assertTrue("Smoke entrance should switch after 4 seconds (cycles=${solver.smokeCycleCount})", solver.smokeCycleCount >= 1)
        assertTrue("New entrance should switch to a different edge ($startEdge -> ${solver.smokeEntranceEdge})", solver.smokeEntranceEdge != startEdge)
    }
}
