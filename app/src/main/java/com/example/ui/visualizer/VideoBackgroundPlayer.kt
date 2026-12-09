package com.example.ui.visualizer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.LruCache
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.VisualizerVideoItem
import java.io.File
import java.util.UUID
import kotlin.math.max

data class VideoTransformSpec(
    val scaleX: Float,
    val scaleY: Float,
    val rotationDegrees: Float
)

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

private fun applyTextureVideoTransform(
    textureView: TextureView,
    videoWidth: Int,
    videoHeight: Int
) {
    val vw = textureView.width.toFloat()
    val vh = textureView.height.toFloat()
    if (vw <= 0f || vh <= 0f || videoWidth <= 0 || videoHeight <= 0) return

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
}

object VideoLibraryManager {
    private val thumbnailCache = LruCache<String, Bitmap>(16)

    fun resolveRawResId(rawResName: String?): Int? = when (rawResName) {
        "video_storm_blue" -> R.raw.video_storm_blue
        "video_plasma_red" -> R.raw.video_plasma_red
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

    fun releasePlayerOnly() {
        isPrepared = false
        videoWidth = 0
        videoHeight = 0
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
        applyTextureVideoTransform(tv, holder.videoWidth, holder.videoHeight)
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
        applyTextureVideoTransform(tv, width, height)
    }
    player.setOnPreparedListener { mp ->
        holder.isPrepared = true
        if (mp.videoWidth > 0 && mp.videoHeight > 0) {
            holder.videoWidth = mp.videoWidth
            holder.videoHeight = mp.videoHeight
            applyTextureVideoTransform(tv, mp.videoWidth, mp.videoHeight)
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentVideo by rememberUpdatedState(video)
    val holder = remember { VideoPlayerHolder() }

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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("looped_video_background_surface")
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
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
                            applyTextureVideoTransform(this@apply, holder.videoWidth, holder.videoHeight)
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            holder.releaseAll()
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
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
    }
}
