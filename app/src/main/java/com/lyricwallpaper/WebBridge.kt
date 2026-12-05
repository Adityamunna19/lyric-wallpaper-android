package com.lyricwallpaper

import android.annotation.SuppressLint
import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

fun accessGranted(a: Activity): Boolean {
    val s = Settings.Secure.getString(a.contentResolver, "enabled_notification_listeners") ?: ""
    return s.contains(a.packageName)
}

object Web {
    @SuppressLint("SetJavaScriptEnabled")
    fun setup(web: WebView, onLoaded: () -> Unit) {
        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = true
        web.setBackgroundColor(Color.BLACK)
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) { onLoaded() }
        }
    }
}

/** Lets the web pages (themes, settings) talk to the phone, using the same API as the Mac app. */
class WebBridge(private val act: Activity, private val web: WebView) : Store.Listener {
    private val ui = Handler(Looper.getMainLooper())
    private var lastSig = ""
    private var artKey: Bitmap? = null
    private var artUrl: String? = null

    private val ticker = object : Runnable {
        override fun run() {
            sendTick()
            ui.postDelayed(this, 500)
        }
    }

    fun start() {
        Store.add(this)
        ui.removeCallbacks(ticker)
        ui.post(ticker)
        onChanged()
        emitStatus()
    }

    fun stop() {
        Store.remove(this)
        ui.removeCallbacks(ticker)
    }

    /** Called when a page finishes loading, so it gets the current state straight away. */
    fun pushAll() {
        lastSig = ""
        emit("cfg", cfgJson().toString())
        onChanged()
        sendTick()
        emitStatus()
    }

    override fun onChanged() {
        val t = Store.track
        if (t != null) {
            val l = t.lyrics
            val sig = t.key + "|" + (if (l == null) -1 else l.size) + "|" + (t.art != null) + "|" + t.durationMs
            if (sig != lastSig) {
                lastSig = sig
                emit("np:track", trackJson(t).toString())
            }
        }
        emitStatus()
    }

    private fun emit(ch: String, json: String) {
        web.evaluateJavascript("window.__emit&&window.__emit('" + ch + "'," + json + ")", null)
    }

    private fun sendTick() {
        val t = Store.track ?: return
        emit("np:tick", tickJson(t).toString())
    }

    private fun emitStatus() { emit("status", statusJson().toString()) }

    private fun tickJson(t: Track): JSONObject {
        val o = JSONObject()
        o.put("position", Store.positionMs() / 1000.0)
        o.put("playing", Store.playing)
        o.put("duration", t.durationMs / 1000.0)
        return o
    }

    private fun trackJson(t: Track): JSONObject {
        val o = JSONObject()
        o.put("title", t.title)
        o.put("artist", t.artist)
        o.put("album", t.album)
        o.put("duration", t.durationMs / 1000.0)
        val l = t.lyrics
        if (l == null) {
            o.put("lyrics", JSONObject.NULL)
        } else {
            val arr = JSONArray()
            for (x in l) {
                val e = JSONObject()
                e.put("t", x.t)
                e.put("x", x.x)
                arr.put(e)
            }
            o.put("lyrics", arr)
        }
        val a = artData(t.art)
        if (a == null) o.put("art", JSONObject.NULL) else o.put("art", a)
        return o
    }

    private fun cfgJson(): JSONObject {
        val o = JSONObject()
        o.put("theme", Prefs.theme(act))
        val cu = Prefs.custom(act)
        if (cu == null) o.put("custom", JSONObject.NULL) else o.put("custom", JSONObject(cu))
        return o
    }

    private fun appLabel(pkg: String?): String {
        if (pkg == null) return ""
        return try {
            val pm = act.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
    }

    private fun statusJson(): JSONObject {
        val o = JSONObject()
        o.put("access", accessGranted(act))
        o.put("app", appLabel(Store.track?.pkg))
        return o
    }

    @Synchronized
    private fun artData(b: Bitmap?): String? {
        if (b == null) return null
        if (b === artKey && artUrl != null) return artUrl
        val s = Util.soft(b)
        val longest = Math.max(s.width, s.height)
        val sm = if (longest > 320) {
            val f = 320f / longest
            Bitmap.createScaledBitmap(s, Math.max(1, (s.width * f).toInt()), Math.max(1, (s.height * f).toInt()), true)
        } else s
        val bos = ByteArrayOutputStream()
        sm.compress(Bitmap.CompressFormat.JPEG, 85, bos)
        artKey = b
        artUrl = "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
        return artUrl
    }

    // ---- called from the web page (runs on a background thread) ----

    @JavascriptInterface
    fun getState(): String {
        val o = cfgJson()
        o.put("platform", "android")
        o.put("status", statusJson())
        val t = Store.track
        if (t != null) {
            o.put("track", trackJson(t))
            o.put("tick", tickJson(t))
        }
        return o.toString()
    }

    @JavascriptInterface
    fun set(json: String) {
        Prefs.apply(act, json)
        ui.post { emit("cfg", cfgJson().toString()) }
    }

    @JavascriptInterface
    fun ctl(cmd: String) { Controls.send(cmd) }

    @JavascriptInterface
    fun openAccess() {
        act.runOnUiThread {
            try {
                act.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (e: Exception) {
            }
        }
    }

    @JavascriptInterface
    fun openFullscreen() {
        act.runOnUiThread { act.startActivity(Intent(act, LyricsActivity::class.java)) }
    }

    @JavascriptInterface
    fun openWallpaper() {
        act.runOnUiThread {
            try {
                val i = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                i.putExtra(
                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(act, LyricWallpaperService::class.java)
                )
                act.startActivity(i)
            } catch (e: Exception) {
                try {
                    act.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
                } catch (e2: Exception) {
                }
            }
        }
    }
}
