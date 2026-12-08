package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.example.model.PlaybackMetadata
import com.example.model.PlaybackStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BuiltinAudioPlayer(
    private val context: Context,
    private val onPcmFrame: (ShortArray, Int, Int) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var playJob: Job? = null
    private var audioTrack: AudioTrack? = null

    private val _playbackState = MutableStateFlow(PlaybackMetadata())
    val playbackState: StateFlow<PlaybackMetadata> = _playbackState.asStateFlow()

    private var localFileUri: Uri? = null
    val currentUri: Uri? get() = localFileUri
    @Volatile
    private var pendingSeekUs: Long? = null
    @Volatile
    private var preferredDevice: AudioDeviceInfo? = null

    fun setPreferredOutputDevice(device: AudioDeviceInfo?) {
        preferredDevice = device
        runCatching { audioTrack?.setPreferredDevice(device) }
    }

    fun playLocalFile(uri: Uri, startPositionMs: Long = 0L) {
        localFileUri = uri
        pendingSeekUs = if (startPositionMs > 0L) startPositionMs * 1000L else null
        val meta = extractFileMetadata(uri)
        LocalAudioLibrary.rememberTrack(context, uri, meta)
        startLocalFilePlayback(uri, meta)
    }

    fun registerLocalFile(uri: Uri): LocalAudioTrack {
        val meta = extractFileMetadata(uri)
        LocalAudioLibrary.rememberTrack(context, uri, meta)
        return LocalAudioTrack(
            uriString = uri.toString(),
            title = meta.title,
            artist = meta.artist,
            album = meta.album,
            durationMs = meta.durationMs
        )
    }

    fun togglePlayPause() {
        val current = _playbackState.value
        if (current.isPlaying) {
            pause()
        } else {
            val resumeMs = current.positionMs
            localFileUri?.let { playLocalFile(it, resumeMs) }
        }
    }

    fun seekTo(positionMs: Long) {
        val dur = _playbackState.value.durationMs
        val clamped = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        pendingSeekUs = clamped * 1000L
        _playbackState.value = _playbackState.value.copy(
            positionMs = clamped,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun pause() {
        playJob?.cancel()
        playJob = null
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        }
        audioTrack = null
        _playbackState.value = _playbackState.value.copy(
            isPlaying = false,
            status = if (localFileUri != null) PlaybackStatus.PAUSED else PlaybackStatus.IDLE,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun release() {
        pause()
    }

    private fun startLocalFilePlayback(uri: Uri, meta: PlaybackMetadata) {
        pause()
        playJob = scope.launch(Dispatchers.IO) {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            var track: AudioTrack? = null
            try {
                extractor.setDataSource(context, uri, null)
                var audioTrackIndex = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        format = fmt
                        break
                    }
                }
                if (audioTrackIndex == -1 || format == null) {
                    _playbackState.value = PlaybackMetadata()
                    return@launch
                }
                extractor.selectTrack(audioTrackIndex)
                val initialSeekUs = pendingSeekUs
                if (initialSeekUs != null) {
                    pendingSeekUs = null
                    extractor.seekTo(initialSeekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                }
                val mime = format.getString(MediaFormat.KEY_MIME)!!
                val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

                val channelMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
                val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(channelMask)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf.coerceAtLeast(4096) * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                audioTrack = track
                preferredDevice?.let { dev -> runCatching { track.setPreferredDevice(dev) } }
                track.play()

                _playbackState.value = meta.copy(
                    positionMs = (initialSeekUs ?: 0L) / 1000L,
                    isPlaying = true,
                    status = PlaybackStatus.PLAYING,
                    audioSessionId = track.audioSessionId
                )

                codec = MediaCodec.createDecoderByType(mime).apply {
                    configure(format, null, null, 0)
                    start()
                }
                val info = MediaCodec.BufferInfo()
                var eos = false
                while (isActive && !eos) {
                    val seekTargetUs = pendingSeekUs
                    if (seekTargetUs != null) {
                        pendingSeekUs = null
                        extractor.seekTo(seekTargetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        codec.flush()
                        eos = false
                    }
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }

                    var outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    while (outIdx >= 0 && isActive) {
                        val outBuf: ByteBuffer = codec.getOutputBuffer(outIdx)!!
                        outBuf.order(ByteOrder.LITTLE_ENDIAN)
                        val shortCount = info.size / 2
                        val pcm = ShortArray(shortCount)
                        outBuf.asShortBuffer().get(pcm)
                        onPcmFrame(pcm, shortCount, channels.coerceAtLeast(1))
                        track.write(pcm, 0, shortCount)
                        _playbackState.value = _playbackState.value.copy(
                            positionMs = info.presentationTimeUs / 1000L,
                            updatedAtMs = System.currentTimeMillis()
                        )
                        codec.releaseOutputBuffer(outIdx, false)
                        outIdx = codec.dequeueOutputBuffer(info, 0)
                    }
                }
            } catch (e: Exception) {
                Log.e("BuiltinAudioPlayer", "Local decode error: ${e.message}")
            } finally {
                runCatching { codec?.stop(); codec?.release() }
                runCatching { extractor.release() }
                runCatching { track?.stop(); track?.release() }
                _playbackState.value = _playbackState.value.copy(
                    isPlaying = false,
                    status = PlaybackStatus.STOPPED
                )
            }
        }
    }

    private fun extractFileMetadata(uri: Uri): PlaybackMetadata {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Local Audio"
            val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                ?: "Unknown Artist"
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: ""
            val duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val art = mmr.embeddedPicture
            PlaybackMetadata(
                packageName = context.packageName,
                appLabel = "Local Audio File",
                title = title,
                artist = artist,
                album = album,
                durationMs = duration,
                isPlaying = true,
                status = PlaybackStatus.PLAYING,
                artworkBytes = art
            )
        } catch (_: Exception) {
            PlaybackMetadata(
                packageName = context.packageName,
                appLabel = "Local Audio File",
                title = "Local Track"
            )
        } finally {
            runCatching { mmr.release() }
        }
    }
}
