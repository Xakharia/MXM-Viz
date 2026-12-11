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
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontFamily
import com.example.model.LyricFontSize
import com.example.model.LyricLine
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
import com.example.model.VideoMotionFrame
import com.example.ui.lyrics.buildTimedWordPairsForLine
import com.example.ui.lyrics.buildTimedWordsForLine
import com.example.ui.lyrics.computeCinemaLineTransform
import com.example.ui.lyrics.computeFittedSingleLineFontSp
import com.example.ui.lyrics.computeWordGapSpFactor
import com.example.ui.lyrics.computeWordWindowScalesAndGaps
import com.example.ui.lyrics.containsRtlScript
import com.example.ui.lyrics.resolveBigLyricColors
import com.example.ui.lyrics.selectCinemaPresetForLine
import com.example.ui.theme.toComposeFontFamily
import com.example.ui.visualizer.DepthAdaptiveQuality
import com.example.ui.visualizer.DepthFieldProcessor
import com.example.ui.visualizer.FireSparkSystem
import com.example.ui.visualizer.computeVideoFillTransform
import com.example.ui.visualizer.computeVideoMotionEstimate
import com.example.ui.visualizer.smoothAudioFrame
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class ExampleUnitTest {

    @Test
    fun visualizerCollectionHas21UniqueStylesAndFavoritesFilteringWorks() {
        val styles = VisualizerStyle.entries
        assertEquals(21, styles.size)
        assertEquals(21, styles.map { it.index }.distinct().size)
        assertEquals(VisualizerStyle.STEREO_LED_VERTICAL, styles[15])
        assertEquals(VisualizerStyle.STEREO_LED_HORIZONTAL, styles[16])
        assertEquals(VisualizerStyle.VFD_STEREO_VU, styles[17])
        assertEquals(VisualizerStyle.GOLD_WATTS_VU, styles[18])
        assertEquals(VisualizerStyle.VIDEO_BACKGROUND, styles[19])
        assertEquals(VisualizerStyle.DEPTH_STAGE, styles[20])
        assertEquals(VisualizerCategory.VIDEO, VisualizerStyle.VIDEO_BACKGROUND.category)
        assertEquals(VisualizerCategory.DEPTH, VisualizerStyle.DEPTH_STAGE.category)
        assertTrue(VisualizerStyle.VIDEO_BACKGROUND.isVideoBackground)
        assertTrue(VisualizerStyle.DEPTH_STAGE.isDepthStage)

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
            "ORBITAL_GYRO"
        )
        assertTrue(styles.none { it.name in removedNames })

        val cfgAll = VisualizerConfig(favoriteStyleIndices = setOf(2, 5, 18, 20), favoritesOnlyMode = false)
        assertEquals(21, cfgAll.displayableStyles().size)

        val cfgFavOnly = cfgAll.copy(favoritesOnlyMode = true)
        assertEquals(listOf(2, 5, 18, 20), cfgFavOnly.displayableStyles().map { it.index })

        val cfgEmptyFavFallback = VisualizerConfig(favoriteStyleIndices = emptySet(), favoritesOnlyMode = true)
        assertEquals(21, cfgEmptyFavFallback.displayableStyles().size)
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
        assertEquals(2, BUNDLED_VISUALIZER_VIDEOS.size)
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
        assertEquals(3, cfg.allAvailableVideos().size)
        assertEquals("My Neon Loop", cfg.activeVideo().title)

        val fallbackCfg = cfg.copy(selectedVideoId = "missing_id")
        assertEquals(BUNDLED_VISUALIZER_VIDEOS.first().id, fallbackCfg.activeVideo().id)
    }

    @Test
    fun fpsOptionsAndColorSchemesAreValid() {
        assertEquals(listOf(30, 60, 90), ALLOWED_FPS_OPTIONS)
        assertEquals(60, VisualizerConfig().targetFps)
        assertEquals(VisualizerColorScheme.ALBUM_ART, VisualizerConfig().colorScheme)
        assertTrue(VisualizerConfig().glowBlur > 0.5f)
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
        assertFalse(cfg.showBigVisualizerLyrics)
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
    fun twoWordCoupleGroupingUsesEvenAverageTimeAndSingleLineFitOnlyDecreases() {
        val line = LyricLine(timeMs = 1000L, text = "Dancing through neon lights tonight", endTimeMs = 7000L)
        val pairs = buildTimedWordPairsForLine(line, isSynced = true)
        assertEquals(4, pairs.size)
        assertEquals("Dancing through", pairs[0].text)
        assertEquals("through neon", pairs[1].text)
        assertEquals("neon lights", pairs[2].text)
        assertEquals("lights tonight", pairs[3].text)

        // 6000ms split evenly across 4 sliding 2-word steps => 1500ms each
        assertEquals(1000L, pairs[0].timeMs)
        assertEquals(2500L, pairs[0].endTimeMs)
        assertEquals(2500L, pairs[1].timeMs)
        assertEquals(4000L, pairs[1].endTimeMs)
        assertEquals(4000L, pairs[2].timeMs)
        assertEquals(5500L, pairs[2].endTimeMs)
        assertEquals(5500L, pairs[3].timeMs)
        assertEquals(7000L, pairs[3].endTimeMs)

        // Single-word line falls back cleanly to 1 step
        val singleWord = LyricLine(timeMs = 2000L, text = "Tonight", endTimeMs = 4000L)
        val singlePairs = buildTimedWordPairsForLine(singleWord, isSynced = true)
        assertEquals(1, singlePairs.size)
        assertEquals("Tonight", singlePairs[0].text)
        assertEquals(2000L, singlePairs[0].timeMs)
        assertEquals(4000L, singlePairs[0].endTimeMs)

        assertTrue(buildTimedWordPairsForLine(line, isSynced = false).isEmpty())

        // Pre-run single-line font fit: decreases to fit widest line, never increases above targetBaseSp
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
    fun threeWordFocusZoomLevelsAndDynamicOtherWordZoomOutFitWork() {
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

        // Gap multiplier scales cleanly with wordGapScale and gives active word extra breathing room
        val activeAdjGap = computeWordGapSpFactor(leftDist = 0, rightDist = 1, wordZoomEnabled = true, zoomLevel = WordZoomLevel.ZOOM_3X, wordGapScale = 1.5f)
        val farGap = computeWordGapSpFactor(leftDist = 2, rightDist = 3, wordZoomEnabled = true, zoomLevel = WordZoomLevel.ZOOM_3X, wordGapScale = 1.5f)
        assertTrue(activeAdjGap > farGap)

        // Narrow screen at 4x zoom + wide word gap forces OTHER words to zoom out so full line still fits
        val wordsPx = floatArrayOf(110f, 120f, 130f, 115f, 125f)
        val narrowWidthPx = 540f
        val plan = computeWordWindowScalesAndGaps(
            wordWidthsPx = wordsPx,
            maxWordHeightPx = 36f,
            activeIndex = 2,
            maxWidthPx = narrowWidthPx,
            maxHeightPx = 240f,
            fontSp = 28f,
            density = 1f,
            wordZoomEnabled = true,
            wordZoomLevel = WordZoomLevel.ZOOM_4X,
            wordGapScale = 2.0f
        )
        assertEquals(wordsPx.size, plan.scales.size)
        assertEquals(wordsPx.size - 1, plan.gapsPx.size)

        var totalFittedWidth = 0f
        for (i in wordsPx.indices) {
            totalFittedWidth += wordsPx[i] * plan.scales[i]
            if (i > 0) totalFittedWidth += plan.gapsPx[i - 1]
        }
        assertTrue(
            "Expected fitted total width ($totalFittedWidth) <= safe budget (${narrowWidthPx * 0.96f})",
            totalFittedWidth <= narrowWidthPx * 0.96f + 1f
        )
        // Other words zoomed out below resting inactiveScale while active word stayed prominent
        assertTrue(plan.scales[0] < WordZoomLevel.ZOOM_4X.inactiveScale)
        assertTrue(plan.scales[2] > plan.scales[1])
        assertTrue(plan.scales[2] > plan.scales[0])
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
    fun depthMeshMaterialsSparksAndAdaptivePerformanceScalingWorkCorrectly() {
        val cfg = VisualizerConfig()
        assertEquals(1.0f, cfg.depthStrength, 0.001f)
        assertEquals(DepthMaterial.SAND, cfg.depthMaterial)
        assertEquals(0.72f, cfg.smokeDensity, 0.001f)
        assertEquals(1.0f, cfg.drumSensitivity, 0.001f)

        assertEquals(DepthMaterial.WATER, DepthMaterial.SAND.next())
        assertEquals(DepthMaterial.FIRE, DepthMaterial.WATER.next())
        assertEquals(DepthMaterial.SMOKE, DepthMaterial.FIRE.next())
        assertEquals(DepthMaterial.SAND, DepthMaterial.SMOKE.next())

        // Fallback particle mesh generates 250x250 = 62,500 particles with center bias + blurred brightness
        val mesh = DepthFieldProcessor.buildParticleMesh(
            albumBitmap = null,
            primaryRgb = floatArrayOf(0f, 0.9f, 1f),
            secondaryRgb = floatArrayOf(0.5f, 0.25f, 1f),
            gridSide = DepthFieldProcessor.DEFAULT_GRID_SIDE
        )
        assertEquals(250, mesh.side)
        assertEquals(62_500, mesh.particleCount)
        assertEquals(DepthFieldProcessor.FLOATS_PER_VERTEX, mesh.floatsPerVertex)

        // Blurred luma + center bias gives center higher depth than dark outer corner
        val side = 32
        val luma = FloatArray(side * side) { idx ->
            val x = idx % side
            val y = idx / side
            if (x in 12..20 && y in 12..20) 1f else 0.1f
        }
        val depthMap = DepthFieldProcessor.estimateDepthFromLumaWithCenterBias(luma, side, blurRadius = 3)
        val centerDepth = depthMap[(side / 2) * side + (side / 2)]
        val cornerDepth = depthMap[0]
        assertTrue("Expected center depth ($centerDepth) > corner depth ($cornerDepth)", centerDepth > cornerDepth + 0.3f)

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

        // Section 5 Adaptive Quality drops particle count & smoke layer count on FPS drops, and recovers on smooth FPS
        val quality = DepthAdaptiveQuality()
        assertEquals(0, quality.qualityTier)
        assertEquals(62_500, quality.activeParticleCount(62_500))
        assertEquals(6, quality.activeSmokeLayers)

        // Simulate sustained slow frames (~22 FPS on 60 FPS target)
        repeat(150) {
            quality.recordFrame(frameIntervalMs = 45f, targetFps = 60)
        }
        assertEquals(3, quality.qualityTier)
        assertEquals(15_625, quality.activeParticleCount(62_500))
        assertEquals(2, quality.activeSmokeLayers)

        // Simulate sustained smooth 60 FPS frames -> steps back up cleanly to Tier 0
        repeat(800) {
            quality.recordFrame(frameIntervalMs = 16.5f, targetFps = 60)
        }
        assertEquals(0, quality.qualityTier)
        assertEquals(62_500, quality.activeParticleCount(62_500))
        assertEquals(6, quality.activeSmokeLayers)
    }
}
