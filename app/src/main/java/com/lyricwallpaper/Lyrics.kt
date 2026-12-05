package com.lyricwallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

object Art {
    fun load(ctx: Context, uri: String): Bitmap? {
        return try {
            val stream: InputStream? = if (uri.startsWith("http")) {
                URL(uri).openStream()
            } else {
                ctx.contentResolver.openInputStream(Uri.parse(uri))
            }
            if (stream == null) null else stream.use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) {
            null
        }
    }
}

/** Finds time-synced lyrics on LRCLIB for the exact version of the song that is playing. */
object Lyrics {
    private val pool = Executors.newFixedThreadPool(2)

    private val r1 = Regex(
        "\\s*[(\\[][^)\\]]*\\b(feat|ft|with|remaster(ed)?|version|live|edit|mix|deluxe|bonus|explicit|radio)\\b[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val r2 = Regex(
        "\\s+-\\s+.*\\b(remaster(ed)?|version|live|edit|mix|from)\\b.*$",
        RegexOption.IGNORE_CASE
    )
    private val lrc = Regex("^\\[(\\d+):(\\d+(?:\\.\\d+)?)\\]\\s*(.*)$")

    fun clean(t: String): String {
        val c = t.replace(r1, "").replace(r2, "").trim()
        return if (c.isEmpty()) t else c
    }

    fun fetch(tr: Track) {
        pool.execute {
            val result: List<LyricLine> = try { find(tr) } catch (e: Exception) { emptyList() }
            val cur = Store.track
            if (cur != null && cur.key == tr.key) {
                cur.lyrics = result
                Store.notifyChanged()
            }
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun getText(url: String): String? {
        var c: HttpURLConnection? = null
        return try {
            c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "lyric-wallpaper-android/0.1 (personal project)")
            if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
        } catch (e: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    fun parse(text: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        for (line in text.split("\n")) {
            val m = lrc.find(line.trim()) ?: continue
            val x = m.groupValues[3].trim()
            if (x.isNotEmpty()) {
                out.add(LyricLine(m.groupValues[1].toDouble() * 60.0 + m.groupValues[2].toDouble(), x))
            }
        }
        return out.sortedBy { it.t }
    }

    private fun hasSynced(o: JSONObject): Boolean =
        !o.isNull("syncedLyrics") && o.optString("syncedLyrics").isNotBlank()

    private fun find(tr: Track): List<LyricLine> {
        val dur = Math.round(tr.durationMs / 1000.0).toInt()
        val found = ArrayList<JSONObject>()
        val seen = HashSet<Int>()

        fun near(o: JSONObject): Boolean = dur == 0 || Math.abs(o.optDouble("duration", 0.0) - dur) <= 6.0

        fun collect(s: String?) {
            if (s == null) return
            val arr = try { JSONArray(s) } catch (e: Exception) { return }
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (hasSynced(o) && seen.add(o.optInt("id"))) found.add(o)
            }
        }

        val titles = LinkedHashSet<String>()
        titles.add(tr.title)
        titles.add(clean(tr.title))

        for (title in titles) {
            var q = "track_name=" + enc(title) + "&artist_name=" + enc(tr.artist)
            if (tr.album.isNotEmpty()) q += "&album_name=" + enc(tr.album)
            if (dur > 0) q += "&duration=" + dur
            val j = getText("https://lrclib.net/api/get?" + q)
            if (j != null) {
                val o = try { JSONObject(j) } catch (e: Exception) { null }
                if (o != null && hasSynced(o) && near(o)) return parse(o.getString("syncedLyrics"))
            }
            collect(getText("https://lrclib.net/api/search?track_name=" + enc(title) + "&artist_name=" + enc(tr.artist)))
        }
        if (found.none { near(it) }) {
            collect(getText("https://lrclib.net/api/search?q=" + enc(clean(tr.title) + " " + tr.artist)))
        }

        var cands = found.filter { near(it) }
        if (dur > 0) cands = cands.sortedBy { Math.abs(it.optDouble("duration", 0.0) - dur) }
        val best = cands.firstOrNull() ?: return emptyList()
        return parse(best.getString("syncedLyrics"))
    }
}
