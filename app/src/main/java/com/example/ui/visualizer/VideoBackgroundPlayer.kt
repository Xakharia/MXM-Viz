package com.example.ui.visualizer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.LruCache
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.AudioAnalysisFrame
import com.example.model.VideoMotionFrame
import com.example.model.VisualizerVideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

data class VideoTransformSpec(
    val scaleX: Float,
    val scaleY: Float,
    val rotationDegrees: Float
)

data class VideoBrightnessEffect(
    val dimAlpha: Float,
    val flashAlpha: Float,
    val effectiveScale: Float
)

/**
 * Computes video dimming scrim alpha (from 20%..100% brightness) and the extra luminance
 * lift/flash triggered by bass hits when [bassBoostEnabled] is active.
 */
fun computeVideoBrightnessAndFlash(
    baseBrightness: Float,
    bassEnergy: Float,
    kickEnergy: Float,
    isBeat: Boolean,
    bassBoostEnabled: Boolean,
    boostIntensity: Float
): VideoBrightnessEffect {
    val base = baseBrightness.coerceIn(0.20f, 1.00f)
    val bassDrive = if (bassBoostEnabled) {
        val strength = boostIntensity.coerceIn(0f, 1f)
        val rawHit = maxOf(
            kickEnergy.coerceIn(0f, 1f),
            bassEnergy.coerceIn(0f, 1f) * 0.92f,
            if (isBeat) 0.72f else 0f
        )
        (rawHit * strength).coerceIn(0f, 1f)
    } else {
        0f
    }
    val liftedBrightness = (base + bassDrive * (1.0f - base * 0.65f) * 0.68f).coerceIn(0.20f, 1.35f)
    val dimAlpha = (1.0f - liftedBrightness.coerceAtMost(1.0f)).coerceIn(0f, 0.80f)
    val flashAlpha = (bassDrive * (0.24f + 0.14f * base)).coerceIn(0f, 0.42f)
    val effectiveScale = 1.0f + bassDrive * 0.025f
    return VideoBrightnessEffect(
        dimAlpha = dimAlpha,
        flashAlpha = flashAlpha,
        effectiveScale = effectiveScale
    )
}

/**
 * Computes a center-crop TextureView transform matrix specification so that:
 * - Landscape video (e.g., 16:9) in portrait container rotates 90 degrees and fills the screen.
 * - Portrait video (e.g., 9:16) in landscape container rotates 90 degrees and fills the screen.
 * - Matching orientations scale proportionally with center-crop to fill 100% of the stage.
 */
fun computeVideoFillTransform(
    viewWidth: Float,
    viewHeight: Float,
    videoWidth: Float,
    videoHeight: Float
): VideoTransformSpec {
    if (viewWidth <= 0f || viewHeight <= 0f || videoWidth <= 0f || videoHeight <= 0f) {
        return VideoTransformSpec(scaleX = 1f, scaleY = 1f, rotationDegrees = 0f)
    }

    val isVideoLandscape = videoWidth > videoHeight * 1.02f
    val isVideoPortrait = videoHeight > videoWidth * 1.02f
    val isViewPortrait = viewHeight > viewWidth * 1.02f
    val isViewLandscape = viewWidth > viewHeight * 1.02f

    val needsRotate90 = (isVideoLandscape && isViewPortrait) || (isVideoPortrait && isViewLandscape)

    return if (needsRotate90) {
        val cropScale = max(viewWidth / videoHeight, viewHeight / videoWidth)
        val preScaleX = (videoWidth * cropScale) / viewWidth
        val preScaleY = (videoHeight * cropScale) / viewHeight
        VideoTransformSpec(
            scaleX = preScaleX,
            scaleY = preScaleY,
            rotationDegrees = 90f
        )
    } else {
        val cropScale = max(viewWidth / videoWidth, viewHeight / videoHeight)
        val preScaleX = (videoWidth * cropScale) / viewWidth
        val preScaleY = (videoHeight * cropScale) / viewHeight
        VideoTransformSpec(
            scaleX = preScaleX,
            scaleY = preScaleY,
            rotationDegrees = 0f
        )
    }
}

object VideoMotionBus {
    private val _motionFrame = MutableStateFlow(VideoMotionFrame())
    val motionFrame: StateFlow<VideoMotionFrame> = _motionFrame.asStateFlow()

    fun updateSmoothed(raw: VideoMotionFrame) {
        val prev = _motionFrame.value
        val alpha = 0.28f
        _motionFrame.value = VideoMotionFrame(
            dx = (prev.dx + (raw.dx - prev.dx) * alpha).coerceIn(-1f, 1f),
            dy = (prev.dy + (raw.dy - prev.dy) * alpha).coerceIn(-1f, 1f),
            zoom = (prev.zoom + (raw.zoom - prev.zoom) * alpha).coerceIn(-1f, 1f),
            energy = (prev.energy + (raw.energy - prev.energy) * 0.34f).coerceIn(0f, 1f),
            isTracking = raw.isTracking
        )
    }

    fun reset() {
        if (_motionFrame.value.isTracking || _motionFrame.value.energy != 0f) {
            _motionFrame.value = VideoMotionFrame()
        }
    }
}

/**
 * Estimates dominant screen-space horizontal/vertical drift (dx, dy), radial expansion (zoom),
 * and frame-to-frame motion energy from consecutive downsampled luma grids using global Lucas-Kanade
 * gradient flow. Accounts for 90-degree TextureView rotation when matching aspect ratios.
 */
fun computeVideoMotionEstimate(
    prevLuma: FloatArray,
    currLuma: FloatArray,
    width: Int,
    height: Int,
    rotationDegrees: Float = 0f
): VideoMotionFrame {
    if (width < 4 || height < 4 || prevLuma.size < width * height || currLuma.size < width * height) {
        return VideoMotionFrame(isTracking = false)
    }

    var sumGx2 = 0f
    var sumGy2 = 0f
    var sumGxGy = 0f
    var sumGxDt = 0f
    var sumGyDt = 0f
    var sumRadialFlow = 0f
    var sumAbsDt = 0f
    var count = 0

    val cx = (width - 1) * 0.5f
    val cy = (height - 1) * 0.5f

    for (y in 1 until height - 1) {
        val row = y * width
        val ny = (y - cy) / cy.coerceAtLeast(1f)
        for (x in 1 until width - 1) {
            val idx = row + x
            val gx = (currLuma[idx + 1] - currLuma[idx - 1]) * 0.5f
            val gy = (currLuma[idx + width] - currLuma[idx - width]) * 0.5f
            val dt = currLuma[idx] - prevLuma[idx]

            sumGx2 += gx * gx
            sumGy2 += gy * gy
            sumGxGy += gx * gy
            sumGxDt += gx * dt
            sumGyDt += gy * dt
            sumAbsDt += abs(dt)

            val nx = (x - cx) / cx.coerceAtLeast(1f)
            val radGrad = nx * gx + ny * gy
            sumRadialFlow += -dt * radGrad
            count++
        }
    }

    if (count == 0) return VideoMotionFrame(isTracking = true)

    // Solve damped 2x2 normal equations for global translation (vx, vy)
    val damping = 0.04f * count
    val a = sumGx2 + damping
    val b = sumGxGy
    val d = sumGy2 + damping
    val det = a * d - b * b

    var rawVx = 0f
    var rawVy = 0f
    if (abs(det) > 1e-6f) {
        rawVx = (-(d * sumGxDt - b * sumGyDt) / det)
        rawVy = (-(-b * sumGxDt + a * sumGyDt) / det)
    }

    // Rotate flow vector if the TextureView rotated the video 90 degrees clockwise
    val (screenDx, screenDy) = if (abs(rotationDegrees - 90f) < 1f) {
        -rawVy to rawVx
    } else {
        rawVx to rawVy
    }

    val mag = sqrt(screenDx * screenDx + screenDy * screenDy)
    val normScale = if (mag > 1.5f) 1.5f / mag else 1f
    val dx = (screenDx * normScale * 0.85f).coerceIn(-1f, 1f)
    val dy = (screenDy * normScale * 0.85f).coerceIn(-1f, 1f)
    val zoom = ((sumRadialFlow / count) * 28f).coerceIn(-1f, 1f)
    val energy = ((sumAbsDt / count) * 5.2f).coerceIn(0f, 1f)

    return VideoMotionFrame(
        dx = dx,
        dy = dy,
        zoom = zoom,
        energy = energy,
        isTracking = true
    )
}

private fun applyTextureVideoTransform(
    textureView: TextureView,
    videoWidth: Int,
    videoHeight: Int
): Float {
    val vw = textureView.width.toFloat()
    val vh = textureView.height.toFloat()
    if (vw <= 0f || vh <= 0f || videoWidth <= 0 || videoHeight <= 0) return 0f

    val spec = computeVideoFillTransform(
        viewWidth = vw,
        viewHeight = vh,
        videoWidth = videoWidth.toFloat(),
        videoHeight = videoHeight.toFloat()
    )
    val cx = vw * 0.5f
    val cy = vh * 0.5f
    val matrix = Matrix().apply {
        setScale(spec.scaleX, spec.scaleY, cx, cy)
        if (spec.rotationDegrees != 0f) {
            postRotate(spec.rotationDegrees, cx, cy)
        }
    }
    textureView.setTransform(matrix)
    return spec.rotationDegrees
}

object VideoLibraryManager {
    private val thumbnailCache = LruCache<String, Bitmap>(16)

    fun resolveRawResId(rawResName: String?): Int? = when (rawResName) {
        "video_storm_blue" -> R.raw.video_storm_blue
        "video_plasma_red" -> R.raw.video_plasma_red
        "video_radial_fume" -> R.raw.video_radial_fume
        "video_sapphire_wisp" -> R.raw.video_sapphire_wisp
        else -> null
    }

    fun importUserVideo(context: Context, uri: Uri): VisualizerVideoItem? {
        val resolver = context.contentResolver
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val colIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (colIdx >= 0) cursor.getString(colIdx) else null
                } else null
            }
        }.getOrNull()

        val cleanedTitle = displayName
            ?.substringBeforeLast('.')
            ?.replace('_', ' ')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "Custom Video"

        val dir = File(context.filesDir, "visualizer_videos").apply {
            if (!exists()) mkdirs()
        }
        val destFile = File(dir, "${UUID.randomUUID()}.mp4")

        val copied = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
                true
            } ?: false
        }.getOrDefault(false)

        if (!copied || !destFile.exists() || destFile.length() <= 0L) {
            runCatching { destFile.delete() }
            return null
        }

        val durationMs = extractDurationMs(destFile.absolutePath)
        return VisualizerVideoItem(
            id = "user_${UUID.randomUUID()}",
            title = cleanedTitle,
            isBundled = false,
            filePath = destFile.absolutePath,
            durationMs = durationMs
        )
    }

    fun deleteUserVideo(item: VisualizerVideoItem) {
        if (item.isBundled) return
        val path = item.filePath ?: return
        runCatching {
            File(path).takeIf { it.exists() }?.delete()
        }
        thumbnailCache.remove(cacheKey(item))
    }

    fun loadVideoThumbnail(context: Context, item: VisualizerVideoItem): Bitmap? {
        val key = cacheKey(item)
        thumbnailCache.get(key)?.let { return it }

        val retriever = MediaMetadataRetriever()
        val bitmap = try {
            if (item.isBundled) {
                val resId = resolveRawResId(item.rawResName) ?: return null
                context.resources.openRawResourceFd(resId).use { afd ->
                    retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                }
            } else {
                val path = item.filePath ?: return null
                val file = File(path)
                if (!file.exists()) return null
                retriever.setDataSource(file.absolutePath)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    500_000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    320,
                    320
                ) ?: retriever.getFrameAtTime(0L)
            } else {
                retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L)
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }

        if (bitmap != null) {
            thumbnailCache.put(key, bitmap)
        }
        return bitmap
    }

    private fun extractDurationMs(filePath: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(filePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun cacheKey(item: VisualizerVideoItem): String =
        "${item.id}_${item.filePath ?: item.rawResName.orEmpty()}"
}

private class VideoPlayerHolder {
    var mediaPlayer: MediaPlayer? = null
    var surface: Surface? = null
    var surfaceTexture: SurfaceTexture? = null
    var textureView: TextureView? = null
    var isPrepared: Boolean = false
    var isPausedByLifecycle: Boolean = false
    var loadedVideoKey: String? = null
    var videoWidth: Int = 0
    var videoHeight: Int = 0
    var appliedRotationDegrees: Float = 0f
    var lastMotionSampleMs: Long = 0L
    var prevLuma: FloatArray? = null
    val currLuma = FloatArray(24 * 16)
    val pixelBuffer = IntArray(24 * 16)

    fun releasePlayerOnly() {
        isPrepared = false
        videoWidth = 0
        videoHeight = 0
        appliedRotationDegrees = 0f
        prevLuma = null
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.reset() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
    }

    fun releaseAll() {
        releasePlayerOnly()
        runCatching { surface?.release() }
        surface = null
        surfaceTexture = null
        loadedVideoKey = null
        VideoMotionBus.reset()
    }

    fun startIfReady() {
        val player = mediaPlayer ?: return
        if (!isPrepared || isPausedByLifecycle) return
        runCatching {
            if (!player.isPlaying) {
                player.start()
            }
        }
    }

    fun pauseForLifecycle() {
        isPausedByLifecycle = true
        VideoMotionBus.reset()
        runCatching {
            if (mediaPlayer?.isPlaying == true) {
                mediaPlayer?.pause()
            }
        }
    }

    fun resumeFromLifecycle() {
        isPausedByLifecycle = false
        startIfReady()
    }
}

private fun bindAndPrepareVideo(
    context: Context,
    holder: VideoPlayerHolder,
    video: VisualizerVideoItem
) {
    val tv = holder.textureView ?: return
    val surf = holder.surface ?: return
    val key = "${video.id}|${video.rawResName.orEmpty()}|${video.filePath.orEmpty()}"
    if (holder.loadedVideoKey == key && holder.mediaPlayer != null) {
        holder.appliedRotationDegrees = applyTextureVideoTransform(tv, holder.videoWidth, holder.videoHeight)
        holder.startIfReady()
        return
    }

    holder.releasePlayerOnly()
    holder.loadedVideoKey = key

    val player = MediaPlayer()
    holder.mediaPlayer = player

    val configured = runCatching {
        if (video.isBundled) {
            val resId = VideoLibraryManager.resolveRawResId(video.rawResName) ?: return@runCatching false
            context.resources.openRawResourceFd(resId).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            true
        } else {
            val path = video.filePath ?: return@runCatching false
            val file = File(path)
            if (!file.exists()) return@runCatching false
            player.setDataSource(file.absolutePath)
            true
        }
    }.getOrDefault(false)

    if (!configured) {
        holder.releasePlayerOnly()
        return
    }

    player.setSurface(surf)
    player.isLooping = true
    player.setVolume(0f, 0f)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
        runCatching { player.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT) }
    }
    player.setOnVideoSizeChangedListener { _, width, height ->
        holder.videoWidth = width
        holder.videoHeight = height
        holder.appliedRotationDegrees = applyTextureVideoTransform(tv, width, height)
    }
    player.setOnPreparedListener { mp ->
        holder.isPrepared = true
        if (mp.videoWidth > 0 && mp.videoHeight > 0) {
            holder.videoWidth = mp.videoWidth
            holder.videoHeight = mp.videoHeight
            holder.appliedRotationDegrees = applyTextureVideoTransform(tv, mp.videoWidth, mp.videoHeight)
        }
        holder.startIfReady()
    }
    player.setOnErrorListener { _, _, _ ->
        holder.isPrepared = false
        true
    }
    runCatching { player.prepareAsync() }
}

@Composable
fun LoopedVideoBackgroundSurface(
    video: VisualizerVideoItem,
    modifier: Modifier = Modifier,
    trackMotion: Boolean = false,
    brightness: Float = 0.80f,
    bassBoostEnabled: Boolean = true,
    bassBoostIntensity: Float = 0.55f,
    audioFrameProvider: () -> AudioAnalysisFrame = { AudioAnalysisFrame() }
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentVideo by rememberUpdatedState(video)
    val currentTrackMotion by rememberUpdatedState(trackMotion)
    val currentFrameProvider by rememberUpdatedState(audioFrameProvider)
    val holder = remember { VideoPlayerHolder() }
    var bassEnvelope by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(trackMotion) {
        if (!trackMotion) {
            holder.prevLuma = null
            VideoMotionBus.reset()
        }
    }

    LaunchedEffect(bassBoostEnabled) {
        if (!bassBoostEnabled) {
            bassEnvelope = 0f
            return@LaunchedEffect
        }
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                val dt = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                lastNs = nowNs
                val af = currentFrameProvider()
                val instant = maxOf(
                    af.kick.coerceIn(0f, 1f),
                    af.bass.coerceIn(0f, 1f) * 0.90f,
                    if (af.isBeat) 0.72f else 0f
                )
                val next = if (instant >= bassEnvelope) {
                    bassEnvelope + (instant - bassEnvelope) * (1f - exp(-28f * dt))
                } else {
                    bassEnvelope * exp(-11.5f * dt)
                }
                bassEnvelope = if (next < 0.005f) 0f else next.coerceIn(0f, 1f)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> holder.pauseForLifecycle()
                Lifecycle.Event.ON_RESUME -> holder.resumeFromLifecycle()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            holder.releaseAll()
        }
    }

    val brightnessEffect = computeVideoBrightnessAndFlash(
        baseBrightness = brightness,
        bassEnergy = bassEnvelope,
        kickEnergy = bassEnvelope,
        isBeat = false,
        bassBoostEnabled = bassBoostEnabled,
        boostIntensity = bassBoostIntensity
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("looped_video_background_surface")
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = brightnessEffect.effectiveScale,
                    scaleY = brightnessEffect.effectiveScale
                ),
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = true
                    holder.textureView = this
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                            holder.surfaceTexture = st
                            runCatching { holder.surface?.release() }
                            holder.surface = Surface(st)
                            bindAndPrepareVideo(ctx, holder, currentVideo)
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                            holder.appliedRotationDegrees =
                                applyTextureVideoTransform(this@apply, holder.videoWidth, holder.videoHeight)
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            holder.releaseAll()
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                            if (!currentTrackMotion || !isAvailable) return
                            val now = SystemClock.uptimeMillis()
                            if (now - holder.lastMotionSampleMs < 50L) return
                            holder.lastMotionSampleMs = now

                            val sampleW = 24
                            val sampleH = 16
                            val bmp = runCatching { getBitmap(sampleW, sampleH) }.getOrNull() ?: return
                            try {
                                bmp.getPixels(holder.pixelBuffer, 0, sampleW, 0, 0, sampleW, sampleH)
                                val curr = holder.currLuma
                                for (i in 0 until sampleW * sampleH) {
                                    val px = holder.pixelBuffer[i]
                                    val r = (px ushr 16) and 0xFF
                                    val g = (px ushr 8) and 0xFF
                                    val b = px and 0xFF
                                    curr[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                                }
                                val prev = holder.prevLuma
                                if (prev == null) {
                                    holder.prevLuma = curr.copyOf()
                                } else {
                                    val est = computeVideoMotionEstimate(
                                        prevLuma = prev,
                                        currLuma = curr,
                                        width = sampleW,
                                        height = sampleH,
                                        rotationDegrees = holder.appliedRotationDegrees
                                    )
                                    VideoMotionBus.updateSmoothed(est)
                                    curr.copyInto(prev)
                                }
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
            },
            update = { textureView ->
                holder.textureView = textureView
                if (textureView.isAvailable && holder.surface != null) {
                    bindAndPrepareVideo(context, holder, video)
                }
            }
        )

        if (brightnessEffect.dimAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = brightnessEffect.dimAlpha))
            )
        }

        if (brightnessEffect.flashAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = brightnessEffect.flashAlpha),
                                Color.White.copy(alpha = brightnessEffect.flashAlpha * 0.42f)
                            )
                        )
                    )
            )
        }
    }
}
