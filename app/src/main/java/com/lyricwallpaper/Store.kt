package com.lyricwallpaper

import android.graphics.Bitmap
import android.media.session.MediaController
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

data class LyricLine(val t: Double, val x: String)

class Track(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val art: Bitmap?,
    val pkg: String
) {
    // null = still looking, empty = none found
    @Volatile var lyrics: List<LyricLine>? = null
}

/** The one shared "what is playing right now" state, fed by NowPlayingListener. */
object Store {
    interface Listener { fun onChanged() }

    @Volatile var track: Track? = null
    @Volatile var controller: MediaController? = null
    @Volatile var playing: Boolean = false
    @Volatile var connected: Boolean = false

    @Volatile private var speed: Float = 1f
    @Volatile private var anchorPosMs: Long = 0L
    @Volatile private var anchorTime: Long = 0L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Listener>()

    fun add(l: Listener) { listeners.addIfAbsent(l) }
    fun remove(l: Listener) { listeners.remove(l) }
    fun notifyChanged() { main.post { for (l in listeners) l.onChanged() } }

    fun setPosition(posMs: Long, isPlaying: Boolean, spd: Float) {
        anchorPosMs = if (posMs < 0L) 0L else posMs
        anchorTime = SystemClock.elapsedRealtime()
        playing = isPlaying
        speed = if (spd > 0f) spd else 1f
    }

    fun positionMs(): Long {
        if (!playing) return anchorPosMs
        return anchorPosMs + ((SystemClock.elapsedRealtime() - anchorTime) * speed).toLong()
    }
}

object Util {
    /** Hardware bitmaps can't be read or compressed, so make a normal copy first. */
    fun soft(b: Bitmap): Bitmap {
        if (Build.VERSION.SDK_INT >= 26 && b.config == Bitmap.Config.HARDWARE) {
            val c = b.copy(Bitmap.Config.ARGB_8888, false)
            if (c != null) return c
        }
        return b
    }
}

object Controls {
    fun send(cmd: String) {
        val tc = Store.controller?.transportControls ?: return
        when (cmd) {
            "playpause" -> if (Store.playing) tc.pause() else tc.play()
            "next" -> tc.skipToNext()
            "prev" -> tc.skipToPrevious()
        }
    }
}
