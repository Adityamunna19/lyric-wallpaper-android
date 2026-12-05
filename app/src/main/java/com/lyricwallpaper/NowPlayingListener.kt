package com.lyricwallpaper

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService

/**
 * Android only lets an app see other apps' media sessions if it is an enabled
 * "notification listener". That is why the app asks for notification access.
 * We never read notification contents.
 */
class NowPlayingListener : NotificationListenerService() {
    private var msm: MediaSessionManager? = null
    private var controllers: List<MediaController> = emptyList()
    private val component by lazy { ComponentName(this, NowPlayingListener::class.java) }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        attach(list ?: emptyList<MediaController>())
    }

    private val cb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { refresh() }
        override fun onPlaybackStateChanged(state: PlaybackState?) { refresh() }
        override fun onSessionDestroyed() { refresh() }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Store.connected = true
        val m = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        msm = m
        try {
            m.addOnActiveSessionsChangedListener(sessionsListener, component)
            attach(m.getActiveSessions(component))
        } catch (e: SecurityException) {
            Store.connected = false
        }
        Store.notifyChanged()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Store.connected = false
        try { msm?.removeOnActiveSessionsChangedListener(sessionsListener) } catch (e: Exception) {}
        detach()
        Store.notifyChanged()
    }

    private fun attach(list: List<MediaController>) {
        detach()
        controllers = list
        for (c in list) c.registerCallback(cb)
        refresh()
    }

    private fun detach() {
        for (c in controllers) {
            try { c.unregisterCallback(cb) } catch (e: Exception) {}
        }
        controllers = emptyList()
    }

    private fun refresh() {
        val playingC = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val c = playingC ?: controllers.firstOrNull { it.metadata != null }
        if (c == null) {
            Store.controller = null
            Store.playing = false
            Store.notifyChanged()
            return
        }
        Store.controller = c

        val ps = c.playbackState
        val isPlaying = ps != null && ps.state == PlaybackState.STATE_PLAYING
        if (ps != null) {
            val spd = if (ps.playbackSpeed > 0f) ps.playbackSpeed else 1f
            var pos = if (ps.position < 0L) 0L else ps.position
            if (isPlaying) pos += ((SystemClock.elapsedRealtime() - ps.lastPositionUpdateTime) * spd).toLong()
            Store.setPosition(pos, isPlaying, spd)
        } else {
            Store.setPosition(0L, false, 1f)
        }

        val m = c.metadata
        val title = m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        if (m == null || title.isEmpty()) {
            Store.notifyChanged()
            return
        }
        val artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val album = m.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val dur = m.getLong(MediaMetadata.METADATA_KEY_DURATION)
        var art: Bitmap? = m.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (art != null) art = Util.soft(art)

        val key = title + "|" + artist + "|" + c.packageName
        val old = Store.track
        if (old == null || old.key != key) {
            val t = Track(key, title, artist, album, dur, art, c.packageName)
            Store.track = t
            Lyrics.fetch(t)
            if (art == null) loadArtFromUri(m, t)
        } else if ((old.art == null && art != null) || (old.durationMs == 0L && dur > 0L)) {
            val newDur = if (dur > 0L) dur else old.durationMs
            val t = Track(key, title, artist, album, newDur, art ?: old.art, c.packageName)
            val oldLyrics = old.lyrics
            t.lyrics = oldLyrics
            Store.track = t
            if (old.durationMs == 0L && dur > 0L && oldLyrics != null && oldLyrics.isEmpty()) Lyrics.fetch(t)
        }
        Store.notifyChanged()
    }

    private fun loadArtFromUri(m: MediaMetadata, t: Track) {
        val uri = m.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI) ?: return
        val ctx = applicationContext
        Thread {
            val bmp = Art.load(ctx, uri)
            val cur = Store.track
            if (bmp != null && cur != null && cur.key == t.key && cur.art == null) {
                val nt = Track(cur.key, cur.title, cur.artist, cur.album, cur.durationMs, bmp, cur.pkg)
                nt.lyrics = cur.lyrics
                Store.track = nt
                Store.notifyChanged()
            }
        }.start()
    }
}
