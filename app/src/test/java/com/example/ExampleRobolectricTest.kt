package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `read string from context`() {
        composeRule.mainClock.autoAdvance = false
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("MXM Vis", appName)
    }

    @Test
    fun `first run permissions dialog and viz dashboard navigation work cleanly`() {
        composeRule.mainClock.autoAdvance = false
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(50)
            composeRule.onAllNodesWithTag("first_run_permissions_dialog")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // First run asks for Notification, Audio/Visualizer, and Media Access permissions
        composeRule.onNodeWithTag("first_run_permissions_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("grant_first_run_permissions_button").assertIsDisplayed()
        composeRule.onNodeWithTag("open_notification_access_button")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("dismiss_first_run_permissions_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(50)
            composeRule.onAllNodesWithTag("first_run_permissions_dialog")
                .fetchSemanticsNodes().isEmpty()
        }

        // Launches directly onto Fullscreen Viz Visualizer with required controls
        composeRule.onNodeWithTag("play_pause_button").assertIsDisplayed()
        composeRule.onNodeWithTag("auto_favorite_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("auto_favorites_only_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("car_fullscreen_toggle").assertIsDisplayed()
        composeRule.onNodeWithText("\uD83C\uDF1F").assertIsDisplayed()

        // Casting, intensity slider, and removed buttons must not be present
        composeRule.onNodeWithTag("car_cast_tv_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auto_intensity_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("show_intensity_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auto_nav_equalizer").assertDoesNotExist()

        // Double-tapping the visualizer cycles from default Song Artwork palette to Cyber Cyan
        composeRule.onNodeWithTag("visualizer_touch_surface").performTouchInput { doubleClick() }
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.onNodeWithText("Palette: Cyber Cyan").assertIsDisplayed()

        // Favorite icon, favorites lock, and fullscreen icon become invisible after 3 seconds
        composeRule.mainClock.advanceTimeBy(3500)
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(100)
            composeRule.onAllNodesWithTag("auto_favorite_toggle").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("auto_favorite_toggle").assertDoesNotExist()
        composeRule.onNodeWithTag("auto_favorites_only_chip").assertDoesNotExist()
        composeRule.onNodeWithTag("car_fullscreen_toggle").assertDoesNotExist()

        // Tap visualizer twice (hide HUD, then re-show HUD + top bar) to reveal fullscreen toggle
        composeRule.onNodeWithTag("visualizer_touch_surface").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("visualizer_touch_surface").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("car_fullscreen_toggle").assertIsDisplayed()

        // Toggle out of fullscreen to verify Viz tab & 4-tab navigation bar (without Car preset bar)
        composeRule.onNodeWithTag("car_fullscreen_toggle").performClick()
        composeRule.mainClock.advanceTimeBy(250)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Viz").assertIsDisplayed()
        composeRule.onNodeWithText("Auto").assertDoesNotExist()
        composeRule.onNodeWithTag("car_preset_AA_ULTRAWIDE").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_equalizer").assertDoesNotExist()

        // Navigate to Styles: playback card removed, static image grid + top-right star icons shown
        composeRule.onNodeWithTag("nav_visualizer").performClick()
        composeRule.mainClock.advanceTimeBy(800)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("play_pause_button").assertDoesNotExist()
        composeRule.onNodeWithTag("visualizer_cast_tv_button").assertDoesNotExist()
        composeRule.onNodeWithText("Visualizer Styles (23)").assertIsDisplayed()
        composeRule.onNodeWithTag("favorites_only_chip")
            .scrollToWithClock(composeRule)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("visualizer_style_0")
            .scrollToWithClock(composeRule)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("favorite_star_0")
            .scrollToWithClock(composeRule)
            .assertIsDisplayed()

        // Select Radial Fume (index 21) -> stem trigger & color options appear
        composeRule.onNodeWithTag("visualizer_style_21")
            .scrollToWithClock(composeRule)
            .performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("reactive_bass_chip").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("reactive_bass_chip").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("reactive_snare_chip").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("reactive_hat_chip").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("reactive_vocals_chip").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("reactive_color_video_original").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("reactive_color_album_art").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("reactive_color_manual").scrollToWithClock(composeRule).assertIsDisplayed()

        // Select Video Background (index 15) -> bundled videos + brightness & bass boost controls appear
        composeRule.onNodeWithTag("visualizer_style_15")
            .scrollToWithClock(composeRule)
            .performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("video_brightness_slider").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("video_brightness_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("video_bass_boost_switch").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("video_bass_boost_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithText("Boost Intensity").scrollToWithClock(composeRule).assertIsDisplayed()

        // Restore Classic Bars before Settings checks (Settings checks Depth/Stereo cards hidden for Classic Bars)
        composeRule.onNodeWithTag("visualizer_style_0")
            .scrollToWithClock(composeRule)
            .performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("video_brightness_slider").fetchSemanticsNodes().isEmpty()
        }

        // Navigate to Lyrics: defaults to Modern Kinetic; switch to Classic to verify font family quick chip
        composeRule.onNodeWithTag("nav_lyrics").performClick()
        composeRule.mainClock.advanceTimeBy(800)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search_lyrics_button").assertIsDisplayed()
        composeRule.onNodeWithTag("lyric_engine_chip_CLASSIC").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("lyric_font_family_chip").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("lyric_font_family_chip").assertIsDisplayed()

        // Navigate to Engine settings: casting & screensaver cards removed, live preview & contextual cards shown
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.mainClock.advanceTimeBy(800)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_live_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_cast_to_tv_button").assertDoesNotExist()
        composeRule.onNodeWithTag("preview_screensaver_button").assertDoesNotExist()
        composeRule.onNodeWithText("Screensaver & Car").assertDoesNotExist()
        composeRule.onNodeWithText("TV Casting (Landscape Mode)").assertDoesNotExist()
        // For default CLASSIC_BARS style, Depth Stage and Stereo cards are cleanly hidden
        composeRule.onNodeWithTag("depth_stage_settings_card").assertDoesNotExist()
        composeRule.onNodeWithTag("stereo_settings_card").assertDoesNotExist()
        composeRule.onNodeWithTag("drum_detection_settings_card").scrollToWithClock(composeRule).assertIsDisplayed()

        composeRule.onNodeWithTag("fps_option_15").assertDoesNotExist()
        composeRule.onNodeWithTag("fps_option_25").assertDoesNotExist()
        composeRule.onNodeWithTag("fps_option_120").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_info_fps").scrollToWithClock(composeRule).performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("settings_info_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.mainClock.advanceTimeBy(200)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_info_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("OK").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("settings_info_dialog").fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fps_option_30").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("fps_option_60").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("fps_option_90").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("fps_option_90").performClick()
        composeRule.mainClock.advanceTimeBy(200)
        composeRule.onNodeWithText("90 FPS").assertIsDisplayed()

        composeRule.onNodeWithTag("match_artwork_palette_switch")
            .scrollToWithClock(composeRule)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("color_scheme_ALBUM_ART")
            .scrollToWithClock(composeRule)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("settings_player_glass_switch")
            .scrollToWithClock(composeRule)
            .assertIsDisplayed()

        composeRule.onNodeWithTag("input_section_card")
            .scrollToWithClock(composeRule)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("input_source_EXTERNAL_SESSION")
            .scrollToWithClock(composeRule)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("add_local_music_library_button").assertDoesNotExist()
    }
}
