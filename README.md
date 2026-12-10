# MXM Vis

A real-time music visualizer, video stage, and synchronized lyrics experience for Android, built with Kotlin and Jetpack Compose (Material 3).

## Features

### Visualizers & Video Backgrounds
- **20 Visualizer Styles** across 8 categories (`Spectrum`, `Radial & Halo`, `Waveform`, `Particles`, `Geometric`, `Psychedelic`, `Retro 2000s`, and `Video`):
  - **Spectrum & Waveform:** Classic Spectrum, Mirror Horizon, Liquid Contour, Neon Oscilloscope, Harmonic Ribbons
  - **Radial & Particles:** Circular Ring, Dual Counter-Ring, Auto Horizon, Constellation
  - **Geometric & Psychedelic:** Prism Kaleidoscope, Hexagon Matrix, Chroma Plasma
  - **Retro & Stereo Meters:** 2000s Peak Meter, CRT Phosphor XY, Dot Matrix VU, Stereo LED (Vertical & Horizontal), Cyan VFD Stereo VU, Warm Watts Stereo VU (true L/R stereo dB peak & RMS meters when using Internal Audio Capture)
  - **Video Background:** Seamless looping built-in or user-imported videos with automatic portrait/landscape rotation and full-bleed scaling
- **Visual Styles Grid & Favorites:**
  - 3-column static thumbnail preview grid with one-tap favorite stars on each tile
  - Filter by category or lock visualizer cycling to favorites only
- **Fluid Motion & Frame Rates:**
  - Frame-rate-independent smoothing, Bezier contours, and configurable intensity, sensitivity, frequency tilt, and glow softness (while stereo LED/VU meters remain crisp for instant transient response)
  - Selectable refresh rates: **30, 60, or 90 FPS**

### Three Lyric Engine Styles
- **Synchronized LRCLIB & Enhanced LRC:** Automatic time-synced lyrics via [LRCLIB](https://lrclib.net) with playback sync offset controls (`-0.5s` / `+0.5s`), manual search, and automatic RTL (Farsi/Arabic/Hebrew) bidirectional layout support.
- **1. Modern Kinetic (Default):**
  - Smooth vertical line-to-line scrolling with **80% transparent previous** and **60% transparent next** context lines
  - **4 Style Presets:** `Cinematic` (3D depth tilt), `Flow` (lateral wave-glide), `Pixelate` (outgoing line shrinks, pixelates, and disappears), and `Minimal`
  - **3-Word Sliding Focus:** Upcoming word morphs into heavy bold, active word zooms in smoothly with `Smooth Neon` or `Flickering Neon` glow, and passed word zooms out back through bold to normal
  - **Configurable Zoom & Gap:** Choose `2x` (default), `3x`, or `4x` word zoom strength and adjust **Words Gap** (`50%–250%`) in the customization menu; if zoomed words would exceed screen width, neighboring words smoothly zoom out so the entire line always fits without clipping
  - **Interactive Stage:** Drag & drop lyric positioning, double-tap lyrics to switch kinetic styles, and Fullscreen stage mode
- **2. Classic:**
  - Works in **Word by Word** (with the same 3-word smooth bold morph, `2x`/`3x`/`4x` zoom strength, `Words Gap` control, and dynamic fit) or **Line by Line** mode across all Classic views
  - **5 Fonts & 3 Sizes:** Default (`Plus Jakarta Sans`), `Roboto`, `Modern Antiqua`, `Outfit`, and `Pixel` (`Pixelify Sans`), plus pre-fitted `Normal`, `Big`, and `Very Big` sizing
  - **Transitions & Atmospheric FX:** `Normal`, `Scroll Up`, `Slide Right-to-Left`, and `Flow` transitions alongside `Fire`, `Water Drop`, `Frozen`, `Smoke`, and `Mist` aura effects with live preview
  - **Big Visualizer Lyrics:** Full-stage overlay with 6 animations (`Scroll Up`, `Top & Zoom`, `Fly In & Out`, `Rotate`, `Distortion`, `Bounce`), adjustable transparency, draggable position, and automatic album-contrast text colors
- **3. Kinetic (MXM Cinema):**
  - Editorial condensed uppercase kinetic typography anchored directly to song & beat timestamps
  - Multi-layer composition (`Primary`, `Secondary`, and `Background` fragments) with 6 alternating motion presets (`Oversized Crop`, `Cross Slide`, `Layered Drift`, `Word Impact`, `Wide Sweep`, `Echo Dissolve`)
  - **Match Video Motion:** Optical-flow motion estimation tracks looped video backgrounds and synchronizes lyric drift with onscreen camera/texture movement
  - Configurable Motion Intensity, Animation Speed, Typography Scale, Layer Spacing, and Text Opacity

### Color Palettes, Themes & Audio Sources
- **Color Palettes & Themes:** **Song Artwork** palette extraction alongside curated neon palettes (`Cyber Cyan`, `Neon Violet`, `Sunset Ember`, `Emerald Matrix`, `Rainbow Prism`, `Monochrome Ice`), plus 5 app themes (`Dark Studio`, `Pure Black OLED`, `Glassmorphic`, `Hardware Rack`, `Flat Contrast`)
- **Multiple Audio Input Sources:**
  - External Player Session (`AudioEffect` / `Visualizer` session hook)
  - Internal Audio Capture (Android 10+ `AudioPlaybackCapture` via `MediaProjection` for true L/R stereo analysis)
  - Microphone Input
  - Local Audio File playback

### Touch & Gesture Controls (Viz Stage)
- **Swipe Left / Right:** Switch visualizer style
- **Swipe Up / Down:** Adjust media volume
- **Tap:** Toggle HUD controls (auto-hides top controls after 3 seconds)
- **Double-Tap:** Cycle visualizer color palette (or cycle Big Lyrics animation / Modern Kinetic style when double-tapping lyrics)
- **Long-Press Lyric Box / Stage Center:** Toggle Big Lyrics overlay on or off in Classic mode

## Navigation

- **Viz:** Fullscreen-capable visualizer & video stage, gesture controls, synced lyric overlays, expandable seek bar, and playback transport controls
- **Styles:** 3-column style selector, video background library/importer, category filters, favorites lock, and visualizer tuning sliders
- **Lyrics:** Dedicated synced lyrics stage, LRCLIB search/offset controls, quick engine & reveal toggles, Fullscreen mode, and the full customization sheet (`Word Zoom Strength`, `Words Gap`, animations, fonts, and effects)
- **Engine:** Frame rate (`30`/`60`/`90` FPS), palettes, app themes, audio input sources, and system permission shortcuts

## Requirements

- **Android:** 7.0 (API 24) or higher (`targetSdk` 36, `compileSdk` 36)
- **Permissions (requested as needed):**
  - **Notification Access:** Mirrors track title, artist, album art, playback position, and state from active music players
  - **Audio Capture (`RECORD_AUDIO`):** Required for visualizer sessions, internal playback capture, or microphone input
  - **Notifications (`POST_NOTIFICATIONS`):** Foreground audio-engine service status on Android 13+
  - **Bluetooth Connect (`BLUETOOTH_CONNECT`):** Displays active Bluetooth audio output device on Android 12+
  - **Media Picker:** Uses Android's zero-permission Photo Picker for importing video backgrounds and local audio picker for audio files

## Building the APK

### GitHub Actions (No Local Setup Required)

1. Push the repository to GitHub.
2. Open the **Actions** tab on GitHub and run **Build MXM Vis APK** (`workflow_dispatch`).
3. Download the **MXM-Vis-debug-APK** artifact once the workflow completes and install it on your Android device.

### Local Build

Open the project in Android Studio or run:

```bash
./gradlew assembleDebug
```

Run unit tests with:

```bash
./gradlew :app:testDebugUnitTest
```

## Tech Stack

- **Language:** Kotlin
- **UI:** Jetpack Compose, Material 3, Navigation Compose
- **Audio & Video:** Android `Visualizer`, `AudioRecord`, `MediaProjection` (`AudioPlaybackCapture`), `NotificationListenerService`, custom FFT & stereo peak/RMS processor, `MediaPlayer` + `TextureView` optical-flow motion tracking
- **Networking & Persistence:** OkHttp, DataStore Preferences, Kotlinx Serialization, Coil
- **Lyrics API:** [LRCLIB](https://lrclib.net)
