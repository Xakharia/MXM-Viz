package com.example.viewmodel

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AAVisualizerApp
import com.example.audio.LocalAudioLibrary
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
import com.example.model.LyricTransitionEffect
import com.example.model.LyricVisualEffect
import com.example.model.LyricsUiState
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.OutputDeviceType
import com.example.model.PlaybackMetadata
import com.example.model.RenderEngineMode
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.model.WordZoomLevel
import com.example.service.AudioMonitorService
import com.example.service.MediaSessionBridge
import com.example.ui.visualizer.VideoLibraryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AAVisualizerApp
    private val container = app.container
    private val repo = container.repository

    val analysisFrame: StateFlow<AudioAnalysisFrame> = container.analysisEngine.analysisFrame
    val activeInputSource: StateFlow<AudioInputSource> = container.analysisEngine.activeSource
    val engineStatus: StateFlow<String> = container.analysisEngine.statusText
    val hasActiveProjection: StateFlow<Boolean> = container.analysisEngine.hasActiveProjection
    val currentDevice: StateFlow<OutputDeviceType> = container.outputMonitor.currentDevice
    val currentPlayback: StateFlow<PlaybackMetadata> = container.currentPlayback
    val lyricsState: StateFlow<LyricsUiState> = container.lyricsState
    val notificationAccessGranted: StateFlow<Boolean> = MediaSessionBridge.notificationAccessGranted

    val visualizerConfig: StateFlow<VisualizerConfig> = container.visualizerConfig
    val autoLyricsEnabled: StateFlow<Boolean> = repo.autoLyricsEnabled.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )
    val firstRunPermissionsPrompted: StateFlow<Boolean?> = repo.firstRunPermissionsPrompted
        .map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val albumBitmap: StateFlow<Bitmap?> = container.albumBitmap
    val albumAccentColors: StateFlow<Pair<Color?, Color?>> = container.albumAccentColors

    private val _isFullscreen = MutableStateFlow(false)
    val isFullscreen: StateFlow<Boolean> = _isFullscreen.asStateFlow()

    private val _isVizFullscreen = MutableStateFlow(true)
    val isVizFullscreen: StateFlow<Boolean> = _isVizFullscreen.asStateFlow()

    private val _isLyricsFullscreen = MutableStateFlow(false)
    val isLyricsFullscreen: StateFlow<Boolean> = _isLyricsFullscreen.asStateFlow()

    private val _mediaVolumePercent = MutableStateFlow(readMediaVolumePercent())
    val mediaVolumePercent: StateFlow<Int> = _mediaVolumePercent.asStateFlow()

    private val _glFallbackNotice = MutableStateFlow<String?>(null)
    val glFallbackNotice: StateFlow<String?> = _glFallbackNotice.asStateFlow()

    fun setRenderEngineMode(mode: RenderEngineMode) {
        if (mode == RenderEngineMode.OPENGL) {
            _glFallbackNotice.value = null
        }
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(renderEngineMode = mode) }
        }
    }

    fun reportGlStartupFailure(reason: String) {
        _glFallbackNotice.value = reason.ifBlank {
            "OpenGL ES could not initialize on this device. Switched to Standard Canvas."
        }
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(renderEngineMode = RenderEngineMode.STANDARD) }
        }
    }

    fun dismissGlFallbackNotice() {
        _glFallbackNotice.value = null
    }

    fun setFullscreen(fullscreen: Boolean) {
        _isFullscreen.value = fullscreen
    }

    fun setVizFullscreen(fullscreen: Boolean) {
        _isVizFullscreen.value = fullscreen
    }

    fun setLyricsFullscreen(fullscreen: Boolean) {
        _isLyricsFullscreen.value = fullscreen
    }

    fun refreshSystemStatus() {
        MediaSessionBridge.pollActiveSessions(app)
        container.outputMonitor.refresh()
        _mediaVolumePercent.value = readMediaVolumePercent()
    }

    // Playback Controls
    fun togglePlayPause() {
        if (activeInputSource.value == AudioInputSource.LOCAL_FILE &&
            currentPlayback.value.packageName == app.packageName
        ) {
            container.builtinPlayer.togglePlayPause()
        } else {
            MediaSessionBridge.togglePlayPause()
        }
    }

    fun nextTrack() {
        if (activeInputSource.value == AudioInputSource.LOCAL_FILE) {
            val next = LocalAudioLibrary.nextTrack(app, container.builtinPlayer.currentUri)
            if (next != null) {
                playLocalAudioUri(Uri.parse(next.uriString))
            }
        } else {
            MediaSessionBridge.skipNext()
        }
    }

    fun prevTrack() {
        if (activeInputSource.value == AudioInputSource.LOCAL_FILE) {
            val prev = LocalAudioLibrary.previousTrack(app, container.builtinPlayer.currentUri)
            if (prev != null) {
                playLocalAudioUri(Uri.parse(prev.uriString))
            }
        } else {
            MediaSessionBridge.skipPrev()
        }
    }

    fun seekTo(positionMs: Long) {
        val dur = currentPlayback.value.durationMs
        val clamped = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        if (activeInputSource.value == AudioInputSource.LOCAL_FILE &&
            currentPlayback.value.packageName == app.packageName
        ) {
            container.builtinPlayer.seekTo(clamped)
        } else {
            MediaSessionBridge.seekTo(clamped)
        }
    }

    fun playLocalAudioUri(uri: Uri) {
        viewModelScope.launch {
            repo.setAudioInputSource(AudioInputSource.LOCAL_FILE)
            container.analysisEngine.switchSource(AudioInputSource.LOCAL_FILE)
            container.builtinPlayer.playLocalFile(uri)
        }
    }

    fun markFirstRunPermissionsPrompted() {
        viewModelScope.launch {
            repo.markFirstRunPermissionsPrompted()
        }
    }

    fun reattachActiveAudioSource() {
        val src = activeInputSource.value
        if (src != AudioInputSource.LOCAL_FILE) {
            val extSession = MediaSessionBridge.externalSessionId.value
            container.analysisEngine.switchSource(src, externalSessionId = extSession)
        }
    }

    fun switchInputSource(source: AudioInputSource) {
        viewModelScope.launch {
            repo.setAudioInputSource(source)
            if (source != AudioInputSource.LOCAL_FILE) {
                container.builtinPlayer.pause()
            }
            val extSession = MediaSessionBridge.externalSessionId.value
            container.analysisEngine.switchSource(source, externalSessionId = extSession)
        }
    }

    fun startPlaybackCaptureWithProjection(resultCode: Int, data: Intent) {
        viewModelScope.launch {
            repo.setAudioInputSource(AudioInputSource.PLAYBACK_CAPTURE)
            container.builtinPlayer.pause()
            val intent = Intent(app, AudioMonitorService::class.java).apply {
                action = AudioMonitorService.ACTION_START_PROJECTION
                putExtra(AudioMonitorService.EXTRA_RESULT_CODE, resultCode)
                putExtra(AudioMonitorService.EXTRA_DATA_INTENT, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(intent)
            } else {
                app.startService(intent)
            }
        }
    }

    fun adjustMediaVolume(deltaSteps: Int): Int {
        if (deltaSteps == 0) return _mediaVolumePercent.value
        val audioMgr = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioMgr != null) {
            val direction = if (deltaSteps > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            runCatching {
                audioMgr.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
            }
        }
        val updated = readMediaVolumePercent()
        _mediaVolumePercent.value = updated
        return updated
    }

    private fun readMediaVolumePercent(): Int {
        val audioMgr = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 50
        val max = audioMgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioMgr.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return ((cur.toFloat() / max.toFloat()) * 100f).roundToInt()
    }

    // Visualizer config & Favorites
    fun selectVisualizerStyle(index: Int) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(styleIndex = index.coerceIn(0, VisualizerStyle.entries.lastIndex)) }
        }
    }

    fun toggleFavoriteStyle(index: Int) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                val updatedFavs = cfg.favoriteStyleIndices.toMutableSet().apply {
                    if (contains(index)) remove(index) else add(index)
                }
                val nextOnly = if (updatedFavs.isEmpty()) false else cfg.favoritesOnlyMode
                val nextStyle = if (nextOnly && cfg.styleIndex !in updatedFavs) {
                    updatedFavs.first()
                } else {
                    cfg.styleIndex
                }
                cfg.copy(
                    favoriteStyleIndices = updatedFavs,
                    favoritesOnlyMode = nextOnly,
                    styleIndex = nextStyle
                )
            }
        }
    }

    fun setFavoritesOnlyMode(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                if (enabled && cfg.favoriteStyleIndices.isEmpty()) {
                    cfg.copy(
                        favoriteStyleIndices = setOf(cfg.styleIndex),
                        favoritesOnlyMode = true
                    )
                } else {
                    val nextStyle = if (enabled && cfg.styleIndex !in cfg.favoriteStyleIndices) {
                        cfg.favoriteStyleIndices.first()
                    } else {
                        cfg.styleIndex
                    }
                    cfg.copy(
                        favoritesOnlyMode = enabled,
                        styleIndex = nextStyle
                    )
                }
            }
        }
    }

    fun cycleVisualizer(delta: Int) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                val available = cfg.displayableStyles()
                if (available.isEmpty()) return@updateVisualizerConfig cfg
                val curIdx = available.indexOfFirst { it.index == cfg.styleIndex }
                val baseIdx = if (curIdx >= 0) curIdx else 0
                val targetIdx = ((baseIdx + delta) % available.size + available.size) % available.size
                cfg.copy(styleIndex = available[targetIdx].index)
            }
        }
    }

    fun cycleColorScheme(): VisualizerColorScheme {
        val schemes = VisualizerColorScheme.entries
        val current = visualizerConfig.value.colorScheme
        val next = schemes[(schemes.indexOf(current) + 1) % schemes.size]
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                val cur = cfg.colorScheme
                val updated = schemes[(schemes.indexOf(cur) + 1) % schemes.size]
                cfg.copy(colorScheme = updated)
            }
        }
        return next
    }

    fun setTargetFps(fps: Int) {
        val valid = if (fps in ALLOWED_FPS_OPTIONS) fps else 60
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(targetFps = valid) }
        }
    }

    fun setVisualizerIntensity(intensity: Float) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(intensity = intensity.coerceIn(0.3f, 2.0f)) }
        }
    }

    fun setAlbumArtVisibility(visibility: Float) {
        val clamped = visibility.coerceIn(0f, 1f)
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(
                    albumArtVisibility = clamped,
                    showAlbumArtBg = clamped > 0.005f
                )
            }
        }
    }

    fun setLyricCharPreZoomEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(lyricCharPreZoomEnabled = enabled) }
        }
    }

    fun updateVisualizerConfig(transform: (VisualizerConfig) -> VisualizerConfig) {
        viewModelScope.launch { repo.updateVisualizerConfig(transform) }
    }

    // Lyrics
    fun fetchLyrics(title: String, artist: String, durationSec: Int = 0) {
        container.loadLyricsFor(title, artist, durationSec)
    }

    fun adjustLyricsOffset(deltaMs: Long) {
        container.adjustLyricsOffset(deltaMs)
    }

    fun setAutoLyrics(enabled: Boolean) {
        viewModelScope.launch { repo.setAutoLyrics(enabled) }
    }

    fun cycleLyricFontSize(): LyricFontSize {
        val next = visualizerConfig.value.lyricFontSize.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(lyricFontSize = cfg.lyricFontSize.next())
            }
        }
        return next
    }

    fun setLyricFontFamily(fontFamily: LyricFontFamily) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(lyricFontFamily = fontFamily) }
        }
    }

    fun cycleLyricTransitionEffect(): LyricTransitionEffect {
        val next = visualizerConfig.value.lyricTransitionEffect.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(lyricTransitionEffect = cfg.lyricTransitionEffect.next())
            }
        }
        return next
    }

    fun cycleLyricModeOrStyleOnDoubleTap(): LyricDoubleTapAdvance {
        val current = visualizerConfig.value
        val adv = current.advanceLyricModeOrStyleOnDoubleTap()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                val next = cfg.advanceLyricModeOrStyleOnDoubleTap()
                cfg.copy(
                    lyricEngineStyle = next.engineStyle,
                    bigLyricAnimation = next.bigLyricAnimation,
                    modernLyricAnimationStyle = next.modernLyricAnimationStyle
                )
            }
        }
        return adv
    }

    fun cycleBigLyricAnimation(): BigLyricAnimation {
        val next = visualizerConfig.value.bigLyricAnimation.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(bigLyricAnimation = cfg.bigLyricAnimation.next())
            }
        }
        return next
    }

    fun setBigLyricAnimation(animation: BigLyricAnimation) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(bigLyricAnimation = animation) }
        }
    }

    fun setBigLyricColor(color: BigLyricColorOption) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(bigLyricColor = color) }
        }
    }

    fun setBigLyricTransparencyPercent(percent: Int) {
        val clamped = percent.coerceIn(0, 85)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(bigLyricTransparencyPercent = clamped) }
        }
    }

    fun setLyricVisualEffect(effect: LyricVisualEffect) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(lyricVisualEffect = effect) }
        }
    }

    fun cycleLyricVisualEffect(): LyricVisualEffect {
        val next = visualizerConfig.value.lyricVisualEffect.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(lyricVisualEffect = cfg.lyricVisualEffect.next())
            }
        }
        return next
    }

    fun setBigLyricPosition(offsetX: Float, offsetY: Float) {
        val clampedX = offsetX.coerceIn(-0.42f, 0.42f)
        val clampedY = offsetY.coerceIn(-0.42f, 0.42f)
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(bigLyricOffsetX = clampedX, bigLyricOffsetY = clampedY)
            }
        }
    }

    fun resetBigLyricPosition() {
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(bigLyricOffsetX = 0f, bigLyricOffsetY = 0f)
            }
        }
    }

    // Modern Kinetic Lyrics Engine
    fun setLyricEngineStyle(style: LyricEngineStyle) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(lyricEngineStyle = style) }
        }
    }

    fun setModernLyricAnimationStyle(style: ModernLyricAnimationStyle) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricAnimationStyle = style) }
        }
    }

    fun cycleModernLyricAnimationStyle(): ModernLyricAnimationStyle {
        val next = visualizerConfig.value.modernLyricAnimationStyle.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(modernLyricAnimationStyle = cfg.modernLyricAnimationStyle.next())
            }
        }
        return next
    }

    fun setModernLyricWordMode(mode: ModernLyricWordMode) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricWordMode = mode) }
        }
    }

    fun setClassicLyricWordMode(mode: ModernLyricWordMode) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(classicWordMode = mode) }
        }
    }

    fun setModernLyricIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0.2f, 1.5f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricIntensity = clamped) }
        }
    }

    fun setModernLyricSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 1.8f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricSpeed = clamped) }
        }
    }

    fun setModernLyricAnimationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricAnimationsEnabled = enabled) }
        }
    }

    fun setModernLyricWordZoomEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricWordZoomEnabled = enabled) }
        }
    }

    fun setModernLyricNeonStyle(style: ModernLyricNeonStyle) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricNeonStyle = style) }
        }
    }

    fun setModernLyricPosition(offsetX: Float, offsetY: Float) {
        val clampedX = offsetX.coerceIn(-0.42f, 0.42f)
        val clampedY = offsetY.coerceIn(-0.42f, 0.42f)
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(modernLyricOffsetX = clampedX, modernLyricOffsetY = clampedY)
            }
        }
    }

    fun resetModernLyricPosition() {
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(modernLyricOffsetX = 0f, modernLyricOffsetY = 0f)
            }
        }
    }

    fun setModernLyricDragEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricDragEnabled = enabled) }
        }
    }

    fun setModernLyricDoubleTapStyleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricDoubleTapStyleEnabled = enabled) }
        }
    }

    fun setWordZoomLevel(level: WordZoomLevel) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(wordZoomLevel = level) }
        }
    }

    fun cycleWordZoomLevel(): WordZoomLevel {
        val next = visualizerConfig.value.wordZoomLevel.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(wordZoomLevel = cfg.wordZoomLevel.next())
            }
        }
        return next
    }

    fun setWordGapScale(scale: Float) {
        val clamped = scale.coerceIn(0.5f, 2.5f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(wordGapScale = clamped) }
        }
    }

    // MXM Cinema Kinetic Typography Engine
    fun setCinemaIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0.2f, 1.5f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaIntensity = clamped) }
        }
    }

    fun setCinemaSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 1.8f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaSpeed = clamped) }
        }
    }

    fun setCinemaScale(scale: Float) {
        val clamped = scale.coerceIn(0.6f, 1.6f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaScale = clamped) }
        }
    }

    fun setCinemaSpacing(spacing: Float) {
        val clamped = spacing.coerceIn(0.6f, 1.6f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaSpacing = clamped) }
        }
    }

    fun setCinemaOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.35f, 1.0f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaOpacity = clamped) }
        }
    }

    fun setCinemaMatchVideoMotion(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaMatchVideoMotion = enabled) }
        }
    }

    fun setCinemaColorMode(mode: KineticLyricColorMode) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaColorMode = mode) }
        }
    }

    fun selectVisualizerVideo(videoId: String) {
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(
                    selectedVideoId = videoId,
                    styleIndex = VisualizerStyle.VIDEO_BACKGROUND.index
                )
            }
        }
    }

    fun importUserVisualizerVideo(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val imported = VideoLibraryManager.importUserVideo(app, uri) ?: return@launch
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(
                    userVideos = cfg.userVideos + imported,
                    selectedVideoId = imported.id,
                    styleIndex = VisualizerStyle.VIDEO_BACKGROUND.index
                )
            }
        }
    }

    fun deleteUserVisualizerVideo(videoId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val target = visualizerConfig.value.userVideos.firstOrNull { it.id == videoId }
            if (target != null) {
                VideoLibraryManager.deleteUserVideo(target)
            }
            repo.updateVisualizerConfig { cfg ->
                val remaining = cfg.userVideos.filterNot { it.id == videoId }
                val fallbackId = if (cfg.selectedVideoId == videoId) {
                    remaining.firstOrNull()?.id ?: BUNDLED_VISUALIZER_VIDEOS.first().id
                } else {
                    cfg.selectedVideoId
                }
                cfg.copy(
                    userVideos = remaining,
                    selectedVideoId = fallbackId
                )
            }
        }
    }

    fun setVideoBrightness(brightness: Float) {
        val clamped = brightness.coerceIn(0.20f, 1.00f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(videoBrightness = clamped) }
        }
    }

    fun setVideoBassBoostEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(videoBassBoostEnabled = enabled) }
        }
    }

    fun setVideoBassBoostIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(videoBassBoostIntensity = clamped) }
        }
    }
}
