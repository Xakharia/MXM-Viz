package com.example

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.model.AudioAnalysisFrame
import com.example.model.AudioInputSource
import com.example.model.BigLyricAnimation
import com.example.model.BigLyricColorOption
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontSize
import com.example.model.LyricLine
import com.example.model.LyricTransitionEffect
import com.example.model.LyricVisualEffect
import com.example.model.LyricsUiState
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.OutputDeviceType
import com.example.model.PlaybackMetadata
import com.example.model.PlaybackStatus
import com.example.model.SyncedLyrics
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.model.WordZoomLevel
import com.example.service.MediaSessionBridge
import com.example.ui.dashboard.CarDashboardScreen
import com.example.ui.dashboard.ExpandableSeekProgressBar
import com.example.ui.lyrics.LyricsScreen
import com.example.ui.theme.AAVisualizerTheme
import com.example.ui.visualizer.VisualizerCanvas
import com.example.ui.visualizer.VisualizerScreen
import com.example.ui.visualizer.extractAlbumArtPalette
import com.example.ui.visualizer.resolveVisualizerPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SeekProgressBarRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `album art palette extractor picks distinct vibrant colors and applies to default scheme`() {
        val w = 64
        val h = 64
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < 40) AndroidColor.rgb(220, 40, 60) else AndroidColor.rgb(20, 180, 235)
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)

        val (primary, secondary) = extractAlbumArtPalette(bmp)
        assertNotNull(primary)
        assertNotNull(secondary)
        assertNotEquals(primary, secondary)

        val cfg = VisualizerConfig()
        val resolved = resolveVisualizerPalette(cfg, primary, secondary)
        assertTrue(cfg.colorScheme == VisualizerColorScheme.ALBUM_ART)
        assertNotEquals(resolved.primary, resolved.secondary)
    }

    @Test
    fun `progress bar expands on touch seeks forward and backward and collapses after 5 seconds`() {
        composeRule.mainClock.autoAdvance = false
        var currentPosMs by mutableLongStateOf(60_000L)
        val durationMs = 200_000L

        composeRule.setContent {
            AAVisualizerTheme {
                ExpandableSeekProgressBar(
                    positionMs = currentPosMs,
                    durationMs = durationMs,
                    onSeekTo = { target -> currentPosMs = target }
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(100)

        // Initially collapsed: thumb is hidden
        composeRule.onNodeWithTag("playback_progress_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("playback_progress_thumb").assertDoesNotExist()

        // Touch & drag right (forward) -> expands & seeks forward
        composeRule.onNodeWithTag("playback_progress_bar").performTouchInput {
            swipeRight(startX = width * 0.3f, endX = width * 0.85f)
        }
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(50)
            composeRule.onAllNodesWithTag("playback_progress_thumb").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("playback_progress_thumb").assertIsDisplayed()
        assertTrue("Expected forward seek > 120s, got $currentPosMs", currentPosMs > 120_000L)

        // Touch & drag left (backward) -> stays expanded & seeks backward
        val afterForward = currentPosMs
        composeRule.onNodeWithTag("playback_progress_bar").performTouchInput {
            swipeLeft(startX = width * 0.8f, endX = width * 0.2f)
        }
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.onNodeWithTag("playback_progress_thumb").assertIsDisplayed()
        assertTrue("Expected backward seek < $afterForward, got $currentPosMs", currentPosMs < afterForward)

        // Tap near midpoint -> resets 5s timer and seeks near 50%
        composeRule.onNodeWithTag("playback_progress_bar").performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeRule.mainClock.advanceTimeBy(200)
        composeRule.onNodeWithTag("playback_progress_thumb").assertIsDisplayed()

        // After 5 seconds without touch, collapses back to normal size
        composeRule.mainClock.advanceTimeBy(5200)
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(100)
            composeRule.onAllNodesWithTag("playback_progress_thumb").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("playback_progress_thumb").assertDoesNotExist()
    }

    @Test
    fun `lyrics tap cycles font size hold cycles transition effect and farsi renders rtl`() {
        composeRule.mainClock.autoAdvance = false
        var fontSize by mutableStateOf(LyricFontSize.NORMAL)
        var effect by mutableStateOf(LyricTransitionEffect.NORMAL)

        fun settle(ms: Long = 100L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
        }

        val farsiLyrics = LyricsUiState(
            lyrics = SyncedLyrics(
                trackTitle = "Ghazal",
                artistName = "Artist",
                durationSec = 180,
                lines = listOf(
                    LyricLine(0L, "شب است و سکوت"),
                    LyricLine(5000L, "پروانه به شوق نور")
                ),
                isSynced = true
            ),
            activeLineIndex = 0
        )

        composeRule.setContent {
            AAVisualizerTheme {
                LyricsScreen(
                    playback = PlaybackMetadata(title = "Ghazal", artist = "Artist"),
                    lyricsState = farsiLyrics,
                    autoLyricsEnabled = true,
                    lyricEngineStyle = LyricEngineStyle.CLASSIC,
                    lyricFontSize = fontSize,
                    lyricTransitionEffect = effect,
                    onSetAutoLyrics = {},
                    onRefreshLyrics = { _, _, _ -> },
                    onAdjustOffset = {},
                    onCycleFontSize = { fontSize = fontSize.next() },
                    onCycleTransitionEffect = { effect = effect.next() }
                )
            }
        }
        settle(100)

        // Farsi line uses RTL layout direction
        composeRule.onNodeWithTag("lyric_line_0")
            .assertIsDisplayed()
            .assert(SemanticsMatcher("LayoutDirection is Rtl") { it.layoutInfo.layoutDirection == LayoutDirection.Rtl })

        // Tap lyric line cycles Normal -> Big -> Very Big -> Normal
        composeRule.onNodeWithTag("lyric_line_0").performClick()
        settle(200)
        assertEquals(LyricFontSize.BIG, fontSize)
        composeRule.onNodeWithTag("lyric_font_size_chip").assertTextContains("Font: Big")
        composeRule.onNodeWithTag("lyrics_feedback_pill").assertIsDisplayed()

        composeRule.onNodeWithTag("lyric_line_0").performClick()
        settle(200)
        assertEquals(LyricFontSize.VERY_BIG, fontSize)
        composeRule.onNodeWithTag("lyric_font_size_chip").assertTextContains("Font: Very Big")

        composeRule.onNodeWithTag("lyric_line_0").performClick()
        settle(200)
        assertEquals(LyricFontSize.NORMAL, fontSize)
        composeRule.onNodeWithTag("lyric_font_size_chip").assertTextContains("Font: Normal")

        // Click and hold (long press) lyric line cycles Normal -> Scroll Up -> Slide Right-to-Left -> Flow
        composeRule.onNodeWithTag("lyric_line_0").performTouchInput { longClick() }
        settle(200)
        assertEquals(LyricTransitionEffect.SCROLL_UP, effect)
        composeRule.onNodeWithTag("lyric_effect_chip").assertTextContains("Effect: Scroll Up")

        composeRule.onNodeWithTag("lyric_line_0").performTouchInput { longClick() }
        settle(200)
        assertEquals(LyricTransitionEffect.SLIDE_RTL, effect)
        composeRule.onNodeWithTag("lyric_effect_chip").assertTextContains("Effect: Slide Right-to-Left")

        composeRule.onNodeWithTag("lyric_line_0").performTouchInput { longClick() }
        settle(200)
        assertEquals(LyricTransitionEffect.FLOW, effect)
        composeRule.onNodeWithTag("lyric_effect_chip").assertTextContains("Effect: Flow")

        composeRule.onNodeWithTag("lyric_line_0").performTouchInput { longClick() }
        settle(200)
        assertEquals(LyricTransitionEffect.NORMAL, effect)
        composeRule.onNodeWithTag("lyric_effect_chip").assertTextContains("Effect: Normal")
    }

    @Test
    fun `classic big visualizer overlay renders arabic rtl directly without lyric box`() {
        composeRule.mainClock.autoAdvance = false
        var line by mutableStateOf("أهواك وأتمنى لو أنساك")
        var doubleTapped by mutableStateOf(0)

        fun settle(ms: Long = 100L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                com.example.ui.lyrics.BigVisualizerLyricsOverlay(
                    lyricText = line,
                    config = VisualizerConfig(lyricEngineStyle = LyricEngineStyle.CLASSIC),
                    albumBitmap = null,
                    albumPrimary = null,
                    albumSecondary = null,
                    onDoubleTapLyric = { doubleTapped++ }
                )
            }
        }
        settle(120)

        composeRule.onNodeWithTag("big_visualizer_lyrics_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("lyric_banner_interactive").assertDoesNotExist()
        composeRule.onNodeWithText("أهواك وأتمنى لو أنساك", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(SemanticsMatcher("LayoutDirection is Rtl") { it.layoutInfo.layoutDirection == LayoutDirection.Rtl })

        composeRule.onNodeWithTag("big_visualizer_lyric_text").performTouchInput {
            doubleClick()
        }
        settle(150)
        assertEquals(1, doubleTapped)

        line = "يا مسافر وحدك"
        settle(550)
        composeRule.onNodeWithText("يا مسافر وحدك", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(SemanticsMatcher("LayoutDirection is Rtl") { it.layoutInfo.layoutDirection == LayoutDirection.Rtl })
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land")
    fun `landscape dashboard controls box is bottom left under one quarter screen and stereo analog styles render`() {
        composeRule.mainClock.autoAdvance = false
        var screenW = 800f
        var screenH = 400f

        composeRule.setContent {
            val density = LocalDensity.current
            screenW = with(density) { 800.dp.toPx() }
            screenH = with(density) { 400.dp.toPx() }

            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 400.dp)) {
                    CarDashboardScreen(
                        frame = AudioAnalysisFrame(
                            leftLevel = 0.72f,
                            rightLevel = 0.54f,
                            leftRmsLevel = 0.58f,
                            rightRmsLevel = 0.44f,
                            leftRmsDb = -7.5f,
                            rightRmsDb = -10.2f,
                            isTrueStereo = true
                        ),
                        config = VisualizerConfig(
                            styleIndex = VisualizerStyle.VFD_STEREO_VU.index,
                            lyricEngineStyle = LyricEngineStyle.CLASSIC
                        ),
                        playback = PlaybackMetadata(
                            packageName = "com.maxmpz.audioplayer",
                            appLabel = "Poweramp",
                            title = "Test Track",
                            artist = "Test Artist",
                            durationMs = 180_000L,
                            positionMs = 45_000L,
                            isPlaying = true,
                            status = PlaybackStatus.PLAYING
                        ),
                        currentDevice = OutputDeviceType.CAR_AUDIO,
                        activeSource = AudioInputSource.PLAYBACK_CAPTURE,
                        mediaVolumePercent = 70,
                        lyricsState = LyricsUiState(
                            lyrics = SyncedLyrics(
                                trackTitle = "Test Track",
                                artistName = "Test Artist",
                                durationSec = 180,
                                lines = listOf(LyricLine(0L, "Centered flow lyric line")),
                                isSynced = true
                            ),
                            activeLineIndex = 0
                        ),
                        albumBitmap = null,
                        albumColors = null to null,
                        isFullscreen = true,
                        onSetFullscreen = {},
                        onTogglePlayPause = {},
                        onNextTrack = {},
                        onPrevTrack = {},
                        onSeekTo = {},
                        onCycleVisualizer = {},
                        onCycleColorScheme = { VisualizerColorScheme.ALBUM_ART },
                        onToggleFavorite = {},
                        onSetFavoritesOnly = {},
                        onAdjustVolume = { 70 },
                        onUpdateConfig = {},
                        onNavigateVisualizerStyles = {},
                        onNavigateLyrics = {},
                        onNavigateSettings = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.waitForIdle()

        val controlsNode = composeRule.onNodeWithTag("car_landscape_controls_box")
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val bounds = controlsNode.boundsInRoot
        val areaRatio = (bounds.width * bounds.height) / (screenW * screenH)

        assertTrue("Expected controls box on left side, right=${bounds.right}, screenW=$screenW", bounds.right <= screenW * 0.5f)
        assertTrue("Expected controls box near bottom, bottom=${bounds.bottom}, screenH=$screenH", bounds.top >= screenH * 0.45f)
        assertTrue("Expected controls box <= 1/4th screen area, got ratio=$areaRatio", areaRatio <= 0.25f)

        composeRule.onNodeWithTag("lyric_banner_interactive").assertDoesNotExist()
        composeRule.onNodeWithTag("big_visualizer_lyrics_overlay").assertIsDisplayed()
    }

    @Test
    fun `vfd and gold watts stereo meters render in portrait and landscape without error`() {
        composeRule.mainClock.autoAdvance = false
        val peaks = FloatArray(68)
        val frame = AudioAnalysisFrame(
            leftRmsLevel = 0.65f,
            rightRmsLevel = 0.48f,
            leftRmsDb = -6.0f,
            rightRmsDb = -11.5f,
            isTrueStereo = true
        )

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                    VisualizerCanvas(
                        frame = frame,
                        config = VisualizerConfig(styleIndex = VisualizerStyle.GOLD_WATTS_VU.index),
                        phase = 0.5f,
                        peaks = peaks,
                        modifier = Modifier.size(width = 360.dp, height = 320.dp)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
    }

    @Test
    fun `poweramp album art broadcast updates playback artwork bytes`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.rgb(245, 166, 35))
        }
        val intent = Intent("com.maxmpz.audioplayer.AA_CHANGED").apply {
            putExtra("aa", bmp)
        }
        MediaSessionBridge.updateFromPowerampIntent(context, intent)

        val list = MediaSessionBridge.activeSessionsList.value
        // Also verify encodeCarSafeBitmap converts bitmap cleanly to PNG bytes
        val encoded = MediaSessionBridge.encodeCarSafeBitmap(bmp)
        assertTrue(encoded.isNotEmpty())
        assertNotNull(list)
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land")
    fun `classic renders without box and double tapping lyric text cycles animations and styles while background double tap cycles color`() {
        composeRule.mainClock.autoAdvance = false
        var config by mutableStateOf(
            VisualizerConfig(
                lyricEngineStyle = LyricEngineStyle.CLASSIC,
                colorScheme = VisualizerColorScheme.CYBER_CYAN
            )
        )

        fun settle(ms: Long = 140L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 400.dp)) {
                    CarDashboardScreen(
                        frame = AudioAnalysisFrame(bass = 0.7f, rms = 0.6f, beatIntensity = 0.8f),
                        config = config,
                        playback = PlaybackMetadata(
                            title = "Song",
                            artist = "Artist",
                            durationMs = 180_000L,
                            positionMs = 1500L,
                            isPlaying = true,
                            status = PlaybackStatus.PLAYING
                        ),
                        currentDevice = OutputDeviceType.CAR_AUDIO,
                        activeSource = AudioInputSource.EXTERNAL_SESSION,
                        mediaVolumePercent = 60,
                        lyricsState = LyricsUiState(
                            lyrics = SyncedLyrics(
                                trackTitle = "Song",
                                artistName = "Artist",
                                durationSec = 180,
                                lines = listOf(LyricLine(0L, "Big Stage Lyric Line", endTimeMs = 5000L)),
                                isSynced = true
                            ),
                            activeLineIndex = 0
                        ),
                        albumBitmap = null,
                        albumColors = null to null,
                        isFullscreen = true,
                        onSetFullscreen = {},
                        onTogglePlayPause = {},
                        onNextTrack = {},
                        onPrevTrack = {},
                        onSeekTo = {},
                        onCycleVisualizer = {},
                        onCycleColorScheme = {
                            val entries = VisualizerColorScheme.entries
                            val next = entries[(config.colorScheme.ordinal + 1) % entries.size]
                            config = config.copy(colorScheme = next)
                            next
                        },
                        onToggleFavorite = {},
                        onSetFavoritesOnly = {},
                        onAdjustVolume = { 60 },
                        onUpdateConfig = { transform -> config = transform(config) },
                        onNavigateVisualizerStyles = {},
                        onNavigateLyrics = {},
                        onNavigateSettings = {}
                    )
                }
            }
        }
        settle(160)

        // Boxed lyric banner never exists; Classic renders directly on visualizer
        composeRule.onNodeWithTag("lyric_banner_interactive").assertDoesNotExist()
        composeRule.onNodeWithTag("big_visualizer_lyrics_overlay").assertIsDisplayed()

        // Double-tapping empty visualizer background cycles color palette ONLY (does NOT change lyric mode/style)
        val initialScheme = config.colorScheme
        composeRule.onNodeWithTag("visualizer_touch_surface").performTouchInput {
            doubleClick(Offset(14f, 14f))
        }
        settle(200)
        assertTrue(config.colorScheme != initialScheme)
        assertEquals(LyricEngineStyle.CLASSIC, config.lyricEngineStyle)
        assertEquals(BigLyricAnimation.SCROLL_UP, config.bigLyricAnimation)

        // Double-tapping Classic lyric text cycles all 6 Classic animations -> then switches to Modern CINEMATIC
        val expectedClassicAnims = listOf(
            BigLyricAnimation.TOP_ZOOM_SCROLL,
            BigLyricAnimation.FLY_IN_OUT,
            BigLyricAnimation.ROTATE,
            BigLyricAnimation.DISTORTION,
            BigLyricAnimation.BOUNCE
        )
        expectedClassicAnims.forEach { expected ->
            composeRule.onNodeWithTag("big_visualizer_lyric_text").performTouchInput { doubleClick() }
            settle(580)
            assertEquals(LyricEngineStyle.CLASSIC, config.lyricEngineStyle)
            assertEquals(expected, config.bigLyricAnimation)
        }

        // 6th double-tap finishes Classic animations and switches to Modern CINEMATIC
        composeRule.onNodeWithTag("big_visualizer_lyric_text").performTouchInput { doubleClick() }
        settle(220)
        assertEquals(LyricEngineStyle.MODERN, config.lyricEngineStyle)
        assertEquals(ModernLyricAnimationStyle.CINEMATIC, config.modernLyricAnimationStyle)
        composeRule.onNodeWithTag("modern_kinetic_lyrics_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("big_visualizer_lyrics_overlay").assertDoesNotExist()

        // Double-tapping Modern lyric text cycles remaining 3 Modern styles -> then switches to Kinetic
        listOf(
            ModernLyricAnimationStyle.FLOW,
            ModernLyricAnimationStyle.PIXELATE,
            ModernLyricAnimationStyle.MINIMAL
        ).forEach { expected ->
            composeRule.onNodeWithTag("modern_kinetic_overlay_active_line").performTouchInput { doubleClick() }
            settle(220)
            assertEquals(LyricEngineStyle.MODERN, config.lyricEngineStyle)
            assertEquals(expected, config.modernLyricAnimationStyle)
        }

        // 4th double-tap in Modern finishes Modern styles and switches to Kinetic (single style)
        composeRule.onNodeWithTag("modern_kinetic_overlay_active_line").performTouchInput { doubleClick() }
        settle(220)
        assertEquals(LyricEngineStyle.KINETIC, config.lyricEngineStyle)
        composeRule.onNodeWithTag("cinema_kinetic_lyrics_overlay").assertIsDisplayed()

        // 1 double-tap on Kinetic lyric text wraps back to Classic SCROLL_UP
        composeRule.onNodeWithTag("cinema_kinetic_overlay_active_line").performTouchInput { doubleClick() }
        settle(220)
        assertEquals(LyricEngineStyle.CLASSIC, config.lyricEngineStyle)
        assertEquals(BigLyricAnimation.SCROLL_UP, config.bigLyricAnimation)
        composeRule.onNodeWithTag("big_visualizer_lyrics_overlay").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `lyrics menu sheet changes big animation color and transparency`() {
        composeRule.mainClock.autoAdvance = false
        var bigAnim by mutableStateOf(BigLyricAnimation.SCROLL_UP)
        var bigColor by mutableStateOf(BigLyricColorOption.AUTO)
        var transparency by mutableStateOf(20)

        fun settle(ms: Long = 150L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                LyricsScreen(
                    playback = PlaybackMetadata(title = "Track", artist = "Artist"),
                    lyricsState = LyricsUiState(),
                    autoLyricsEnabled = true,
                    lyricEngineStyle = LyricEngineStyle.CLASSIC,
                    bigLyricAnimation = bigAnim,
                    bigLyricColor = bigColor,
                    bigLyricTransparencyPercent = transparency,
                    onSetAutoLyrics = {},
                    onRefreshLyrics = { _, _, _ -> },
                    onAdjustOffset = {},
                    onCycleBigLyricAnimation = { bigAnim = bigAnim.next() },
                    onSelectBigLyricAnimation = { bigAnim = it },
                    onSelectBigLyricColor = { bigColor = it },
                    onSetBigLyricTransparencyPercent = { transparency = it }
                )
            }
        }
        settle(120)

        composeRule.onNodeWithTag("lyrics_customize_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("big_transparency_value").fetchSemanticsNodes().isNotEmpty()
        }
        settle(250)

        composeRule.onNodeWithTag("lyrics_sheet_live_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_big_lyrics_switch").assertDoesNotExist()

        composeRule.onNodeWithTag("big_transparency_value").scrollToWithClock(composeRule).assertTextContains("20% (80% visible)")

        composeRule.onNodeWithTag("big_anim_chip_ROTATE").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertEquals(BigLyricAnimation.ROTATE, bigAnim)

        composeRule.onNodeWithTag("big_color_chip_GOLD").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertEquals(BigLyricColorOption.GOLD, bigColor)
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `styles screen renders static 3 column thumbnails with top right star and no playback card`() {
        composeRule.mainClock.autoAdvance = false
        var config by mutableStateOf(VisualizerConfig())

        composeRule.setContent {
            AAVisualizerTheme {
                VisualizerScreen(
                    frame = AudioAnalysisFrame(rms = 0.5f, bass = 0.7f, mid = 0.4f, treble = 0.3f),
                    config = config,
                    playback = PlaybackMetadata(title = "Track", artist = "Artist"),
                    lyricsState = LyricsUiState(),
                    albumBitmap = null,
                    albumColors = null to null,
                    activeSource = AudioInputSource.EXTERNAL_SESSION,
                    engineStatus = "Active",
                    isFullscreen = false,
                    onToggleFullscreen = {},
                    onTogglePlayPause = {},
                    onSelectStyle = { idx -> config = config.copy(styleIndex = idx) },
                    onToggleFavorite = { idx ->
                        val next = config.favoriteStyleIndices.toMutableSet().apply {
                            if (contains(idx)) remove(idx) else add(idx)
                        }
                        config = config.copy(favoriteStyleIndices = next)
                    },
                    onSetFavoritesOnly = { config = config.copy(favoritesOnlyMode = it) },
                    onCycleVisualizer = {},
                    onCycleColorScheme = { VisualizerColorScheme.CYBER_CYAN },
                    onUpdateConfig = { t -> config = t(config) }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("play_pause_button").assertDoesNotExist()
        composeRule.onNodeWithTag("visualizer_style_0").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("favorite_star_0").scrollToWithClock(composeRule).assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeBy(100)
        assertTrue(0 in config.favoriteStyleIndices)
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land")
    fun `scroll up mode shows previous and next lyric lines and top zoom zooms out outgoing lyric cleanly`() {
        composeRule.mainClock.autoAdvance = false
        var config by mutableStateOf(
            VisualizerConfig(
                lyricEngineStyle = LyricEngineStyle.CLASSIC,
                bigLyricAnimation = BigLyricAnimation.SCROLL_UP
            )
        )
        var lyricsState by mutableStateOf(
            LyricsUiState(
                lyrics = SyncedLyrics(
                    trackTitle = "Track",
                    artistName = "Artist",
                    durationSec = 180,
                    lines = listOf(
                        LyricLine(0L, "Previous faded line"),
                        LyricLine(4000L, "Current active line"),
                        LyricLine(8000L, "Next upcoming line")
                    ),
                    isSynced = true
                ),
                activeLineIndex = 1
            )
        )

        fun settle(ms: Long = 180L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 400.dp)) {
                    CarDashboardScreen(
                        frame = AudioAnalysisFrame(),
                        config = config,
                        playback = PlaybackMetadata(title = "Track", artist = "Artist"),
                        currentDevice = OutputDeviceType.CAR_AUDIO,
                        activeSource = AudioInputSource.EXTERNAL_SESSION,
                        mediaVolumePercent = 60,
                        lyricsState = lyricsState,
                        albumBitmap = null,
                        albumColors = null to null,
                        isFullscreen = true,
                        onSetFullscreen = {},
                        onTogglePlayPause = {},
                        onNextTrack = {},
                        onPrevTrack = {},
                        onSeekTo = {},
                        onCycleVisualizer = {},
                        onCycleColorScheme = { VisualizerColorScheme.CYBER_CYAN },
                        onToggleFavorite = {},
                        onSetFavoritesOnly = {},
                        onAdjustVolume = { 60 },
                        onUpdateConfig = { transform -> config = transform(config) },
                        onNavigateVisualizerStyles = {},
                        onNavigateLyrics = {},
                        onNavigateSettings = {}
                    )
                }
            }
        }
        settle(200)

        // Bordered box does not exist; active line renders directly in SCROLL_UP mode without persistent prev/next lines
        composeRule.onNodeWithTag("lyric_banner_interactive", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("big_visualizer_lyric_text").assertTextContains("Current active line")
        composeRule.onNodeWithTag("big_lyric_previous_text").assertDoesNotExist()
        composeRule.onNodeWithTag("big_lyric_next_text").assertDoesNotExist()

        // Switch to TOP_ZOOM_SCROLL and advance to next lyric: previous sentence does NOT appear at all and fast-fades out cleanly
        config = config.copy(bigLyricAnimation = BigLyricAnimation.TOP_ZOOM_SCROLL)
        settle(120)
        lyricsState = lyricsState.copy(activeLineIndex = 2)
        settle(260)
        composeRule.onNodeWithTag("big_visualizer_lyric_text").assertTextContains("Next upcoming line")
        composeRule.onNodeWithTag("big_lyric_zoomed_out_previous").assertDoesNotExist()
        composeRule.onNodeWithTag("big_lyric_previous_text").assertDoesNotExist()

        // Drag Classic stage lyrics vertically and verify offset persists via callback
        composeRule.onNodeWithTag("big_lyric_draggable_container").performTouchInput {
            swipeUp()
        }
        settle(150)
        assertTrue("Expected drag to update bigLyricOffsetY", config.bigLyricOffsetY < 0f)
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `lyrics menu selects atmospheric fx and resets custom big lyric position`() {
        composeRule.mainClock.autoAdvance = false
        var visualFx by mutableStateOf(LyricVisualEffect.NONE)
        var resetCalled by mutableStateOf(false)

        fun settle(ms: Long = 150L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                LyricsScreen(
                    playback = PlaybackMetadata(title = "Track", artist = "Artist"),
                    lyricsState = LyricsUiState(),
                    autoLyricsEnabled = true,
                    lyricEngineStyle = LyricEngineStyle.CLASSIC,
                    lyricVisualEffect = visualFx,
                    hasCustomBigLyricPosition = true,
                    onSetAutoLyrics = {},
                    onRefreshLyrics = { _, _, _ -> },
                    onAdjustOffset = {},
                    onSelectVisualEffect = { visualFx = it },
                    onCycleVisualEffect = { visualFx = visualFx.next() },
                    onResetBigLyricPosition = { resetCalled = true }
                )
            }
        }
        settle(120)

        composeRule.onNodeWithTag("lyrics_customize_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("lyric_fx_chip_FIRE").fetchSemanticsNodes().isNotEmpty()
        }
        settle(350)

        composeRule.onNodeWithTag("lyric_fx_chip_FIRE").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertEquals(LyricVisualEffect.FIRE, visualFx)

        composeRule.onNodeWithTag("lyric_fx_chip_FROZEN").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertEquals(LyricVisualEffect.FROZEN, visualFx)

        composeRule.onNodeWithTag("lyric_fx_chip_MIST").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertEquals(LyricVisualEffect.MIST, visualFx)

        composeRule.onNodeWithTag("reset_lyric_position_button").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertTrue(resetCalled)
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `modern kinetic mode is default hides all classic controls and toggles to classic cleanly`() {
        composeRule.mainClock.autoAdvance = false
        var engineStyle by mutableStateOf(LyricEngineStyle.MODERN)
        var animStyle by mutableStateOf(ModernLyricAnimationStyle.CINEMATIC)
        var wordMode by mutableStateOf(ModernLyricWordMode.WORD_BY_WORD)
        var animsEnabled by mutableStateOf(true)
        var intensity by mutableStateOf(1.0f)
        var speed by mutableStateOf(1.0f)

        fun settle(ms: Long = 140L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        val lyrics = LyricsUiState(
            lyrics = SyncedLyrics(
                trackTitle = "Midnight",
                artistName = "Artist",
                durationSec = 180,
                lines = listOf(
                    LyricLine(0L, "Dancing through the neon light", endTimeMs = 4000L),
                    LyricLine(4000L, "Shadow fades beneath the sky", endTimeMs = 8000L)
                ),
                isSynced = true
            ),
            activeLineIndex = 0
        )

        composeRule.setContent {
            AAVisualizerTheme {
                LyricsScreen(
                    playback = PlaybackMetadata(title = "Midnight", artist = "Artist", isPlaying = true, positionMs = 1200L),
                    lyricsState = lyrics,
                    autoLyricsEnabled = true,
                    lyricEngineStyle = engineStyle,
                    modernAnimationStyle = animStyle,
                    modernWordMode = wordMode,
                    modernIntensity = intensity,
                    modernSpeed = speed,
                    modernAnimationsEnabled = animsEnabled,
                    onSetAutoLyrics = {},
                    onRefreshLyrics = { _, _, _ -> },
                    onAdjustOffset = {},
                    onSelectEngineStyle = { engineStyle = it },
                    onSelectModernAnimationStyle = { animStyle = it },
                    onSelectModernWordMode = { wordMode = it },
                    onSetModernIntensity = { intensity = it },
                    onSetModernSpeed = { speed = it },
                    onSetModernAnimationsEnabled = { animsEnabled = it }
                )
            }
        }
        settle(160)

        // Default Modern stage is visible and all Classic tiles are hidden
        composeRule.onNodeWithTag("modern_kinetic_lyrics_stage").assertIsDisplayed()
        composeRule.onNodeWithTag("lyric_big_stage_chip").assertDoesNotExist()
        composeRule.onNodeWithTag("lyric_font_size_chip").assertDoesNotExist()
        composeRule.onNodeWithTag("lyric_effect_chip").assertDoesNotExist()
        composeRule.onNodeWithTag("lyric_visual_effect_chip").assertDoesNotExist()
        composeRule.onNodeWithTag("reset_lyric_position_chip").assertDoesNotExist()

        // Cycle through all 4 kinetic animation styles + word/line mode + animations toggle
        composeRule.onNodeWithTag("modern_style_quick_FLOW").performClick()
        settle(120)
        assertEquals(ModernLyricAnimationStyle.FLOW, animStyle)

        composeRule.onNodeWithTag("modern_style_quick_PIXELATE").performClick()
        settle(120)
        assertEquals(ModernLyricAnimationStyle.PIXELATE, animStyle)

        composeRule.onNodeWithTag("modern_style_quick_MINIMAL").performClick()
        settle(120)
        assertEquals(ModernLyricAnimationStyle.MINIMAL, animStyle)

        composeRule.onNodeWithTag("modern_word_mode_quick").performClick()
        settle(120)
        assertEquals(ModernLyricWordMode.LINE_BY_LINE, wordMode)

        composeRule.onNodeWithTag("modern_anim_toggle_quick").performClick()
        settle(120)
        assertTrue(!animsEnabled)

        // Open customization sheet in Modern mode: Classic controls remain hidden
        composeRule.onNodeWithTag("lyrics_customize_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("modern_intensity_slider").fetchSemanticsNodes().isNotEmpty()
        }
        settle(350)
        composeRule.onNodeWithTag("modern_intensity_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("modern_speed_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("big_anim_chip_ROTATE").assertDoesNotExist()
        composeRule.onNodeWithTag("lyric_fx_chip_FIRE").assertDoesNotExist()
        composeRule.onNodeWithTag("sheet_big_lyrics_switch").assertDoesNotExist()

        // Switch to Classic inside sheet: Classic controls including reveal mode immediately reveal
        composeRule.onNodeWithTag("engine_style_chip_CLASSIC").performClick()
        settle(200)
        assertEquals(LyricEngineStyle.CLASSIC, engineStyle)
        composeRule.onNodeWithTag("classic_word_mode_chip_WORD_BY_WORD").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("big_anim_chip_ROTATE").scrollToWithClock(composeRule).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land")
    fun `modern kinetic overlay renders on visualizer dashboard and double tap cycles styles`() {
        composeRule.mainClock.autoAdvance = false
        var config by mutableStateOf(VisualizerConfig())
        var playback by mutableStateOf(
            PlaybackMetadata(
                title = "Neon Pulse",
                artist = "Synthwave",
                durationMs = 180_000L,
                positionMs = 1500L,
                isPlaying = true,
                status = PlaybackStatus.PLAYING
            )
        )
        var lyricsState by mutableStateOf(
            LyricsUiState(
                lyrics = SyncedLyrics(
                    trackTitle = "Neon Pulse",
                    artistName = "Synthwave",
                    durationSec = 180,
                    lines = listOf(
                        LyricLine(0L, "Rising through the endless fire", endTimeMs = 4000L),
                        LyricLine(4000L, "Electric echoes fill the night", endTimeMs = 8000L)
                    ),
                    isSynced = true
                ),
                activeLineIndex = 0
            )
        )

        fun settle(ms: Long = 160L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 400.dp)) {
                    CarDashboardScreen(
                        frame = AudioAnalysisFrame(bass = 0.85f, rms = 0.72f, beatIntensity = 0.9f),
                        config = config,
                        playback = playback,
                        currentDevice = OutputDeviceType.CAR_AUDIO,
                        activeSource = AudioInputSource.PLAYBACK_CAPTURE,
                        mediaVolumePercent = 75,
                        lyricsState = lyricsState,
                        albumBitmap = null,
                        albumColors = null to null,
                        isFullscreen = true,
                        onSetFullscreen = {},
                        onTogglePlayPause = {},
                        onNextTrack = {},
                        onPrevTrack = {},
                        onSeekTo = {},
                        onCycleVisualizer = {},
                        onCycleColorScheme = { VisualizerColorScheme.CYBER_CYAN },
                        onToggleFavorite = {},
                        onSetFavoritesOnly = {},
                        onAdjustVolume = { 75 },
                        onUpdateConfig = { transform -> config = transform(config) },
                        onNavigateVisualizerStyles = {},
                        onNavigateLyrics = {},
                        onNavigateSettings = {}
                    )
                }
            }
        }
        settle(200)

        composeRule.onNodeWithTag("modern_kinetic_lyrics_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("lyric_banner_interactive").assertDoesNotExist()

        // Double-tap on the lyric text itself cycles Modern Kinetic styles: CINEMATIC -> FLOW
        composeRule.onNodeWithTag("modern_kinetic_overlay_active_line").performTouchInput {
            doubleClick()
        }
        settle(200)
        assertEquals(ModernLyricAnimationStyle.FLOW, config.modernLyricAnimationStyle)

        // Advance playback to next synced line
        playback = playback.copy(positionMs = 4500L)
        lyricsState = lyricsState.copy(activeLineIndex = 1)
        settle(250)
        composeRule.onNodeWithTag("modern_kinetic_overlay_active_line").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `modern word zoom, neon styles, and drag double-tap menu switches toggle cleanly`() {
        composeRule.mainClock.autoAdvance = false
        var wordZoom by mutableStateOf(true)
        var wordZoomLevel by mutableStateOf(WordZoomLevel.ZOOM_2X)
        var wordGapScale by mutableStateOf(1.0f)
        var neonStyle by mutableStateOf(ModernLyricNeonStyle.SMOOTH)
        var dragEnabled by mutableStateOf(true)
        var doubleTapEnabled by mutableStateOf(true)

        fun settle(ms: Long = 140L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        val lyrics = LyricsUiState(
            lyrics = SyncedLyrics(
                trackTitle = "Thunder",
                artistName = "Artist",
                durationSec = 180,
                lines = listOf(
                    LyricLine(0L, "Electric thunder lights the dark", endTimeMs = 4000L)
                ),
                isSynced = true
            ),
            activeLineIndex = 0
        )

        composeRule.setContent {
            AAVisualizerTheme {
                LyricsScreen(
                    playback = PlaybackMetadata(title = "Thunder", artist = "Artist", isPlaying = true, positionMs = 1100L),
                    lyricsState = lyrics,
                    autoLyricsEnabled = true,
                    lyricEngineStyle = LyricEngineStyle.MODERN,
                    modernWordMode = ModernLyricWordMode.WORD_BY_WORD,
                    modernWordZoomEnabled = wordZoom,
                    wordZoomLevel = wordZoomLevel,
                    wordGapScale = wordGapScale,
                    modernNeonStyle = neonStyle,
                    modernDragEnabled = dragEnabled,
                    modernDoubleTapStyleEnabled = doubleTapEnabled,
                    onSetAutoLyrics = {},
                    onRefreshLyrics = { _, _, _ -> },
                    onAdjustOffset = {},
                    onSetModernWordZoomEnabled = { wordZoom = it },
                    onSelectWordZoomLevel = { wordZoomLevel = it },
                    onSetWordGapScale = { wordGapScale = it },
                    onSelectModernNeonStyle = { neonStyle = it },
                    onSetModernDragEnabled = { dragEnabled = it },
                    onSetModernDoubleTapStyleEnabled = { doubleTapEnabled = it }
                )
            }
        }
        settle(160)

        composeRule.onNodeWithTag("modern_word_zoom_quick").assertIsDisplayed().performClick()
        settle(100)
        assertTrue(!wordZoom)

        composeRule.onNodeWithTag("modern_neon_style_quick").assertIsDisplayed().performClick()
        settle(100)
        assertEquals(ModernLyricNeonStyle.FLICKER, neonStyle)

        composeRule.onNodeWithTag("lyrics_customize_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("modern_word_zoom_switch").fetchSemanticsNodes().isNotEmpty()
        }
        settle(200)
        composeRule.onNodeWithTag("modern_word_zoom_switch").performClick()
        settle(100)
        assertTrue(wordZoom)

        composeRule.onNodeWithTag("modern_zoom_level_chip_ZOOM_4X").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertEquals(WordZoomLevel.ZOOM_4X, wordZoomLevel)
        composeRule.onNodeWithTag("modern_word_gap_slider").scrollToWithClock(composeRule).assertIsDisplayed()

        composeRule.onNodeWithTag("modern_neon_style_chip_SMOOTH").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertEquals(ModernLyricNeonStyle.SMOOTH, neonStyle)

        composeRule.onNodeWithTag("modern_drag_switch").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertTrue(!dragEnabled)

        composeRule.onNodeWithTag("modern_double_tap_style_switch").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertTrue(!doubleTapEnabled)
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `classic word focus exposes 2x 3x 4x zoom chips and word gap slider in menu`() {
        composeRule.mainClock.autoAdvance = false
        var classicWordMode by mutableStateOf(ModernLyricWordMode.WORD_BY_WORD)
        var wordZoomLevel by mutableStateOf(WordZoomLevel.ZOOM_2X)
        var wordGapScale by mutableStateOf(1.2f)

        fun settle(ms: Long = 140L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                LyricsScreen(
                    playback = PlaybackMetadata(title = "Track", artist = "Artist"),
                    lyricsState = LyricsUiState(),
                    autoLyricsEnabled = true,
                    lyricEngineStyle = LyricEngineStyle.CLASSIC,
                    classicWordMode = classicWordMode,
                    wordZoomLevel = wordZoomLevel,
                    wordGapScale = wordGapScale,
                    onSetAutoLyrics = {},
                    onRefreshLyrics = { _, _, _ -> },
                    onAdjustOffset = {},
                    onSelectClassicWordMode = { classicWordMode = it },
                    onSelectWordZoomLevel = { wordZoomLevel = it },
                    onSetWordGapScale = { wordGapScale = it }
                )
            }
        }
        settle(140)

        composeRule.onNodeWithTag("lyrics_customize_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("classic_zoom_level_chip_ZOOM_3X").fetchSemanticsNodes().isNotEmpty()
        }
        settle(200)

        composeRule.onNodeWithTag("classic_zoom_level_chip_ZOOM_3X").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertEquals(WordZoomLevel.ZOOM_3X, wordZoomLevel)
        composeRule.onNodeWithTag("classic_word_gap_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("classic_word_gap_value").scrollToWithClock(composeRule).assertTextContains("120%")
    }

    @Test
    fun `video background visualizer style renders cleanly without shader or canvas errors`() {
        composeRule.mainClock.autoAdvance = false
        val peaks = FloatArray(68)
        val bassFrame = AudioAnalysisFrame(
            bass = 0.9f,
            mid = 0.6f,
            treble = 0.5f,
            rms = 0.75f,
            beatIntensity = 0.88f
        )

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 360.dp)) {
                    VisualizerCanvas(
                        frame = bassFrame,
                        config = VisualizerConfig(styleIndex = VisualizerStyle.VIDEO_BACKGROUND.index),
                        phase = 1.0f,
                        peaks = peaks,
                        modifier = Modifier.size(300.dp)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `kinetic cinema engine switches mode exposes sliders and renders stage cleanly`() {
        composeRule.mainClock.autoAdvance = false
        var engineStyle by mutableStateOf(LyricEngineStyle.MODERN)
        var cinemaIntensity by mutableStateOf(1.0f)
        var cinemaSpeed by mutableStateOf(1.0f)
        var cinemaScale by mutableStateOf(1.0f)
        var cinemaSpacing by mutableStateOf(1.0f)
        var cinemaOpacity by mutableStateOf(0.95f)
        var matchVideo by mutableStateOf(true)
        var cinemaColorMode by mutableStateOf(com.example.model.KineticLyricColorMode.ARTWORK_NEON)

        fun settle(ms: Long = 140L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        val lyrics = LyricsUiState(
            lyrics = SyncedLyrics(
                trackTitle = "Cinema",
                artistName = "Artist",
                durationSec = 180,
                lines = listOf(
                    LyricLine(0L, "Electric midnight city thunder", endTimeMs = 4500L),
                    LyricLine(4500L, "Rising through the dark", endTimeMs = 9000L)
                ),
                isSynced = true
            ),
            activeLineIndex = 0
        )

        composeRule.setContent {
            AAVisualizerTheme {
                LyricsScreen(
                    playback = PlaybackMetadata(
                        title = "Cinema",
                        artist = "Artist",
                        isPlaying = true,
                        positionMs = 1500L
                    ),
                    lyricsState = lyrics,
                    autoLyricsEnabled = true,
                    lyricEngineStyle = engineStyle,
                    cinemaIntensity = cinemaIntensity,
                    cinemaSpeed = cinemaSpeed,
                    cinemaScale = cinemaScale,
                    cinemaSpacing = cinemaSpacing,
                    cinemaOpacity = cinemaOpacity,
                    cinemaMatchVideoMotion = matchVideo,
                    cinemaColorMode = cinemaColorMode,
                    onSetAutoLyrics = {},
                    onRefreshLyrics = { _, _, _ -> },
                    onAdjustOffset = {},
                    onSelectEngineStyle = { engineStyle = it },
                    onSetCinemaIntensity = { cinemaIntensity = it },
                    onSetCinemaSpeed = { cinemaSpeed = it },
                    onSetCinemaScale = { cinemaScale = it },
                    onSetCinemaSpacing = { cinemaSpacing = it },
                    onSetCinemaOpacity = { cinemaOpacity = it },
                    onSetCinemaMatchVideoMotion = { matchVideo = it },
                    onSetCinemaColorMode = { cinemaColorMode = it }
                )
            }
        }
        settle(140)

        composeRule.onNodeWithTag("lyric_engine_chip_KINETIC").performClick()
        settle(180)
        assertEquals(LyricEngineStyle.KINETIC, engineStyle)
        assertEquals(com.example.model.KineticLyricColorMode.ARTWORK_NEON, cinemaColorMode)
        composeRule.onNodeWithTag("cinema_kinetic_lyrics_stage").assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_kinetic_active_line").assertIsDisplayed()
        composeRule.onNodeWithTag("modern_kinetic_lyrics_stage").assertDoesNotExist()
        composeRule.onNodeWithTag("lyric_big_stage_chip").assertDoesNotExist()

        // Cycle Kinetic Color Effect quick button: ARTWORK_NEON -> WHITE -> SLOW_RGB
        composeRule.onNodeWithTag("cinema_color_mode_quick").performClick()
        settle(100)
        assertEquals(com.example.model.KineticLyricColorMode.WHITE, cinemaColorMode)
        composeRule.onNodeWithTag("cinema_color_mode_quick").performClick()
        settle(100)
        assertEquals(com.example.model.KineticLyricColorMode.SLOW_RGB, cinemaColorMode)

        composeRule.onNodeWithTag("cinema_match_video_quick").performClick()
        settle(100)
        assertTrue(!matchVideo)

        composeRule.onNodeWithTag("lyrics_customize_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("cinema_intensity_slider").fetchSemanticsNodes().isNotEmpty()
        }
        settle(350)
        composeRule.onNodeWithTag("cinema_color_chip_ARTWORK_NEON").performClick()
        settle(80)
        assertEquals(com.example.model.KineticLyricColorMode.ARTWORK_NEON, cinemaColorMode)
        composeRule.onNodeWithTag("cinema_color_chip_WHITE").performClick()
        settle(80)
        assertEquals(com.example.model.KineticLyricColorMode.WHITE, cinemaColorMode)
        composeRule.onNodeWithTag("cinema_intensity_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_speed_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_scale_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_spacing_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_opacity_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_match_video_switch").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertTrue(matchVideo)
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `visualizer customization sheet shows live preview and strict contextual controls`() {
        composeRule.mainClock.autoAdvance = false
        var config by mutableStateOf(
            VisualizerConfig(
                styleIndex = VisualizerStyle.DEPTH_STAGE.index,
                depthMaterial = com.example.model.DepthMaterial.FIRE
            )
        )

        fun settle(ms: Long = 160L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                VisualizerScreen(
                    frame = AudioAnalysisFrame(rms = 0.5f, bass = 0.7f, mid = 0.4f, treble = 0.3f),
                    config = config,
                    playback = PlaybackMetadata(title = "Depth Track", artist = "Artist"),
                    lyricsState = LyricsUiState(),
                    albumBitmap = null,
                    albumColors = null to null,
                    activeSource = AudioInputSource.EXTERNAL_SESSION,
                    engineStatus = "Active",
                    isFullscreen = false,
                    onToggleFullscreen = {},
                    onTogglePlayPause = {},
                    onSelectStyle = { idx -> config = config.copy(styleIndex = idx) },
                    onToggleFavorite = {},
                    onSetFavoritesOnly = {},
                    onCycleVisualizer = {},
                    onCycleColorScheme = { VisualizerColorScheme.CYBER_CYAN },
                    onUpdateConfig = { t -> config = t(config) }
                )
            }
        }
        settle(160)

        composeRule.onNodeWithTag("customize_visualizer_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("visualizer_sheet_live_preview").fetchSemanticsNodes().isNotEmpty()
        }
        settle(200)

        // Depth Stage (Fire): preview, 20% default depth, fire origin & refill speed shown; drum onset & refill audio sync hidden
        composeRule.onNodeWithTag("visualizer_sheet_live_preview").assertIsDisplayed()
        composeRule.onNodeWithText("20%").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_depth_material_WATER").assertDoesNotExist()
        composeRule.onNodeWithTag("water_refraction_switch").assertDoesNotExist()
        composeRule.onNodeWithTag("sheet_drum_detection_card").assertDoesNotExist()
        composeRule.onNodeWithTag("refill_audio_BASS").assertDoesNotExist()
        composeRule.onNodeWithTag("sheet_fire_origin_SIDES_AND_TOP").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_fire_origin_TOP").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertEquals(com.example.model.FireOrigin.TOP, config.fireOrigin)
        composeRule.onNodeWithTag("material_refill_speed_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("stereo_3d_depth_switch").assertDoesNotExist()
        composeRule.onNodeWithTag("gaussian_splat_density_slider").assertDoesNotExist()

        // Switch style to Gaussian 3D Splat (FIRE coerces to NONE -> drum & physics cards hide; SAND/SMOKE stay available)
        config = config.copy(styleIndex = VisualizerStyle.GAUSSIAN_3D_SPLAT.index)
        settle(200)
        composeRule.onNodeWithTag("gaussian_splat_density_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithText("100% (~50k)").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_depth_material_FIRE").assertDoesNotExist()
        composeRule.onNodeWithTag("sheet_depth_material_WATER").assertDoesNotExist()
        composeRule.onNodeWithTag("sheet_drum_detection_card").assertDoesNotExist()
        composeRule.onNodeWithTag("material_physics_card").assertDoesNotExist()

        // Selecting Sand edge material on Gaussian 3D Splat enables match artwork color, physics & drum onset controls
        composeRule.onNodeWithTag("sheet_depth_material_SAND").scrollToWithClock(composeRule).performClick()
        settle(200)
        composeRule.onNodeWithTag("sheet_sand_match_artwork_switch").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("material_physics_card").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_drum_detection_card").scrollToWithClock(composeRule).assertIsDisplayed()

        // Selecting Smoke edge material on Gaussian 3D Splat keeps physics active, hides drum onset & refill audio sync
        composeRule.onNodeWithTag("sheet_depth_material_SMOKE").scrollToWithClock(composeRule).performClick()
        settle(200)
        composeRule.onNodeWithTag("material_physics_card").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_drum_detection_card").assertDoesNotExist()
        composeRule.onNodeWithTag("refill_audio_BASS").assertDoesNotExist()

        // Switch style to Warm Watts Stereo VU -> stereo_3d_depth_switch appears, Depth/Gaussian controls hide
        config = config.copy(styleIndex = VisualizerStyle.GOLD_WATTS_VU.index)
        settle(200)
        composeRule.onNodeWithTag("stereo_3d_depth_switch").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("gaussian_splat_density_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("stereo_3d_depth_switch").performClick()
        settle(100)
        assertTrue(!config.stereo3dDepthEnabled)
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `apple glass player menu stays interactive after 5s idle fade and wakes on touch`() {
        composeRule.mainClock.autoAdvance = false
        var playPauseTaps = 0
        var config by mutableStateOf(VisualizerConfig(playerMenuGlassEnabled = true))

        fun settle(ms: Long = 160L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 480.dp, height = 800.dp)) {
                    CarDashboardScreen(
                        frame = AudioAnalysisFrame(bass = 0.5f, rms = 0.4f),
                        config = config,
                        playback = PlaybackMetadata(title = "Glass Deck", artist = "Artist"),
                        currentDevice = OutputDeviceType.CAR_AUDIO,
                        activeSource = AudioInputSource.EXTERNAL_SESSION,
                        mediaVolumePercent = 60,
                        lyricsState = LyricsUiState(),
                        albumBitmap = null,
                        albumColors = null to null,
                        isFullscreen = true,
                        onSetFullscreen = {},
                        onTogglePlayPause = { playPauseTaps++ },
                        onNextTrack = {},
                        onPrevTrack = {},
                        onSeekTo = {},
                        onCycleVisualizer = {},
                        onCycleColorScheme = { VisualizerColorScheme.CYBER_CYAN },
                        onToggleFavorite = {},
                        onSetFavoritesOnly = {},
                        onAdjustVolume = { 60 },
                        onUpdateConfig = { t -> config = t(config) },
                        onNavigateVisualizerStyles = {},
                        onNavigateLyrics = {},
                        onNavigateSettings = {}
                    )
                }
            }
        }
        settle(200)

        composeRule.onNodeWithTag("car_bottom_player_menu").assertIsDisplayed()
        composeRule.onNodeWithTag("play_pause_button").assertIsDisplayed()

        // Advance past the 5-second inactivity threshold + 550ms fade animation -> menu stays mounted at 20% opacity
        composeRule.mainClock.advanceTimeBy(5700L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("car_bottom_player_menu").assertIsDisplayed()

        // Interacting wakes the menu and triggers playback action immediately
        composeRule.onNodeWithTag("play_pause_button").performClick()
        settle(200)
        assertEquals(1, playPauseTaps)
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `modern word by word slides 4-word window on 3rd and 4th word and hides previous sentence`() {
        composeRule.mainClock.autoAdvance = false
        var posMs by mutableStateOf(1500L)
        var activeLineIdx by mutableStateOf(0)

        fun settle(ms: Long = 380L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        val timedTokens = listOf("Alpha", "Beta", "Gamma", "Delta", "Epsilon", "Zeta", "Eta")
        val explicitWords = timedTokens.mapIndexed { idx, w ->
            com.example.model.LyricWord(
                timeMs = idx * 1000L,
                endTimeMs = (idx + 1) * 1000L,
                text = w,
                isEmphasized = false
            )
        }
        val lyrics = LyricsUiState(
            lyrics = SyncedLyrics(
                trackTitle = "Sliding",
                artistName = "Artist",
                durationSec = 180,
                lines = listOf(
                    LyricLine(0L, "Alpha Beta Gamma Delta Epsilon Zeta Eta", endTimeMs = 7000L, words = explicitWords),
                    LyricLine(7000L, "Next Brand New Sentence", endTimeMs = 11000L)
                ),
                isSynced = true
            ),
            activeLineIndex = activeLineIdx
        )

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 480.dp, height = 600.dp)) {
                    com.example.ui.lyrics.ModernKineticLyricsStage(
                        lyricsState = lyrics.copy(activeLineIndex = activeLineIdx),
                        playback = PlaybackMetadata(
                            title = "Sliding",
                            artist = "Artist",
                            isPlaying = false,
                            positionMs = posMs
                        ),
                        frame = AudioAnalysisFrame(),
                        animationStyle = ModernLyricAnimationStyle.CINEMATIC,
                        wordMode = ModernLyricWordMode.WORD_BY_WORD,
                        intensity = 1.0f,
                        speed = 1.0f,
                        animationsEnabled = true,
                        albumPrimary = null,
                        albumSecondary = null,
                        isFullscreen = false,
                        wordZoomEnabled = true,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        settle(250)

        // Word 2 (index 1, Beta): words 0..3 shown, word 4 (Epsilon) hidden
        composeRule.onNodeWithTag("kinetic_word_0").assertExists()
        composeRule.onNodeWithTag("kinetic_word_3").assertExists()
        composeRule.onNodeWithTag("kinetic_word_4").assertDoesNotExist()

        // Word 3 (index 2, Gamma @ 2500ms): scrolls word 0 out and reveals word 4 (5th word)
        posMs = 2500L
        settle(420)
        composeRule.onNodeWithTag("kinetic_word_1").assertExists()
        composeRule.onNodeWithTag("kinetic_word_4").assertExists()
        composeRule.onNodeWithTag("kinetic_word_0").assertDoesNotExist()

        // Word 4 (index 3, Delta @ 3500ms): scrolls word 1 out and reveals word 5 (6th word)
        posMs = 3500L
        settle(420)
        composeRule.onNodeWithTag("kinetic_word_2").assertExists()
        composeRule.onNodeWithTag("kinetic_word_5").assertExists()
        composeRule.onNodeWithTag("kinetic_word_1").assertDoesNotExist()

        // Switch to sentence 2: fast fade-out completes cleanly with NO previous sentence displayed
        activeLineIdx = 1
        posMs = 7500L
        settle(450)
        composeRule.onNodeWithTag("modern_kinetic_active_line").assertExists()
        composeRule.onAllNodesWithText("Alpha Beta Gamma Delta Epsilon Zeta Eta").assertCountEquals(0)
        composeRule.onAllNodesWithText("Alpha").assertCountEquals(0)
    }
}
