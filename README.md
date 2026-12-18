# MXM Vis

A real-time music visualizer, 3D depth stage, stereo hardware meter deck, video stage, and synchronized lyrics experience for Android — built with Kotlin, Jetpack Compose (Material 3), and OpenGL ES.

## Features

### 23 Visualizer Styles Across 8 Categories
- **Spectrum (`Spectrum`):** `Classic Spectrum` (64-band segmented LED bars with peak hold), `Mirror Horizon`, `Liquid Contour` (smooth cubic-bezier frequency curve)
- **Waveform (`Waveform`):** `Neon Oscilloscope` (multi-trace time-domain scope), `Harmonic Ribbons`
- **Radial & Halo (`Radial & Halo`):**
  - `Auto Horizon` (low-distraction automotive pulse)
  - `Sapphire Wisp`: Symmetrical 4-quadrant sapphire/ice-blue fractal energy portal & bursting core with selectable per-stem triggers (**Bass**, **Snare**, **Hi-Hat**, and **Vocals** `[300 Hz–3 kHz]`) and color modes (`Video Original`, `Album Art`, `Manual`)
- **Particles (`Particles`):** `Constellation` (beat-reactive connected node field)
- **Psychedelic (`Psychedelic`):**
  - `Chroma Plasma`
  - `Radial Fume`: Volumetric cymatic fume ripples on pure black with selectable per-stem triggers (**Bass**, **Snare**, **Hi-Hat**, and **Vocals** `[300 Hz–3 kHz]`) and color modes (`Video Original`, `Album Art`, `Manual`)
- **Retro 2000s & True Stereo Meters (`Retro 2000s`):**
  - `2000s Peak Meter`, `CRT Phosphor XY`, `Dot Matrix VU`
  - `Stereo LED (Vertical)` & `Stereo LED (Horizontal)`
  - `Cyan VFD Stereo VU`, `Warm Watts Stereo VU`
  - `Neon Dots Stereo` (vertical tapered Cyan Left / Amber Right neon dot bars), `Tape Deck VFD` (-40 to +10 dB fluorescent twin peak meter), and `Studio Console Bars` (angled mixing console green micro-slat bars with dB scale)
  - **Hardware Meter Physics:** Silky spring-damper analog needle swing with subtle motion trail, rapid magnetic downward pull on volume drops, textured LED/VFD diffuser cells, per-channel pulsing red Max-VU peak indicator LEDs, 3D tilt depth shadows, and aspect-locked portrait (stacked) & landscape (side-by-side) layouts
- **Video (`Video`):** `Video Background` with seamless built-in loops (`Blue Storm Loop`, `Magma Plasma Loop`, `Radial Fume`, `Sapphire Wisp`) or user-imported videos, auto portrait/landscape rotation, full-bleed scaling, **Video Brightness (`20%–100%`, default `80%`)**, and **Bass-Hit Brightness Boost** with adjustable **Boost Intensity**
- **3D Depth & Volumetric (`Depth`):**
  - `Depth Stage`: OpenGL ES 3D depth-mapped stage with selectable interactive atmospheric physics (`Sand`, `Fire`, `Smoke`, or `None`), gravity sensor tilt, and two-finger tilt/pinch gestures
  - `Gaussian 3D Splat`: OpenGL volumetric 3D Gaussian splatting generated from album artwork depth

### Dual Render Engines & Artwork Backdrop Control
- **Render Engines:** Choose between **OpenGL ES** (GPU-accelerated bloom, 3D shaders, and smooth stereo meters — default) or **Standard Canvas** (Compose 2D Canvas)
- **Artwork Visibility (`0%–100%`, default `40%`):** Adjust album artwork backdrop opacity across all 23 visualizers from both Settings and the Visualizer quick-customization sheet
- **Default Artwork Fallback:** Automatically uses the transparent unclipped **MXM Vis** emblem as the backdrop when a playing track has no embedded album artwork
- **Tuning & Refresh Rates:** Adjustable glow & blur softness (`0.19` default), brightness (`0.80` default), intensity, sensitivity, drum sensitivity, frequency tilt, animation speed, and **30 / 60 / 90 FPS** targets

### Three Lyric Engine Styles
- **Synchronized LRCLIB & Enhanced LRC:** Automatic time-synced lyrics via [LRCLIB](https://lrclib.net) with sync offset controls (`-0.5s` / `+0.5s`), manual search, and automatic RTL (Farsi/Arabic/Hebrew) bidirectional layout support
- **Clean Single-Line Transitions:** Outgoing lines perform a crisp, fast in-place fade-out without color shifts or cluttered stacked previous/next text
- **Floating Letter-by-Letter Pre-Zoom (Modern & Classic):** Calculates average word duration ahead of each word's cue and smoothly floats and zooms upcoming characters one by one so each word arrives already zoomed on beat (works in both **Word by Word** and **Line by Line** modes, with a dedicated toggle in Lyric Customization)
- **1. Modern Kinetic (Default):**
  - **4 Style Presets:** `Cinematic` (3D depth tilt), `Flow` (lateral wave-glide), `Pixelate` (pixelated shrink exit), and `Minimal`
  - **4-Word Sliding Marquee:** Displays 4 words at a time, smoothly scrolling earlier words out as words 3, 4, 5+ arrive while keeping zoomed sung words illuminated
  - **Customizable Focus:** `2x` (default), `3x`, or `4x` word zoom strength, `Words Gap` (`50%–250%`), `Smooth Neon` or `Flickering Neon` active glow, draggable positioning, and double-tap style cycling
- **2. Classic:**
  - Supports both **Word by Word** (4-word sliding marquee + letter-by-letter pre-zoom) and **Line by Line** (with letter-by-letter pre-zoom)
  - **5 Fonts & 3 Sizes:** `Default` (`Plus Jakarta Sans`), `Roboto`, `Modern Antiqua`, `Outfit`, and `Pixel` (`Pixelify Sans`), in `Normal`, `Big`, or `Very Big`
  - **Transitions & Atmospheric FX:** `Normal`, `Scroll Up`, `Slide Right-to-Left`, and `Flow` transitions alongside `Fire`, `Water Drop`, `Frozen`, `Smoke`, and `Mist` aura effects
  - **Big Visualizer Overlay:** 6 animations (`Scroll Up`, `Top & Zoom`, `Fly In & Out`, `Rotate`, `Distortion`, `Bounce`), adjustable transparency, draggable position, and automatic high-contrast album colors
- **3. Kinetic (MXM Cinema):**
  - Editorial condensed uppercase typography anchored to song & beat timestamps across 6 alternating presets (`Oversized Crop`, `Cross Slide`, `Layered Drift`, `Word Impact`, `Wide Sweep`, `Echo Dissolve`)
  - **Color Modes:** `Artwork Neon`, `White`, and `Slow RGB`
  - **Match Video Motion:** Tracks movement in looped video backgrounds and synchronizes kinetic drift

### Palettes, Themes & Audio Sources
- **Color Palettes & App Themes:** `Song Artwork` dynamic palette extraction plus curated palettes (`Cyber Cyan`, `Neon Violet`, `Sunset Ember`, `Emerald Matrix`, `Rainbow Prism`, `Monochrome Ice`), and 5 app themes (`Dark Studio`, `Pure Black OLED`, `Apple Glass`, `Hardware Rack`, `Flat Contrast`)
- **Multiple Audio Input Sources:**
  - External Player Session (`AudioEffect` / `Visualizer`)
  - Internal Audio Capture (Android 10+ `AudioPlaybackCapture` via `MediaProjection` for true L/R stereo analysis)
  - Microphone Input
  - Local Audio File playback

### Touch & Gesture Controls (Viz Stage)
- **Swipe Left / Right:** Switch visualizer style
- **Swipe Up / Down:** Adjust media volume
- **Tap:** Toggle HUD controls
- **Double-Tap:** Cycle visualizer color palette (or cycle lyric animation / kinetic style when double-tapping lyrics)
- **Two-Finger Drag / Pinch:** Interactive 3D tilt & zoom on Depth / Stereo 3D stages

## Navigation

- **Viz:** Fullscreen visualizer & video stage, Car Dashboard layout support, gesture controls, synced lyric overlays, expandable seek bar, and transport controls
- **Styles:** 3-column preview grid, video background library/importer, category filters, favorites-only lock, and visualizer/artwork tuning sliders
- **Lyrics:** Synced lyrics stage, LRCLIB search & sync offset controls, quick reveal/motion/zoom toggles, fullscreen mode, and the full customization sheet
- **Engine:** Render engine (`OpenGL ES` / `Standard Canvas`), target FPS (`30`/`60`/`90`), artwork visibility default, palettes, app themes, audio sources, and system permission shortcuts

## Requirements

- **Android:** 7.0 (API 24) or higher (`minSdk` 24, `compileSdk` 36, `targetSdk` 36)
- **Permissions (requested as needed):**
  - **Notification Access:** Mirrors track title, artist, album art, playback position, and state from active music players
  - **Audio Capture (`RECORD_AUDIO`):** Required for visualizer sessions, internal playback capture, or microphone input
  - **Notifications (`POST_NOTIFICATIONS`):** Foreground audio-engine service status on Android 13+
  - **Bluetooth Connect (`BLUETOOTH_CONNECT`):** Displays active Bluetooth audio output device on Android 12+
  - **Media Picker:** Uses Android's zero-permission Photo Picker for video backgrounds and local audio picker for audio files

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

Run unit & Robolectric tests with:

```bash
./gradlew :app:testDebugUnitTest
```

## Tech Stack

- **Language:** Kotlin
- **UI:** Jetpack Compose, Material 3, Navigation Compose
- **Graphics & Physics:** OpenGL ES 2.0/3.x shaders, Gaussian 3D Splatting, 2D Stable Fluids (`Fire`/`Smoke`), PBD granular `Sand`, Compose `Canvas`
- **Audio & Video:** Android `Visualizer`, `AudioRecord`, `MediaProjection` (`AudioPlaybackCapture`), `NotificationListenerService`, custom FFT & stereo peak/RMS ballistics, `MediaPlayer` + `TextureView` optical-flow motion tracking
- **Networking & Persistence:** OkHttp, DataStore Preferences, Kotlinx Serialization, Coil
- **Lyrics API:** [LRCLIB](https://lrclib.net)
