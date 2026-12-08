package com.example.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.StatusBarNotification
import java.io.File
import com.example.model.PlaybackMetadata
import com.example.model.PlaybackStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

object MediaSessionBridge {
    private const val MAX_ARTWORK_DIMENSION_PX = 512

    private val _externalPlayback = MutableStateFlow<PlaybackMetadata?>(null)
    val externalPlayback: StateFlow<PlaybackMetadata?> = _externalPlayback.asStateFlow()

    private val _activeSessionsList = MutableStateFlow<List<PlaybackMetadata>>(emptyList())
    val activeSessionsList: StateFlow<List<PlaybackMetadata>> = _activeSessionsList.asStateFlow()

    private val _externalSessionId = MutableStateFlow(0)
    val externalSessionId: StateFlow<Int> = _externalSessionId.asStateFlow()

    private val _notificationAccessGranted = MutableStateFlow(false)
    val notificationAccessGranted: StateFlow<Boolean> = _notificationAccessGranted.asStateFlow()

    private var activeController: MediaController? = null
    private var allControllers: List<MediaController> = emptyList()
    private val notificationFallbacks = LinkedHashMap<String, PlaybackMetadata>()

    fun refreshAccessStatus(context: Context): Boolean {
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        val comp = ComponentName(context, MediaNotificationListenerService::class.java).flattenToString()
        val granted = enabledListeners.contains(comp) || enabledListeners.contains(context.packageName)
        _notificationAccessGranted.value = granted
        return granted
    }

    fun updateFromControllers(
        context: Context,
        controllers: List<MediaController>,
        preferredPackage: String? = activeController?.packageName
    ) {
        allControllers = controllers.filter { it.packageName != context.packageName }
        val metadataList = allControllers.map { buildMetadataFromController(context, it) }

        val chosenController = allControllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: allControllers.firstOrNull { it.packageName == preferredPackage }
            ?: allControllers.firstOrNull()

        activeController = chosenController

        val combinedList = (metadataList + notificationFallbacks.values.filter { fb ->
            metadataList.none { it.packageName == fb.packageName }
        })
        _activeSessionsList.value = combinedList

        _externalPlayback.value = if (chosenController != null) {
            buildMetadataFromController(context, chosenController)
        } else {
            combinedList.firstOrNull { it.isPlaying } ?: combinedList.firstOrNull()
        }
    }

    fun selectMediaApp(context: Context, packageName: String) {
        val chosen = allControllers.firstOrNull { it.packageName == packageName }
        if (chosen != null) {
            activeController = chosen
            _externalPlayback.value = buildMetadataFromController(context, chosen)
        } else {
            notificationFallbacks[packageName]?.let { _externalPlayback.value = it }
        }
    }

    fun updateFromNotification(context: Context, sbn: StatusBarNotification) {
        if (sbn.packageName == context.packageName) return
        val notif = sbn.notification ?: return
        val extras = notif.extras ?: return

        val mediaToken: MediaSession.Token? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelable(Notification.EXTRA_MEDIA_SESSION)
        }

        val isMediaStyle = notif.category == Notification.CATEGORY_TRANSPORT ||
            mediaToken != null ||
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            extras.getString(Notification.EXTRA_TEMPLATE)?.contains("MediaStyle") == true ||
            sbn.packageName.startsWith("com.maxmpz.audioplayer")

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val artist = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val album = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

        // Always extract notification artwork BEFORE handling mediaToken so players like Poweramp
        // that attach album art to the MediaStyle notification (or use restricted metadata URIs)
        // still preserve their album art in notificationFallbacks.
        val notifBmp = if (isMediaStyle) extractNotificationBitmap(context, notif, extras) else null
        val freshArtBytes = notifBmp?.let { encodeCarSafeBitmap(it) }
        val existingFb = notificationFallbacks[sbn.packageName]
        val sameTrackAsExisting = existingFb != null &&
            (title.isEmpty() || existingFb.title == title) &&
            (artist.isEmpty() || existingFb.artist == artist)
        val preservedOrFreshArt = freshArtBytes ?: if (sameTrackAsExisting) existingFb?.artworkBytes else null

        if (isMediaStyle && (title.isNotEmpty() || artist.isNotEmpty() || preservedOrFreshArt != null)) {
            val meta = PlaybackMetadata(
                packageName = sbn.packageName,
                appLabel = resolveAppLabel(context, sbn.packageName),
                title = title.ifEmpty { existingFb?.title ?: "Unknown Track" },
                artist = artist.ifEmpty { existingFb?.artist.orEmpty() },
                album = album.ifEmpty { existingFb?.album.orEmpty() },
                isPlaying = true,
                status = PlaybackStatus.PLAYING,
                artworkBytes = preservedOrFreshArt,
                updatedAtMs = System.currentTimeMillis()
            )
            notificationFallbacks[sbn.packageName] = meta
        }

        if (mediaToken != null) {
            runCatching {
                val controller = MediaController(context, mediaToken)
                val merged = (allControllers.filter { it.packageName != controller.packageName } + controller)
                updateFromControllers(context, merged, controller.packageName)
                return
            }
        }

        if (!isMediaStyle || (title.isEmpty() && artist.isEmpty())) return

        val fallbackMeta = notificationFallbacks[sbn.packageName] ?: return
        if (activeController == null || activeController?.packageName == sbn.packageName) {
            _externalPlayback.value = fallbackMeta
        }
        _activeSessionsList.value = (allControllers.map { buildMetadataFromController(context, it) } +
            notificationFallbacks.values.filter { fb -> allControllers.none { it.packageName == fb.packageName } })
    }

    fun updateFromPowerampIntent(context: Context, intent: android.content.Intent) {
        val pkg = "com.maxmpz.audioplayer"
        val bmpExtra: Bitmap? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra("aa", Bitmap::class.java)
                ?: intent.getParcelableExtra("bitmap", Bitmap::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Bitmap>("aa")
                ?: @Suppress("DEPRECATION") intent.getParcelableExtra<Bitmap>("bitmap")
        }
        val pathExtra = intent.getStringExtra("aaPath") ?: intent.getStringExtra("albumArtPath")
        val resolvedBmp = bmpExtra ?: pathExtra?.let { loadHighResUriBitmap(context, it) }
        val artBytes = resolvedBmp?.let { encodeCarSafeBitmap(it) } ?: return

        val existingFb = notificationFallbacks[pkg]
        val currentExt = _externalPlayback.value
        notificationFallbacks[pkg] = (existingFb ?: PlaybackMetadata(
            packageName = pkg,
            appLabel = resolveAppLabel(context, pkg),
            title = if (currentExt?.packageName == pkg) currentExt.title else "Poweramp",
            artist = if (currentExt?.packageName == pkg) currentExt.artist else "",
            album = if (currentExt?.packageName == pkg) currentExt.album else "",
            isPlaying = currentExt?.isPlaying ?: true,
            status = currentExt?.status ?: PlaybackStatus.PLAYING
        )).copy(
            artworkBytes = artBytes,
            updatedAtMs = System.currentTimeMillis()
        )

        if (allControllers.isNotEmpty()) {
            updateFromControllers(context, allControllers)
        } else if (currentExt?.packageName == pkg) {
            _externalPlayback.value = currentExt.copy(
                artworkBytes = artBytes,
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    fun removeNotification(context: Context, sbn: StatusBarNotification) {
        notificationFallbacks.remove(sbn.packageName)
        pollActiveSessions(context)
    }

    fun refreshLivePosition() {
        val controller = activeController ?: return
        val pb = controller.playbackState ?: return
        val current = _externalPlayback.value ?: return
        if (pb.state == PlaybackState.STATE_PLAYING) {
            _externalPlayback.value = current.copy(
                positionMs = computeLivePosition(pb),
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    fun updateAudioSessionId(sessionId: Int) {
        _externalSessionId.value = sessionId.coerceAtLeast(0)
    }

    fun togglePlayPause() {
        val c = activeController ?: return
        val state = c.playbackState?.state
        if (state == PlaybackState.STATE_PLAYING) {
            c.transportControls.pause()
        } else {
            c.transportControls.play()
        }
    }

    fun skipNext() {
        activeController?.transportControls?.skipToNext()
    }

    fun skipPrev() {
        activeController?.transportControls?.skipToPrevious()
    }

    fun seekTo(positionMs: Long) {
        val current = _externalPlayback.value
        val dur = current?.durationMs ?: 0L
        val clamped = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        activeController?.transportControls?.seekTo(clamped)
        if (current != null) {
            _externalPlayback.value = current.copy(
                positionMs = clamped,
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    fun pollActiveSessions(context: Context) {
        if (!refreshAccessStatus(context)) return
        runCatching {
            val mgr = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val comp = ComponentName(context, MediaNotificationListenerService::class.java)
            updateFromControllers(context, mgr.getActiveSessions(comp))
        }
    }

    private fun buildMetadataFromController(context: Context, controller: MediaController): PlaybackMetadata {
        val pkg = controller.packageName
        val appLabel = resolveAppLabel(context, pkg)
        val meta = controller.metadata
        val pb = controller.playbackState

        val status = mapPlaybackState(pb?.state)
        val isPlaying = status == PlaybackStatus.PLAYING
        val pos = computeLivePosition(pb)

        val candidateUris = listOfNotNull(
            meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI),
            meta?.getString(MediaMetadata.METADATA_KEY_ART_URI),
            meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
        ).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        val artUriStr = candidateUris.firstOrNull()

        val highResBmp = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            ?: candidateUris.firstNotNullOfOrNull { uri -> loadHighResUriBitmap(context, uri) }

        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: notificationFallbacks[pkg]?.title
            ?: "No Track Metadata"

        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: notificationFallbacks[pkg]?.artist
            ?: ""

        val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM)
            ?: notificationFallbacks[pkg]?.album
            ?: ""

        val cachedSameTrackBytes = _externalPlayback.value
            ?.takeIf {
                it.packageName == pkg &&
                    it.title == title &&
                    it.artist == artist &&
                    it.artworkBytes != null
            }
            ?.artworkBytes

        val finalArtBytes = highResBmp?.let { encodeCarSafeBitmap(it) }
            ?: notificationFallbacks[pkg]?.artworkBytes
            ?: cachedSameTrackBytes

        return PlaybackMetadata(
            packageName = pkg,
            appLabel = appLabel,
            title = title,
            artist = artist,
            album = album,
            durationMs = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L,
            positionMs = pos,
            isPlaying = isPlaying,
            status = status,
            audioSessionId = _externalSessionId.value,
            artworkUri = artUriStr,
            artworkBytes = finalArtBytes,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    internal fun mapPlaybackState(state: Int?): PlaybackStatus = when (state) {
        PlaybackState.STATE_PLAYING,
        PlaybackState.STATE_FAST_FORWARDING,
        PlaybackState.STATE_REWINDING -> PlaybackStatus.PLAYING
        PlaybackState.STATE_PAUSED,
        PlaybackState.STATE_BUFFERING -> PlaybackStatus.PAUSED
        PlaybackState.STATE_STOPPED,
        PlaybackState.STATE_NONE -> PlaybackStatus.STOPPED
        else -> PlaybackStatus.IDLE
    }

    private fun resolveAppLabel(context: Context, pkg: String): String {
        return runCatching {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrDefault(pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() })
    }

    private fun extractNotificationBitmap(context: Context, notif: Notification, extras: Bundle): Bitmap? {
        runCatching {
            val icon = notif.getLargeIcon()
            if (icon != null) {
                icon.loadDrawable(context)?.let { drawable ->
                    drawableToSoftwareBitmap(drawable)?.let { return it }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && icon.type == Icon.TYPE_URI) {
                    loadHighResUriBitmap(context, icon.uri.toString())?.let { return it }
                }
            }
        }
        val extraKeys = listOf(
            Notification.EXTRA_PICTURE,
            Notification.EXTRA_LARGE_ICON_BIG,
            Notification.EXTRA_LARGE_ICON
        )
        for (key in extraKeys) {
            runCatching {
                @Suppress("DEPRECATION")
                val raw = extras.getParcelable<android.os.Parcelable>(key)
                when (raw) {
                    is Bitmap -> return ensureSoftwareBitmap(raw)
                    is Icon -> raw.loadDrawable(context)?.let { drawableToSoftwareBitmap(it)?.let { bmp -> return bmp } }
                }
            }
        }
        return null
    }

    private fun drawableToSoftwareBitmap(drawable: Drawable): Bitmap? {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return ensureSoftwareBitmap(drawable.bitmap)
        }
        val w = drawable.intrinsicWidth.coerceAtLeast(1)
        val h = drawable.intrinsicHeight.coerceAtLeast(1)
        return runCatching {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bmp
        }.getOrNull()
    }

    private fun loadHighResUriBitmap(context: Context, uriStr: String): Bitmap? {
        if (uriStr.startsWith("/")) {
            runCatching { BitmapFactory.decodeFile(uriStr) }.getOrNull()?.let { return ensureSoftwareBitmap(it) }
        }
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return null
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            runCatching { BitmapFactory.decodeFile(uri.path) }.getOrNull()?.let { return ensureSoftwareBitmap(it) }
        }
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull()?.let { return ensureSoftwareBitmap(it) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull()?.let { return it }
        }

        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor)
            }
        }.getOrNull()?.let { ensureSoftwareBitmap(it) }
    }

    private fun ensureSoftwareBitmap(bmp: Bitmap): Bitmap {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bmp.config == Bitmap.Config.HARDWARE) {
            bmp.copy(Bitmap.Config.ARGB_8888, false) ?: bmp
        } else {
            bmp
        }
    }

    internal fun encodeCarSafeBitmap(bmp: Bitmap): ByteArray {
        val soft = ensureSoftwareBitmap(bmp)
        val scaled = scaleDownIfNeeded(soft, MAX_ARTWORK_DIMENSION_PX)
        return ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.PNG, 95, out)
            out.toByteArray()
        }
    }

    private fun scaleDownIfNeeded(bmp: Bitmap, maxDim: Int): Bitmap {
        val longest = max(bmp.width, bmp.height)
        if (longest <= maxDim || bmp.width <= 0 || bmp.height <= 0) return bmp
        val ratio = maxDim.toFloat() / longest.toFloat()
        val w = (bmp.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (bmp.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, w, h, true)
    }

    private fun computeLivePosition(pb: PlaybackState?): Long {
        if (pb == null) return 0L
        var pos = pb.position
        if (pb.state == PlaybackState.STATE_PLAYING) {
            val delta = SystemClock.elapsedRealtime() - pb.lastPositionUpdateTime
            pos += (delta * pb.playbackSpeed).toLong()
        }
        return pos.coerceAtLeast(0L)
    }
}
