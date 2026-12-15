package com.example.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.Visualizer
import android.media.projection.MediaProjection
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.model.AudioAnalysisFrame
import com.example.model.AudioInputSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AudioAnalysisEngine(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fftProcessor = FftProcessor()

    private val _analysisFrame = MutableStateFlow(AudioAnalysisFrame())
    val analysisFrame: StateFlow<AudioAnalysisFrame> = _analysisFrame.asStateFlow()

    private val _activeSource = MutableStateFlow(AudioInputSource.EXTERNAL_SESSION)
    val activeSource: StateFlow<AudioInputSource> = _activeSource.asStateFlow()

    private val _statusText = MutableStateFlow("Ready for External Player Session")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val _hasActiveProjection = MutableStateFlow(false)
    val hasActiveProjection: StateFlow<Boolean> = _hasActiveProjection.asStateFlow()

    @Volatile var sensitivity: Float = 1.1f
    @Volatile var drumSensitivity: Float = 1.0f
    @Volatile var frequencyTilt: Float = 0.0f

    private var captureJob: Job? = null
    private var visualizer: Visualizer? = null
    private var audioRecord: AudioRecord? = null
    private var mediaProjection: MediaProjection? = null

    fun submitInternalPcm(pcm: ShortArray, length: Int, channels: Int = 1) {
        if (_activeSource.value == AudioInputSource.LOCAL_FILE) {
            _analysisFrame.value = fftProcessor.processInterleavedPcm16(
                pcm = pcm,
                length = length,
                channels = channels,
                sensitivity = sensitivity,
                frequencyTilt = frequencyTilt,
                drumSensitivity = drumSensitivity
            )
        }
    }

    fun switchSource(
        source: AudioInputSource,
        externalSessionId: Int = 0,
        projection: MediaProjection? = null
    ) {
        stopExternalCapture()
        _activeSource.value = source

        when (source) {
            AudioInputSource.PLAYBACK_CAPTURE -> {
                val activeProj = projection ?: mediaProjection
                if (activeProj != null) {
                    mediaProjection = activeProj
                    _hasActiveProjection.value = true
                    startPlaybackCapture(activeProj)
                } else {
                    _hasActiveProjection.value = false
                    _statusText.value = "Internal Audio Capture awaits authorization"
                }
            }
            AudioInputSource.MICROPHONE -> {
                startMicCapture()
            }
            AudioInputSource.EXTERNAL_SESSION -> {
                startSessionVisualizer(externalSessionId)
            }
            AudioInputSource.LOCAL_FILE -> {
                _statusText.value = "Local Audio File DSP Ready"
            }
        }
    }

    private fun startSessionVisualizer(sessionId: Int) {
        if (!hasRecordAudioPermission()) {
            _statusText.value = "Grant RECORD_AUDIO permission to attach Visualizer"
            return
        }
        val requestedSession = sessionId.coerceAtLeast(0)
        var attachedSession = requestedSession
        val visResult = runCatching {
            createConfiguredVisualizer(requestedSession)
        }.recoverCatching { firstErr ->
            if (requestedSession > 0) {
                Log.w("AudioAnalysisEngine", "Session $requestedSession attach failed (${firstErr.message}), falling back to mix 0")
                attachedSession = 0
                createConfiguredVisualizer(0)
            } else {
                throw firstErr
            }
        }

        visResult.onSuccess { vis ->
            visualizer = vis
            _statusText.value = if (attachedSession > 0) {
                "Session $attachedSession Active (Stereo)"
            } else {
                "Output Mix Active (Stereo)"
            }
            captureJob = scope.launch {
                val captureSize = vis.captureSize
                val rawRate = runCatching { vis.samplingRate }.getOrDefault(44_100_000)
                val visSampleRateHz = when {
                    rawRate >= 1_000_000 -> rawRate / 1000f
                    rawRate in 8_000..192_000 -> rawRate.toFloat()
                    else -> 44100f
                }
                val fft = ByteArray(captureSize)
                val wave = ByteArray(captureSize)
                val peakRms = Visualizer.MeasurementPeakRms()
                while (isActive) {
                    val r1 = vis.getFft(fft)
                    val r2 = vis.getWaveForm(wave)
                    val mStatus = runCatching { vis.getMeasurementPeakRms(peakRms) }.getOrDefault(Visualizer.ERROR)
                    val measuredPeakDb = if (mStatus == Visualizer.SUCCESS && peakRms.mPeak in -9599..500) {
                        (peakRms.mPeak / 100f).coerceIn(-60f, 0f)
                    } else {
                        null
                    }
                    val measuredRmsDb = if (mStatus == Visualizer.SUCCESS && peakRms.mRms in -9599..500) {
                        (peakRms.mRms / 100f).coerceIn(-60f, 0f)
                    } else {
                        null
                    }
                    if (r1 == Visualizer.SUCCESS || r2 == Visualizer.SUCCESS) {
                        _analysisFrame.value = fftProcessor.processFftBytes(
                            fftBytes = fft,
                            waveformBytes = if (r2 == Visualizer.SUCCESS) wave else null,
                            sensitivity = sensitivity,
                            frequencyTilt = frequencyTilt,
                            measuredPeakDb = measuredPeakDb,
                            measuredRmsDb = measuredRmsDb,
                            sampleRateHz = visSampleRateHz,
                            fftCaptureSize = captureSize,
                            drumSensitivity = drumSensitivity
                        )
                    }
                    delay(16)
                }
            }
        }.onFailure {
            Log.w("AudioAnalysisEngine", "Visualizer attach failed: ${it.message}")
            _statusText.value = "Session Visualizer unavailable (${it.message})"
        }
    }

    private fun createConfiguredVisualizer(sessionId: Int): Visualizer {
        return Visualizer(sessionId).apply {
            captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
            runCatching { scalingMode = Visualizer.SCALING_MODE_AS_PLAYED }
            runCatching { measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS }
            enabled = true
        }
    }

    @SuppressLint("MissingPermission")
    private fun startPlaybackCapture(projection: MediaProjection) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _statusText.value = "AudioPlaybackCapture requires Android 10+"
            return
        }
        if (!hasRecordAudioPermission()) {
            _statusText.value = "Grant RECORD_AUDIO permission for Internal Audio Capture"
            return
        }

        runCatching {
            val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()

            val sampleRate = 44100
            var channelCount = 2
            var channelMask = AudioFormat.CHANNEL_IN_STEREO
            var minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                channelCount = 1
                channelMask = AudioFormat.CHANNEL_IN_MONO
                minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    channelMask,
                    AudioFormat.ENCODING_PCM_16BIT
                )
            }
            val safeMinBuf = minBuf.coerceAtLeast(2048 * channelCount)

            val record = AudioRecord.Builder()
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelMask)
                        .build()
                )
                .setBufferSizeInBytes(safeMinBuf * 2)
                .setAudioPlaybackCaptureConfig(config)
                .build()

            audioRecord = record
            record.startRecording()
            _statusText.value = if (channelCount == 2) {
                "Internal Audio Capture (True Stereo L/R) Active"
            } else {
                "Internal Audio Capture (Mono) Active"
            }

            captureJob = scope.launch(Dispatchers.IO) {
                val buf = ShortArray(1024 * channelCount)
                while (isActive) {
                    val read = record.read(buf, 0, buf.size)
                    if (read >= 64 * channelCount) {
                        _analysisFrame.value = fftProcessor.processInterleavedPcm16(
                            pcm = buf,
                            length = read,
                            channels = channelCount,
                            sensitivity = sensitivity,
                            frequencyTilt = frequencyTilt,
                            drumSensitivity = drumSensitivity
                        )
                    }
                }
            }
        }.onFailure {
            _hasActiveProjection.value = false
            _statusText.value = "Internal Capture failed: ${it.message}"
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicCapture() {
        if (!hasRecordAudioPermission()) {
            _statusText.value = "Grant RECORD_AUDIO permission for Microphone mode"
            return
        }
        runCatching {
            val sampleRate = 44100
            var channelCount = 2
            var channelMask = AudioFormat.CHANNEL_IN_STEREO
            var minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            var record = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    channelMask,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull()

            if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { record?.release() }
                channelCount = 1
                channelMask = AudioFormat.CHANNEL_IN_MONO
                minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    channelMask,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(2048)
                record = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    channelMask,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }

            audioRecord = record
            record.startRecording()
            _statusText.value = if (channelCount == 2) {
                "Microphone Stereo AudioRecord FFT Active"
            } else {
                "Microphone Mono AudioRecord FFT Active"
            }

            captureJob = scope.launch(Dispatchers.IO) {
                val buf = ShortArray(1024 * channelCount)
                while (isActive) {
                    val read = record.read(buf, 0, buf.size)
                    if (read >= 64 * channelCount) {
                        _analysisFrame.value = fftProcessor.processInterleavedPcm16(
                            pcm = buf,
                            length = read,
                            channels = channelCount,
                            sensitivity = sensitivity,
                            frequencyTilt = frequencyTilt,
                            drumSensitivity = drumSensitivity
                        )
                    }
                }
            }
        }.onFailure {
            _statusText.value = "Microphone capture failed: ${it.message}"
        }
    }

    private fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun stopExternalCapture() {
        captureJob?.cancel()
        captureJob = null
        runCatching { visualizer?.enabled = false; visualizer?.release() }
        visualizer = null
        runCatching { audioRecord?.stop(); audioRecord?.release() }
        audioRecord = null
    }

    fun release() {
        stopExternalCapture()
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        _hasActiveProjection.value = false
    }
}
