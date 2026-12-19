package app.sidewave

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import org.json.JSONObject

internal class BluetoothMediaSession(private val context: BluetoothMediaSessionService, private val bridge: FytIpcBridge) {
    private val track = BluetoothPlayback(FytIpcBridge.APP_ID_BTAV)
    private var session: MediaSession? = null
    private var artwork: Bitmap? = null
    private var artworkEnabled = false
    val active get() = session?.isActive == true
    private val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE)

    private val controls = object : MediaSession.Callback() {
        override fun onPlay() = send(FytIpcBridge.C_BTAV_PLAY)
        override fun onPause() = send(FytIpcBridge.C_BTAV_PAUSE)
        override fun onSkipToNext() = send(FytIpcBridge.C_BTAV_NEXT)
        override fun onSkipToPrevious() = send(FytIpcBridge.C_BTAV_PREV)

        private fun send(command: Int) {
            if (session?.isActive == true) bridge.sessionCommand(command)
        }
    }

    fun update(patch: JSONObject) {
        val oldTitle = track.title
        val oldArtist = track.artist
        val oldAlbum = track.album
        val oldDuration = track.durationMs
        val oldPlaying = track.playing
        patch.keys().forEach { key -> track.update(key, patch.get(key)) }
        val changed = oldTitle != track.title || oldArtist != track.artist
        if (changed) artwork = null
        if (!track.active()) {
            release()
            return
        }
        val fresh = session == null
        val current = session ?: createSession().also { session = it }
        val metadataChanged = fresh || changed || oldAlbum != track.album || oldDuration != track.durationMs
        if (metadataChanged) publishMetadata()
        if (fresh || patch.has("positionSec") || oldPlaying != track.playing || oldTitle != track.title) {
            val state = if (track.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
            current.setPlaybackState(PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(state, track.positionMs, if (track.playing) 1f else 0f)
                .build())
        }
        if (fresh) current.isActive = true
        if (metadataChanged || oldPlaying != track.playing) updateNotification()
    }

    // При возврате в панель берём тот же трек, который видят виджеты, включая паузу с пустым ID3.
    fun snapshot(latest: JSONObject): JSONObject {
        val result = JSONObject()
        latest.keys().forEach { key -> result.put(key, latest.get(key)) }
        if (latest.optBoolean("phoneConnected")) {
            if (track.title.isNotEmpty()) result.put("title", track.title)
            if (track.artist.isNotEmpty()) result.put("artist", track.artist)
            result.put("playing", track.playing)
            result.put("durationSec", track.durationMs / 1000.0)
            result.put("positionSec", track.positionMs.coerceAtLeast(0) / 1000.0)
        }
        return result
    }

    private fun createSession() = MediaSession(context, "Dashphonic").apply {
        setCallback(controls)
        setSessionActivity(open)
    }

    fun enableArtwork(enabled: Boolean) {
        artworkEnabled = enabled
        if (!enabled && artwork != null) {
            artwork = null
            publishMetadata()
            updateNotification()
        }
    }

    fun setArtwork(title: String, artist: String, bitmap: Bitmap) {
        if (!artworkEnabled || title != track.title.take(200) ||
            artist != track.artist.substringBefore(" • ").trim().take(200)) return
        artwork = bitmap
        publishMetadata()
        updateNotification()
    }

    fun updateNotification() {
        session?.let { context.showPlayer(it.sessionToken, open, track, artwork) }
    }

    private fun publishMetadata() {
        session?.setMetadata(MediaMetadata.Builder().apply {
            if (track.title.isNotBlank()) {
                putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, track.title.take(512))
                putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, track.artist.take(512))
                putString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION, track.album.take(512))
            }
            putString(MediaMetadata.METADATA_KEY_TITLE, track.title.take(512))
            putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist.take(512))
            putString(MediaMetadata.METADATA_KEY_ALBUM, track.album.take(512))
            if (track.durationMs > 0) putLong(MediaMetadata.METADATA_KEY_DURATION, track.durationMs)
            artwork?.let {
                putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it)
                putBitmap(MediaMetadata.METADATA_KEY_ART, it)
            }
        }.build())
    }

    fun release() {
        session?.run {
            isActive = false
            setCallback(null)
            release()
            context.hidePlayer()
        }
        session = null
    }
}
