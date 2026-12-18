package com.example.model

import androidx.compose.runtime.Immutable

enum class OutputDeviceType(val label: String, val shortLabel: String) {
    PHONE_SPEAKER("Smartphone Speakers", "Phone"),
    HEADPHONES_BLUETOOTH("Headphones & BT Earbuds", "Headphones"),
    EXTERNAL_SPEAKER("External Speakers", "External"),
    USB_DAC("USB DAC", "USB DAC"),
    CAR_AUDIO("Car Audio System", "Car Audio")
}

enum class AudioInputSource(val label: String, val description: String) {
    EXTERNAL_SESSION("External Player Session", "Hooks players broadcasting AudioEffect session IDs (e.g., Poweramp)"),
    PLAYBACK_CAPTURE("Internal Audio Capture", "Android 10+ AudioPlaybackCapture via MediaProjection & AudioRecord FFT"),
    MICROPHONE("Microphone Input", "Universal ambient audio capture via AudioRecord FFT"),
    LOCAL_FILE("Local Audio File", "Play & visualize an audio file from device storage")
}

enum class PlaybackStatus(val label: String) {
    PLAYING("Playing"),
    PAUSED("Paused"),
    STOPPED("Stopped"),
    IDLE("Idle")
}

@Immutable
data class PlaybackMetadata(
    val packageName: String = "",
    val appLabel: String = "No Media App",
    val title: String = "No Track Playing",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val audioSessionId: Int = 0,
    val artworkUri: String? = null,
    val artworkBytes: ByteArray? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Immutable
data class AudioAnalysisFrame(
    val spectrum: FloatArray = FloatArray(64),
    val waveform: FloatArray = FloatArray(128),
    val bass: Float = 0f,
    val mid: Float = 0f,
    val treble: Float = 0f,
    val rms: Float = 0f,
    val beatIntensity: Float = 0f,
    val isBeat: Boolean = false,
    val peakDb: Float = -60f,
    val leftDb: Float = -60f,
    val rightDb: Float = -60f,
    val leftLevel: Float = 0f,
    val rightLevel: Float = 0f,
    val rmsDb: Float = -60f,
    val leftRmsDb: Float = -60f,
    val rightRmsDb: Float = -60f,
    val leftRmsLevel: Float = 0f,
    val rightRmsLevel: Float = 0f,
    val isTrueStereo: Boolean = false,
    val kick: Float = 0f,
    val snare: Float = 0f,
    val hat: Float = 0f,
    val vocal: Float = 0f,
    val kickCount: Int = 0,
    val snareCount: Int = 0,
    val hatCount: Int = 0,
    val timestampMs: Long = System.currentTimeMillis()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioAnalysisFrame) return false
        return timestampMs == other.timestampMs &&
            rms == other.rms &&
            beatIntensity == other.beatIntensity &&
            leftDb == other.leftDb &&
            rightDb == other.rightDb &&
            leftRmsDb == other.leftRmsDb &&
            rightRmsDb == other.rightRmsDb &&
            isTrueStereo == other.isTrueStereo &&
            kick == other.kick &&
            snare == other.snare &&
            hat == other.hat &&
            vocal == other.vocal &&
            kickCount == other.kickCount &&
            snareCount == other.snareCount &&
            hatCount == other.hatCount
    }

    override fun hashCode(): Int {
        var result = timestampMs.hashCode()
        result = 31 * result + rms.hashCode()
        result = 31 * result + leftDb.hashCode()
        result = 31 * result + rightDb.hashCode()
        result = 31 * result + leftRmsDb.hashCode()
        result = 31 * result + rightRmsDb.hashCode()
        result = 31 * result + kick.hashCode()
        result = 31 * result + snare.hashCode()
        result = 31 * result + hat.hashCode()
        result = 31 * result + vocal.hashCode()
        result = 31 * result + kickCount
        result = 31 * result + snareCount
        result = 31 * result + hatCount
        return result
    }
}
