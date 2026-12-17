package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import com.example.audio.AudioAnalysisEngine
import com.example.audio.AudioOutputMonitor
import com.example.audio.BuiltinAudioPlayer
import com.example.data.local.AppDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.repository.AudioRepository
import com.example.model.AudioInputSource
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.PlaybackStatus
import com.example.model.VisualizerConfig
import com.example.service.MediaSessionBridge
import com.example.ui.visualizer.extractAlbumArtPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AppContainer(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database = AppDatabase.getInstance(context)
    val prefs = UserPreferencesRepository(context)
    val repository = AudioRepository(database, prefs)

    val analysisEngine = AudioAnalysisEngine(context)
    val builtinPlayer = BuiltinAudioPlayer(context) { pcm, len, channels ->
        analysisEngine.submitInternalPcm(pcm, len, channels)
    }
    val outputMonitor = AudioOutputMonitor(context)

    @Volatile
    var targetFps: Int = 60
        private set

    val visualizerConfig: StateFlow<VisualizerConfig> = repository.visualizerConfig
        .stateIn(scope, SharingStarted.Eagerly, VisualizerConfig())

    val currentPlayback: StateFlow<PlaybackMetadata> = combine(
        builtinPlayer.playbackState,
        MediaSessionBridge.externalPlayback,
        analysisEngine.activeSource
    ) { internal, external, src ->
        when {
            src == AudioInputSource.LOCAL_FILE && internal.status != PlaybackStatus.IDLE -> internal
            external != null -> external
            internal.status != PlaybackStatus.IDLE -> internal
            else -> PlaybackMetadata()
        }
    }.stateIn(scope, SharingStarted.Eagerly, PlaybackMetadata())

    private val _lyricsState = MutableStateFlow(LyricsUiState())
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState

    private val defaultLauncherArtwork: Bitmap? by lazy {
        runCatching {
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeResource(context.resources, R.drawable.ic_launcher_art, opts)
        }.getOrNull()
    }

    val albumBitmap: StateFlow<Bitmap?> = currentPlayback.map { meta ->
        val decoded = meta.artworkBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
        decoded ?: defaultLauncherArtwork
    }.stateIn(scope, SharingStarted.Eagerly, defaultLauncherArtwork)

    val albumAccentColors: StateFlow<Pair<Color?, Color?>> = albumBitmap.map { bmp ->
        extractAlbumArtPalette(bmp)
    }.stateIn(scope, SharingStarted.Eagerly, null to null)

    private var lastFetchedTrackKey: String? = null

    init {
        outputMonitor.start()
        MediaSessionBridge.refreshAccessStatus(context)

        scope.launch {
            val savedSrc = repository.audioInputSource.first()
            val extId = MediaSessionBridge.externalSessionId.value
            analysisEngine.switchSource(savedSrc, externalSessionId = extId)
        }

        // Keep live playback position ticking for external MediaControllers while playing
        scope.launch {
            while (isActive) {
                delay(250)
                if (MediaSessionBridge.externalPlayback.value?.isPlaying == true) {
                    MediaSessionBridge.refreshLivePosition()
                }
            }
        }

        scope.launch {
            visualizerConfig.collect { cfg ->
                analysisEngine.sensitivity = cfg.sensitivity
                analysisEngine.drumSensitivity = cfg.drumSensitivity
                analysisEngine.frequencyTilt = cfg.frequencyTilt
                targetFps = cfg.targetFps
            }
        }

        // Auto-fetch lyrics when track changes & update active line index smoothly
        scope.launch {
            currentPlayback.collect { meta ->
                val hasRealTrack = meta.status != PlaybackStatus.IDLE &&
                    meta.title.isNotBlank() &&
                    meta.title != "No Track Playing" &&
                    meta.title != "No Track Metadata"
                if (hasRealTrack) {
                    val key = "${meta.artist}|${meta.title}"
                    val autoLyrics = repository.autoLyricsEnabled.first()
                    if (autoLyrics && key != lastFetchedTrackKey) {
                        lastFetchedTrackKey = key
                        loadLyricsFor(meta.title, meta.artist, (meta.durationMs / 1000L).toInt())
                    }
                    updateActiveLyricLine(meta.positionMs)
                }
            }
        }
    }

    fun onExternalAudioSessionOpened(sessionId: Int, @Suppress("UNUSED_PARAMETER") pkg: String?) {
        if (analysisEngine.activeSource.value == AudioInputSource.EXTERNAL_SESSION) {
            analysisEngine.switchSource(AudioInputSource.EXTERNAL_SESSION, externalSessionId = sessionId)
        }
    }

    fun loadLyricsFor(title: String, artist: String, durationSec: Int) {
        scope.launch {
            _lyricsState.value = _lyricsState.value.copy(isLoading = true, errorMessage = null)
            val result = repository.fetchLyrics(title, artist, durationSec)
            result.onSuccess { synced ->
                _lyricsState.value = _lyricsState.value.copy(
                    isLoading = false,
                    lyrics = synced,
                    errorMessage = null
                )
                updateActiveLyricLine(currentPlayback.value.positionMs)
            }.onFailure { err ->
                _lyricsState.value = _lyricsState.value.copy(
                    isLoading = false,
                    lyrics = null,
                    activeLineIndex = -1,
                    errorMessage = err.message ?: "Lyrics unavailable"
                )
            }
        }
    }

    fun adjustLyricsOffset(deltaMs: Long) {
        _lyricsState.value = _lyricsState.value.copy(
            syncOffsetMs = (_lyricsState.value.syncOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L)
        )
        updateActiveLyricLine(currentPlayback.value.positionMs)
    }

    private fun updateActiveLyricLine(positionMs: Long) {
        val state = _lyricsState.value
        val lines = state.lyrics?.lines ?: return
        if (lines.isEmpty()) return
        val adjusted = positionMs + state.syncOffsetMs
        var activeIdx = -1
        for (i in lines.indices) {
            if (lines[i].timeMs <= adjusted) activeIdx = i else break
        }
        if (activeIdx >= 0) {
            val endMs = lines[activeIdx].endTimeMs
            if (endMs != null && adjusted >= endMs) {
                activeIdx = -1
            }
        }
        if (activeIdx != state.activeLineIndex) {
            _lyricsState.value = state.copy(activeLineIndex = activeIdx)
        }
    }
}

class AAVisualizerApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
