# MXM Vis

A real-time music visualizer and synchronized lyrics display for Android, built with Kotlin and Jetpack Compose (Material 3).

## Features

- **26 Smooth, Soft-Edged Visualizers** across 7 categories (`Spectrum`, `Radial & Halo`, `Waveform`, `Particles`, `Geometric`, `Psychedelic`, and `Retro 2000s`):
  - **Spectrum & Waveform:** Classic Spectrum, Mirror Horizon, Liquid Contour, Neon Oscilloscope, Harmonic Ribbons, Synthwave Terrain
  - **Radial & Particles:** Circular Ring, Dual Counter-Ring, Radial Sunburst, Solar Halo, Orbital Gyro, Auto Horizon, Constellation, Ember Vortex
  - **Geometric & Psychedelic:** Prism Kaleidoscope, Hexagon Matrix, Chroma Plasma, Lava Aurora
  - **Retro & Stereo Meters:** 2000s Peak Meter, CRT Phosphor XY, Dot Matrix VU, Vertical & Horizontal Stereo LED Meters (with top peak LEDs), Analog Stereo VU, Cyan VFD Stereo VU, and Warm Watts Stereo VU (with fast stereo peak/RMS drop response)
- **Visual Styles Grid & Favorites:**
  - 3-column static thumbnail preview grid with one-tap favorite stars on the top-right of each tile
  - Filter by category or lock cycling to your favorite styles
- **Fluid Motion & Frame Rates:**
  - Frame-rate-independent temporal & spatial interpolation with rounded strokes, Bezier curves, and soft glow pass for visualizers (while stereo LED/VU meters stay sharp-edged and unsmoothed for instantaneous level tracking)
  - Selectable refresh rates: **30, 60, or 90 FPS**
- **Synced & Styled Lyrics:**
  - Automatic time-synced lyrics via [LRCLIB](https://lrclib.net) with RTL/Farsi/Arabic support
  - **5 Bold Lyric Fonts:** Default (`Plus Jakarta Sans`), `Roboto`, `Modern Antiqua`, `Outfit`, and `Pixel` (`Pixelify Sans`)
  - **Transition Effects & Sizes:** Normal, Fade, Slide Right-to-Left, and Flow transitions; Normal, Big, and Very Big sizes
  - **Big Lyrics Overlay:** Full-stage lyrics with 6 animations (`Fade`, `Explosion`, `Fly In & Out`, `Rotate`, `Distortion`, `Bounce`), adjustable transparency, and automatic album-contrast ink
- **Color Palettes & Themes:**
  - Icon-based visualizer color palettes with live **Song Artwork** color extraction
  - 5 app themes (`Dark Studio`, `Pure Black OLED`, `Glassmorphic`, `Hardware Rack`, `Flat Contrast`) and custom accent colors
- **Multiple Audio Input Sources:**
  - External Player Session (hooks active players via `AudioEffect` session IDs)
  - Internal Audio Capture (Android 10+ `AudioPlaybackCapture` via `MediaProjection`)
  - Microphone Input (ambient capture)
  - Local Audio File playback
- **Touch & Gesture Controls (Viz Stage):**
  - **Swipe Left / Right:** Switch visualizer style
  - **Swipe Up / Down:** Adjust media volume
  - **Tap:** Toggle HUD controls (top controls auto-hide after 3 seconds)
  - **Double-Tap:** Cycle visualizer color palette (or cycle Big Lyrics animation when centered over Big Lyrics)
  - **Long-Press Lyric Box / Center:** Toggle Big Lyrics overlay on or off

## Navigation

- **Viz:** Fullscreen-capable visualizer stage, gesture controls, stereo/artwork overlays, and playback bar
- **Styles:** 3-column visual style selector, category chips, favorites lock, and visualizer tuning sliders
- **Lyrics:** Search, view, and customize synced lyrics, fonts, sizes, and overlay animations
- **Engine:** Frame rate (30/60/90 FPS), color palettes, app themes, and audio input sources

## Requirements

- **Android:** 7.0 (API 24) or higher (`targetSdk` 36)
- **Permissions (requested as needed):**
  - **Notification Access:** Mirrors track title, artist, album art, and playback state from active music players
  - **Microphone / Audio Capture (`RECORD_AUDIO`):** Required for audio session visualization, internal playback capture, or microphone input
  - **Audio / Media Read (`READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` on older Android):** For local audio file playback
  - **Notifications (`POST_NOTIFICATIONS`):** Foreground audio-engine service status on Android 13+

## Building the APK

### GitHub Actions (No Local Setup Required)

1. Push the updated repository files cleanly to GitHub (replacing any older deleted folders such as `auto/`, `cast/`, or `integration/`).
2. Open the **Actions** tab on GitHub and run **Build MXM Vis APK** (`workflow_dispatch`).
3. Download the **MXM-Vis-debug-APK** artifact once the workflow finishes and install the APK on your Android device.

### Local Build

Open the project in Android Studio or run:

```bash
gradle assembleDebug
```

Run unit and Robolectric tests with:

```bash
gradle :app:testDebugUnitTest
```

## Tech Stack

- **Language:** Kotlin
- **UI:** Jetpack Compose, Material 3, Navigation Compose
- **Audio & Media:** Android `Visualizer`, `AudioRecord`, `MediaProjection` (`AudioPlaybackCapture`), `NotificationListenerService`, custom FFT & stereo peak/RMS processor
- **Networking & Persistence:** OkHttp, DataStore Preferences, Coil
- **Lyrics API:** [LRCLIB](https://lrclib.net)
