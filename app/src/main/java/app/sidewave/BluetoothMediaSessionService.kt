package app.sidewave

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.drawable.Icon
import android.graphics.Bitmap
import android.media.session.MediaSession
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.util.Locale

class BluetoothMediaSessionService : Service() {
    private companion object {
        const val CHANNEL = "dashphonic-media"
        val TRANSIENT_FIELDS = setOf("btDevice", "btDiscoverEnd", "title", "artist", "album", "playing", "durationSec", "positionSec")
        const val NOTIFICATION = 7862
        const val PAUSED_TIMEOUT_MS = 60_000L
        const val PREVIOUS = "app.sidewave.PREVIOUS"
        const val PLAY = "app.sidewave.PLAY"
        const val PAUSE = "app.sidewave.PAUSE"
        const val NEXT = "app.sidewave.NEXT"
    }

    inner class LocalBinder : Binder() {
        val service get() = this@BluetoothMediaSessionService
    }

    private val main = Handler(Looper.getMainLooper())
    private val latest = JSONObject()
    private var listener: ((JSONObject) -> Unit)? = null
    private var destroyed = false
    private var foreground = false
    private var bound = false
    private val stopPaused = Runnable { if (!bound && !foreground) stopSelf() }
    private var language = ""
    private lateinit var labels: Resources
    private lateinit var media: BluetoothMediaSession
    lateinit var bridge: FytIpcBridge
        private set

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Dashphonic", NotificationManager.IMPORTANCE_LOW)
        )
        bridge = FytIpcBridge(this) { patch ->
            main.post {
                if (destroyed) return@post
                media.update(patch)
                if (!patch.optBoolean("fyt", true)) {
                    latest.remove("source")
                    latest.remove("phoneConnected")
                }
                if (!patch.optBoolean("phoneConnected", true) || !patch.optBoolean("fyt", true)) {
                    latest.remove("phoneName")
                    latest.remove("batteryRaw")
                }
                patch.keys().forEach { key ->
                    if (key !in TRANSIENT_FIELDS) latest.put(key, patch.get(key))
                }
                listener?.invoke(patch)
            }
        }
        media = BluetoothMediaSession(this, bridge)
        val saved = getSharedPreferences("panel", MODE_PRIVATE).getString("mediaLanguage", null)
        setLanguage(saved ?: "ru")
        FytBroadcastReceiver.activeBridge = bridge
        bridge.bindFytService()
    }

    fun setLanguage(code: String) {
        val next = code.takeIf { it in setOf("ru", "en", "uk", "ro") } ?: "ru"
        if (language == next) return
        if (language.isNotEmpty()) getSharedPreferences("panel", MODE_PRIVATE).edit().putString("mediaLanguage", next).apply()
        language = next
        val configuration = Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(next)) }
        labels = createConfigurationContext(configuration).resources
        media.updateNotification()
    }

    override fun onBind(intent: Intent): IBinder {
        bound = true
        main.removeCallbacks(stopPaused)
        return LocalBinder()
    }

    override fun onUnbind(intent: Intent): Boolean {
        bound = false
        if (!media.active) stopSelf()
        else if (!foreground) main.postDelayed(stopPaused, PAUSED_TIMEOUT_MS)
        return true
    }

    override fun onRebind(intent: Intent) {
        bound = true
        main.removeCallbacks(stopPaused)
    }

    internal fun attach(callback: (JSONObject) -> Unit) {
        listener = callback
        if (!foreground) media.updateNotification()
        sendSnapshot()
    }

    internal fun detach(callback: (JSONObject) -> Unit) {
        if (listener === callback) listener = null
    }

    fun sendSnapshot() {
        if (latest.length() > 0) listener?.invoke(media.snapshot(latest))
    }

    fun setArtwork(title: String, artist: String, bitmap: Bitmap) = media.setArtwork(title, artist, bitmap)
    fun enableArtwork(enabled: Boolean) = media.enableArtwork(enabled)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val command = when (intent?.action) {
            PLAY -> FytIpcBridge.C_BTAV_PLAY
            PAUSE -> FytIpcBridge.C_BTAV_PAUSE
            PREVIOUS -> FytIpcBridge.C_BTAV_PREV
            NEXT -> FytIpcBridge.C_BTAV_NEXT
            else -> return START_NOT_STICKY
        }
        if (media.active) bridge.sessionCommand(command)
        else if (!bound) stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun button(action: String, icon: Int, label: Int): Notification.Action {
        val intent = Intent(this, BluetoothMediaSessionService::class.java).setAction(action)
        val pending = PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource("android", icon), labels.getString(label), pending).build()
    }

    // Only MediaStyle notifications with an active session token are posted (Android 13 exemption).
    @SuppressLint("NotificationPermission")
    internal fun showPlayer(token: MediaSession.Token, open: PendingIntent, track: BluetoothPlayback, art: Bitmap?) {
        val icon = if (track.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(track.title.take(512).ifEmpty { "Dashphonic" })
            .setContentText(track.artist.take(512))
            .setLargeIcon(art)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(track.playing)
            .addAction(button(PREVIOUS, android.R.drawable.ic_media_previous, R.string.media_previous))
            .addAction(button(if (track.playing) PAUSE else PLAY, icon, if (track.playing) R.string.media_pause else R.string.media_play))
            .addAction(button(NEXT, android.R.drawable.ic_media_next, R.string.media_next))
            .setStyle(Notification.MediaStyle().setMediaSession(token).setShowActionsInCompactView(0, 1, 2))
            .build()
        main.removeCallbacks(stopPaused)
        if (track.playing && !foreground) {
            try {
                startForeground(NOTIFICATION, notification)
                foreground = true
                return
            } catch (e: IllegalStateException) {
                // Android 12+ can deny promotion if playback began while the launcher was already visible.
                Log.w("Dashphonic", "Background playback promotion unavailable", e)
            }
        }
        if (!track.playing && foreground) {
            stopForeground(STOP_FOREGROUND_DETACH)
            foreground = false
        }
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification)
        // После выхода из панели оставляем время на Play из виджета или возврат из R.
        if (!bound && !foreground) main.postDelayed(stopPaused, PAUSED_TIMEOUT_MS)
    }

    internal fun hidePlayer() {
        main.removeCallbacks(stopPaused)
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
        if (!bound && !destroyed) stopSelf()
    }

    override fun onDestroy() {
        destroyed = true
        listener = null
        main.removeCallbacksAndMessages(null)
        if (FytBroadcastReceiver.activeBridge === bridge) FytBroadcastReceiver.activeBridge = null
        media.release()
        bridge.unbindFytService()
        super.onDestroy()
    }
}
