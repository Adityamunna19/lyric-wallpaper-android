package com.lyricwallpaper

import android.content.Context
import android.graphics.Color
import org.json.JSONObject

data class Cfg(
    val mode: String,
    val adaptive: Boolean,
    val a: Int,
    val b: Int,
    val frame: Boolean,
    val clock: Boolean,
    val notch: Boolean,
    val blur: Int,
    val font: String,
    val bg: String
)

/** Generated from renderer/themes.js so the live wallpaper matches the web themes. */
object Themes {
    val list: Map<String, Cfg> = mapOf(
        "neon" to Cfg("mix", true, 0xFFFF3EA5.toInt(), 0xFF8A3CFF.toInt(), true, true, true, 46, "sans", "art"),
        "amber" to Cfg("net", false, 0xFFFFB347.toInt(), 0xFFFF5E1A.toInt(), true, true, true, 60, "serif", "art"),
        "glass" to Cfg("bubbles", true, 0xFF7AA8FF.toInt(), 0xFFB06BFF.toInt(), true, false, true, 50, "sans", "art"),
        "focus" to Cfg("focus", true, 0xFFFFFFFF.toInt(), 0xFF9AA4FF.toInt(), false, false, true, 70, "sans", "art"),
        "aurora" to Cfg("net", true, 0xFF7DFFCB.toInt(), 0xFF6A8BFF.toInt(), false, true, false, 90, "round", "art"),
        "mono" to Cfg("focus", false, 0xFFF2F2F2.toInt(), 0xFF8A8A8A.toInt(), false, true, false, 0, "mono", "dark")
    )

    private fun color(s: String, def: Int): Int =
        try { Color.parseColor(s) } catch (e: Exception) { def }

    fun resolve(id: String, customJson: String?): Cfg {
        val base = list["neon"]!!
        if (id == "custom" && customJson != null) {
            try {
                val o = JSONObject(customJson)
                return Cfg(
                    o.optString("mode", base.mode),
                    o.optBoolean("adaptive", base.adaptive),
                    color(o.optString("a", ""), base.a),
                    color(o.optString("b", ""), base.b),
                    o.optBoolean("frame", base.frame),
                    o.optBoolean("clock", base.clock),
                    o.optBoolean("notch", base.notch),
                    o.optInt("blur", base.blur),
                    o.optString("font", base.font),
                    o.optString("bg", base.bg)
                )
            } catch (e: Exception) {
            }
        }
        return list[id] ?: base
    }
}

object Prefs {
    @Volatile var version: Int = 0

    private val MODES = listOf("mix", "net", "bubbles", "focus")
    private val FONTS = listOf("sans", "serif", "mono", "round")
    private val HEX = Regex("^#[0-9a-fA-F]{6}$")

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("lw", Context.MODE_PRIVATE)

    fun theme(c: Context): String = sp(c).getString("theme", "neon") ?: "neon"
    fun custom(c: Context): String? = sp(c).getString("custom", null)
    fun cfg(c: Context): Cfg = Themes.resolve(theme(c), custom(c))

    /** Only lets known keys with valid values through. */
    private fun clean(c: JSONObject): JSONObject {
        val out = JSONObject()
        val mode = c.optString("mode", "")
        if (MODES.contains(mode)) out.put("mode", mode)
        for (k in listOf("a", "b")) {
            val v = c.optString(k, "")
            if (HEX.matches(v)) out.put(k, v)
        }
        for (k in listOf("adaptive", "frame", "clock", "notch")) {
            if (c.has(k) && !c.isNull(k)) out.put(k, c.optBoolean(k))
        }
        val font = c.optString("font", "")
        if (FONTS.contains(font)) out.put("font", font)
        val bg = c.optString("bg", "")
        if (bg == "art" || bg == "dark") out.put("bg", bg)
        if (c.has("blur")) out.put("blur", Math.max(0, Math.min(120, c.optInt("blur", 46))))
        return out
    }

    fun apply(ctx: Context, json: String) {
        val o = try { JSONObject(json) } catch (e: Exception) { return }
        val ed = sp(ctx).edit()
        if (o.has("theme")) {
            val t = o.optString("theme", "neon")
            ed.putString("theme", if (t == "custom" || Themes.list.containsKey(t)) t else "neon")
        }
        if (o.has("custom")) {
            val cu = o.optJSONObject("custom")
            if (cu == null) ed.remove("custom") else ed.putString("custom", clean(cu).toString())
        }
        ed.apply()
        version++
    }
}
