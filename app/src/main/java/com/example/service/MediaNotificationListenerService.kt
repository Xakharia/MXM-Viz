package com.example.service

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat

/**
 * MediaSession connector service bridging third-party music players
 * (Spotify, YouTube Music, Apple Music, Poweramp, etc.) into MediaSessionBridge
 * for MXM Vis display and synced lyrics.
 */
class MediaNotificationListenerService : NotificationListenerService() {
    private var sessionManager: MediaSessionManager? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val registeredControllers = mutableMapOf<String, Pair<MediaController, MediaController.Callback>>()
    private var powerampReceiverRegistered = false

    private val powerampReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: android.content.Intent?) {
            if (context == null || intent == null) return
            MediaSessionBridge.updateFromPowerampIntent(context.applicationContext, intent)
        }
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        syncControllers(controllers.orEmpty())
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        MediaSessionBridge.refreshAccessStatus(applicationContext)
        registerPowerampArtReceiver()
        runCatching {
            activeNotifications?.forEach { sbn ->
                MediaSessionBridge.updateFromNotification(applicationContext, sbn)
            }
        }
        runCatching {
            val mgr = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            sessionManager = mgr
            val comp = ComponentName(this, MediaNotificationListenerService::class.java)
            mgr.addOnActiveSessionsChangedListener(sessionsListener, comp, mainHandler)
            syncControllers(mgr.getActiveSessions(comp))
        }
    }

    override fun onListenerDisconnected() {
        unregisterPowerampArtReceiver()
        runCatching { sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        clearControllerCallbacks()
        MediaSessionBridge.updateFromControllers(applicationContext, emptyList())
        MediaSessionBridge.refreshAccessStatus(applicationContext)
        super.onListenerDisconnected()
    }

    private fun registerPowerampArtReceiver() {
        if (powerampReceiverRegistered) return
        runCatching {
            val filter = android.content.IntentFilter().apply {
                addAction("com.maxmpz.audioplayer.AA_CHANGED")
                addAction("com.maxmpz.audioplayer.TRACK_CHANGED")
            }
            ContextCompat.registerReceiver(
                this,
                powerampReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            powerampReceiverRegistered = true
        }
    }

    private fun unregisterPowerampArtReceiver() {
        if (!powerampReceiverRegistered) return
        runCatching { unregisterReceiver(powerampReceiver) }
        powerampReceiverRegistered = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        MediaSessionBridge.updateFromNotification(applicationContext, sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        MediaSessionBridge.removeNotification(applicationContext, sbn)
    }

    private fun syncControllers(controllers: List<MediaController>) {
        val activeList = controllers.filter { it.packageName != packageName }
        val activePkgs = activeList.map { it.packageName }.toSet()

        val stale = registeredControllers.keys.filter { it !in activePkgs }
        stale.forEach { pkg ->
            registeredControllers.remove(pkg)?.let { (ctrl, cb) ->
                runCatching { ctrl.unregisterCallback(cb) }
            }
        }

        activeList.forEach { controller ->
            val existing = registeredControllers[controller.packageName]
            if (existing == null || existing.first.sessionToken != controller.sessionToken) {
                existing?.let { runCatching { it.first.unregisterCallback(it.second) } }
                val cb = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        MediaSessionBridge.updateFromControllers(
                            applicationContext,
                            registeredControllers.values.map { it.first },
                            controller.packageName
                        )
                    }

                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        MediaSessionBridge.updateFromControllers(
                            applicationContext,
                            registeredControllers.values.map { it.first },
                            controller.packageName
                        )
                    }

                    override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) {
                        MediaSessionBridge.updateFromControllers(
                            applicationContext,
                            registeredControllers.values.map { it.first },
                            controller.packageName
                        )
                    }

                    override fun onSessionDestroyed() {
                        registeredControllers.remove(controller.packageName)
                        MediaSessionBridge.pollActiveSessions(applicationContext)
                    }
                }
                controller.registerCallback(cb, mainHandler)
                registeredControllers[controller.packageName] = controller to cb
            }
        }

        MediaSessionBridge.updateFromControllers(applicationContext, activeList)
    }

    private fun clearControllerCallbacks() {
        registeredControllers.values.forEach { (ctrl, cb) ->
            runCatching { ctrl.unregisterCallback(cb) }
        }
        registeredControllers.clear()
    }
}
