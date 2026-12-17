package app.sidewave

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import org.json.JSONObject

internal class BluetoothMediaSession(private val context: Context, private val bridge: FytIpcBridge) {
    private val track = BluetoothPlayback(FytIpcBridge.APP_ID_BTAV)
    private var session: MediaSession? = null
    private var artwork: Bitmap? = null
    private var artworkEnabled = false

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
        if (fresh || changed || oldAlbum != track.album || oldDuration != track.durationMs) publishMetadata()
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
    }

    private fun createSession() = MediaSession(context, "Dashphonic").apply {
        setCallback(controls)
        setSessionActivity(PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE))
    }

    fun enableArtwork(enabled: Boolean) {
        artworkEnabled = enabled
        if (!enabled && artwork != null) {
            artwork = null
            publishMetadata()
        }
    }

    fun setArtwork(title: String, artist: String, bitmap: Bitmap) {
        if (!artworkEnabled || title != track.title.take(200) ||
            artist != track.artist.substringBefore(" • ").trim().take(200)) return
        artwork = bitmap
        publishMetadata()
    }

    private fun publishMetadata() {
        session?.setMetadata(MediaMetadata.Builder().apply {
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
        }
        session = null
    }
}
