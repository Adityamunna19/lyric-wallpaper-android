package com.lyricwallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.SurfaceHolder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random

/** The real live wallpaper: draws the chosen theme straight onto the home / lock screen. */
class LyricWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = LyricEngine()

    private class Node(val w: String, val li: Int, val k: Int, val fx: Float, val fy: Float)

    inner class LyricEngine : Engine(), Store.Listener {
        private val handler = Handler(Looper.getMainLooper())
        private var visible = false
        private var w = 1
        private var h = 1
        private val d: Float = this@LyricWallpaperService.resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val path = Path()

        private var cfg: Cfg = Themes.resolve("neon", null)
        private var cfgVersion = -1
        private var face: Typeface = Typeface.SANS_SERIF

        private var dynA = 0
        private var dynB = 0
        private var artSrc: Bitmap? = null
        private var artSmall: Bitmap? = null
        private var artThumb: Bitmap? = null

        private var lastWordKey = ""
        private var popAt = 0L

        private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        private val dateFmt = SimpleDateFormat("EEE d MMM", Locale.getDefault())

        private val loop = object : Runnable {
            override fun run() {
                drawFrame()
                if (visible) handler.postDelayed(this, 40)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)
            Store.add(this)
            prepareArt()
        }

        override fun onDestroy() {
            Store.remove(this)
            handler.removeCallbacks(loop)
            super.onDestroy()
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            handler.removeCallbacks(loop)
            if (v) handler.post(loop)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder?, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            w = width
            h = height
            drawFrame()
        }

        override fun onChanged() { prepareArt() }

        // ---- art + colours ----
        private fun prepareArt() {
            val a = Store.track?.art
            if (a === artSrc) return
            artSrc = a
            if (a == null) {
                artSmall = null
                artThumb = null
                dynA = 0
                dynB = 0
                return
            }
            try {
                val s = Util.soft(a)
                artSmall = Bitmap.createScaledBitmap(s, 12, 12, true)
                artThumb = Bitmap.createScaledBitmap(s, 96, 96, true)
                val tiny = Bitmap.createScaledBitmap(s, 24, 24, true)
                val px = IntArray(24 * 24)
                tiny.getPixels(px, 0, 24, 0, 0, 24, 24)
                var best = 0
                var bestScore = -1
                for (p in px) {
                    val sc = maxOf(Color.red(p), Color.green(p), Color.blue(p)) -
                        minOf(Color.red(p), Color.green(p), Color.blue(p))
                    if (sc > bestScore) { bestScore = sc; best = p }
                }
                var sec = 0
                var secScore = -1
                for (p in px) {
                    val dist = Math.abs(Color.red(p) - Color.red(best)) +
                        Math.abs(Color.green(p) - Color.green(best)) +
                        Math.abs(Color.blue(p) - Color.blue(best))
                    val sc = maxOf(Color.red(p), Color.green(p), Color.blue(p)) -
                        minOf(Color.red(p), Color.green(p), Color.blue(p))
                    if (dist > 150 && sc > secScore) { secScore = sc; sec = p }
                }
                dynA = lift(best)
                dynB = if (secScore >= 0) lift(sec) else lift(Color.rgb(Color.blue(best), Color.red(best), Color.green(best)))
            } catch (e: Exception) {
            }
        }

        private fun lift(c: Int): Int {
            val m = maxOf(Color.red(c), Color.green(c), Color.blue(c), 1)
            val f = maxOf(1f, 200f / m)
            return Color.rgb(
                minOf(255, (Color.red(c) * f).toInt()),
                minOf(255, (Color.green(c) * f).toInt()),
                minOf(255, (Color.blue(c) * f).toInt())
            )
        }

        private fun applyFont() {
            face = when (cfg.font) {
                "serif" -> Typeface.SERIF
                "mono" -> Typeface.MONOSPACE
                "round" -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
                else -> Typeface.SANS_SERIF
            }
        }

        // ---- drawing ----
        private fun drawFrame() {
            val holder = surfaceHolder
            var c: Canvas? = null
            try {
                c = holder.lockCanvas()
                if (c != null) render(c)
            } catch (e: Exception) {
            } finally {
                if (c != null) {
                    try { holder.unlockCanvasAndPost(c) } catch (e: Exception) {}
                }
            }
        }

        private fun render(c: Canvas) {
            if (cfgVersion != Prefs.version) {
                cfg = Prefs.cfg(applicationContext)
                cfgVersion = Prefs.version
                applyFont()
            }
            val a = if (cfg.adaptive && dynA != 0) dynA else cfg.a
            val b = if (cfg.adaptive && dynB != 0) dynB else cfg.b
            drawBackground(c, a, b)
            if (cfg.frame) drawBorder(c, a)
            if (cfg.clock) drawClock(c, a)
            if (cfg.notch) drawNotch(c, a, b)
            drawLyrics(c, a, b)
        }

        private fun drawBackground(c: Canvas, a: Int, b: Int) {
            c.drawColor(0xFF05030A.toInt())
            val art = artSmall
            val fw = w.toFloat()
            val fh = h.toFloat()
            if (cfg.bg == "art") {
                if (art != null) {
                    paint.reset()
                    paint.isAntiAlias = true
                    paint.isFilterBitmap = true
                    paint.alpha = 190
                    val sc = maxOf(fw / art.width, fh / art.height)
                    val dw = art.width * sc
                    val dh = art.height * sc
                    rect.set((fw - dw) / 2f, (fh - dh) / 2f, (fw + dw) / 2f, (fh + dh) / 2f)
                    c.drawBitmap(art, null, rect, paint)
                } else {
                    paint.reset()
                    paint.isAntiAlias = true
                    paint.shader = LinearGradient(0f, 0f, fw, fh, 0xFF120A1C.toInt(), b, Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, fw, fh, paint)
                    paint.shader = RadialGradient(fw * .66f, fh * .36f, maxOf(fw, fh) * .55f, a, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, fw, fh, paint)
                    paint.shader = null
                }
            }
            paint.reset()
            paint.isAntiAlias = true
            paint.shader = RadialGradient(
                fw * .5f, fh * .45f, maxOf(fw, fh) * .75f,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, 0xC0000000.toInt()),
                floatArrayOf(0f, .4f, 1f), Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, fw, fh, paint)
            paint.shader = null
        }

        private fun drawBorder(c: Canvas, a: Int) {
            val m = 10f * d
            paint.reset()
            paint.isAntiAlias = true
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f * d
            paint.color = a
            paint.setShadowLayer(22f * d, 0f, 0f, a)
            rect.set(m, m, w - m, h - m)
            c.drawRoundRect(rect, 28f * d, 28f * d, paint)
            paint.clearShadowLayer()
        }

        private fun drawClock(c: Canvas, a: Int) {
            val now = Date()
            val base = h * (if (cfg.notch) 0.26f else 0.19f)
            tp.reset()
            tp.isAntiAlias = true
            tp.textAlign = Paint.Align.CENTER
            tp.color = 0xFFF6ECFF.toInt()
            tp.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            tp.textSize = w * 0.26f
            tp.setShadowLayer(18f * d, 0f, 0f, a)
            c.drawText(timeFmt.format(now), w / 2f, base, tp)
            tp.clearShadowLayer()
            tp.typeface = face
            tp.textSize = w * 0.04f
            tp.alpha = 170
            c.drawText(dateFmt.format(now), w / 2f, base - w * 0.26f * 0.8f, tp)
        }

        private fun drawNotch(c: Canvas, a: Int, b: Int) {
            val t = Store.track ?: return
            val oy = 34f * d
            val nw = minOf(w * 0.82f, 340f * d)
            val nh = 70f * d
            val x0 = (w - nw) / 2f
            val top = oy - 40f * d
            val bottom = oy + nh
            val r = 24f * d
            path.reset()
            rect.set(x0, top, x0 + nw, bottom)
            path.addRoundRect(rect, floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r), Path.Direction.CW)
            paint.reset()
            paint.isAntiAlias = true
            paint.color = Color.BLACK
            c.drawPath(path, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f * d
            paint.color = a
            paint.setShadowLayer(14f * d, 0f, 0f, a)
            c.drawPath(path, paint)
            paint.clearShadowLayer()

            val thumb = artThumb
            val tx = x0 + 14f * d
            val ty = oy + 10f * d
            val ts = 46f * d
            if (thumb != null) {
                paint.reset()
                paint.isAntiAlias = true
                paint.isFilterBitmap = true
                rect.set(tx, ty, tx + ts, ty + ts)
                c.save()
                path.reset()
                path.addRoundRect(rect, 10f * d, 10f * d, Path.Direction.CW)
                c.clipPath(path)
                c.drawBitmap(thumb, null, rect, paint)
                c.restore()
            }
            val lx = tx + ts + 12f * d
            val maxW = x0 + nw - 16f * d - lx
            tp.reset()
            tp.isAntiAlias = true
            tp.typeface = Typeface.create(face, Typeface.BOLD)
            tp.textSize = 14f * d
            tp.color = Color.WHITE
            c.drawText(TextUtils.ellipsize(t.title, tp, maxW, TextUtils.TruncateAt.END).toString(), lx, oy + 26f * d, tp)
            tp.typeface = face
            tp.textSize = 12f * d
            tp.color = 0x99FFFFFF.toInt()
            c.drawText(TextUtils.ellipsize(t.artist, tp, maxW, TextUtils.TruncateAt.END).toString(), lx, oy + 43f * d, tp)

            val py = oy + 54f * d
            paint.reset()
            paint.isAntiAlias = true
            paint.color = 0x2EFFFFFF
            paint.strokeWidth = 3f * d
            paint.strokeCap = Paint.Cap.ROUND
            c.drawLine(lx, py, lx + maxW, py, paint)
            val frac = if (t.durationMs > 0) (Store.positionMs().toFloat() / t.durationMs).coerceIn(0f, 1f) else 0f
            paint.shader = LinearGradient(lx, 0f, lx + maxW, 0f, a, b, Shader.TileMode.CLAMP)
            if (frac > 0f) c.drawLine(lx, py, lx + maxW * frac, py, paint)
            paint.shader = null
        }

        private fun currentLines(): List<LyricLine> {
            val t = Store.track ?: return listOf(LyricLine(0.0, "play a song to see lyrics"))
            val l = t.lyrics ?: return listOf(LyricLine(0.0, "finding lyrics"))
            if (l.isEmpty()) return listOf(LyricLine(0.0, "no synced lyrics found"))
            return l
        }

        private fun drawLyrics(c: Canvas, a: Int, b: Int) {
            val lines = currentLines()
            val pos = Store.positionMs() / 1000.0
            var i = 0
            for (j in lines.indices) if (pos >= lines[j].t) i = j
            when (cfg.mode) {
                "focus" -> drawFocus(c, lines, i, a)
                "bubbles" -> drawBubbles(c, lines, i, a, b, 0.52f)
                "net" -> drawNet(c, lines, i, pos, a)
                else -> {
                    drawNet(c, lines, i, pos, a)
                    drawBubbles(c, lines, i, a, b, 0.78f)
                }
            }
        }

        private fun drawFocus(c: Canvas, lines: List<LyricLine>, i: Int, a: Int) {
            val width = (w * 0.86f).toInt()
            var y = h * 0.42f
            for (j in maxOf(0, i - 1)..minOf(lines.size - 1, i + 1)) {
                val cur = j == i
                tp.reset()
                tp.isAntiAlias = true
                tp.typeface = Typeface.create(face, if (cur) Typeface.BOLD else Typeface.NORMAL)
                tp.textSize = (if (cur) 30f else 21f) * d
                tp.color = if (cur) Color.WHITE else 0x73FFFFFF
                if (cur) tp.setShadowLayer(24f * d, 0f, 0f, a)
                val text = lines[j].x
                val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, width)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .build()
                c.save()
                c.translate((w - width) / 2f, y)
                layout.draw(c)
                c.restore()
                y += layout.height + 18f * d
            }
        }

        private fun drawBubbles(c: Canvas, lines: List<LyricLine>, i: Int, a: Int, b: Int, yFrac: Float) {
            var y = h * yFrac
            val maxW = w * 0.84f
            for (j in maxOf(0, i - 2)..i) {
                val cur = j == i
                tp.reset()
                tp.isAntiAlias = true
                tp.typeface = face
                tp.textSize = 15f * d
                val text = TextUtils.ellipsize(lines[j].x, tp, maxW - 32f * d, TextUtils.TruncateAt.END).toString()
                val tw = tp.measureText(text)
                val bw = tw + 32f * d
                val bh = 38f * d
                val x0 = (w - bw) / 2f
                rect.set(x0, y, x0 + bw, y + bh)
                paint.reset()
                paint.isAntiAlias = true
                if (cur) {
                    paint.shader = LinearGradient(x0, y, x0 + bw, y + bh, a, b, Shader.TileMode.CLAMP)
                } else {
                    paint.color = 0x22FFFFFF
                }
                c.drawRoundRect(rect, bh / 2f, bh / 2f, paint)
                paint.shader = null
                tp.textAlign = Paint.Align.CENTER
                tp.color = if (cur) Color.WHITE else 0x80FFFFFF.toInt()
                c.drawText(text, w / 2f, y + bh / 2f + 5f * d, tp)
                y += bh + 8f * d
            }
        }

        private fun drawNet(c: Canvas, lines: List<LyricLine>, i: Int, pos: Double, a: Int) {
            val dur = (Store.track?.durationMs ?: 0L) / 1000.0
            val nodes = ArrayList<Node>()
            for (li in maxOf(0, i - 2)..i) {
                val rnd = Random((li * 977 + 13).toLong())
                val ws = lines[li].x.split(" ").filter { it.isNotEmpty() }
                val base = 0.34f + (li % 3) * 0.1f + rnd.nextFloat() * 0.04f
                for (k in ws.indices) {
                    val f = if (ws.size > 1) k.toFloat() / (ws.size - 1) else 0.5f
                    val fx = 0.16f + f * 0.68f + (rnd.nextFloat() - .5f) * .05f
                    val fy = base + Math.sin(f * Math.PI * 1.5 + li).toFloat() * .05f + (rnd.nextFloat() - .5f) * .03f
                    nodes.add(Node(ws[k], li, k, fx, fy))
                }
            }
            if (nodes.isEmpty()) return

            val s = lines[i].t
            val e = (if (i + 1 < lines.size) lines[i + 1].t else maxOf(dur, s + 4.0)) - 0.6
            val cw = lines[i].x.split(" ").filter { it.isNotEmpty() }
            var tot = 0
            for (x in cw) tot += x.length + 2
            val prog = ((pos - s) / maxOf(e - s, 0.1)).coerceIn(0.0, 1.0) * tot
            var acc = 0
            var ak = cw.size - 1
            for (k in cw.indices) {
                acc += cw[k].length + 2
                if (prog <= acc) { ak = k; break }
            }

            fun alpha(n: Node): Float {
                val age = i - n.li
                var v = if (age == 0) 0.9f else if (age == 1) 0.45f else 0.2f
                if (age == 0 && n.k > ak) v = 0.28f
                return v
            }

            paint.reset()
            paint.isAntiAlias = true
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f * d
            for (idx in nodes.indices) {
                for (back in 1..2) {
                    if (idx - back < 0) continue
                    val n = nodes[idx]
                    val p = nodes[idx - back]
                    paint.color = Color.argb((minOf(alpha(n), alpha(p)) * 0.5f * 255).toInt(), 255, 236, 220)
                    c.drawLine(p.fx * w, p.fy * h, n.fx * w, n.fy * h, paint)
                }
            }

            var act: Node? = null
            tp.reset()
            tp.isAntiAlias = true
            tp.typeface = face
            tp.textSize = 12f * d
            tp.textAlign = Paint.Align.CENTER
            for (n in nodes) {
                if (n.li == i && n.k == ak) { act = n; continue }
                val al = (alpha(n) * 255).toInt()
                paint.reset()
                paint.isAntiAlias = true
                paint.color = Color.argb(al, 255, 236, 220)
                c.drawCircle(n.fx * w, n.fy * h, 2.4f * d, paint)
                tp.color = Color.argb(al, 255, 236, 220)
                c.drawText(n.w, n.fx * w, n.fy * h - 9f * d, tp)
            }

            val an = act ?: return
            val key = i.toString() + ":" + ak
            val nowMs = SystemClock.uptimeMillis()
            if (key != lastWordKey) { lastWordKey = key; popAt = nowMs }
            val pop = 1f + 0.3f * Math.exp(-(nowMs - popAt) / 140.0).toFloat()
            val size = minOf(36f * d, w * 0.11f) * pop
            tp.reset()
            tp.isAntiAlias = true
            tp.typeface = Typeface.create(face, Typeface.BOLD)
            tp.textSize = size
            tp.textAlign = Paint.Align.CENTER
            tp.color = a
            tp.setShadowLayer(26f * d, 0f, 0f, a)
            val tw = tp.measureText(an.w)
            val px = (an.fx * w).coerceIn(tw / 2f + 20f * d, w - tw / 2f - 20f * d)
            val py = an.fy * h
            c.drawText(an.w, px, py + size * 0.34f, tp)
            tp.clearShadowLayer()

            val cx = an.fx * w
            val cy = py - size * 0.95f
            val rot = nowMs / 1800.0
            paint.reset()
            paint.isAntiAlias = true
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f * d
            paint.color = a
            c.drawCircle(cx, cy, 11f * d, paint)
            for (q in 0 until 4) {
                val ang = rot + q * Math.PI / 2
                c.drawLine(
                    cx + (Math.cos(ang) * 6 * d).toFloat(), cy + (Math.sin(ang) * 6 * d).toFloat(),
                    cx + (Math.cos(ang) * 19 * d).toFloat(), cy + (Math.sin(ang) * 19 * d).toFloat(), paint
                )
            }
        }
    }
}
