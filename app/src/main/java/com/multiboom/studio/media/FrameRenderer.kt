package com.multiboom.studio.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.multiboom.studio.data.CharacterEntity
import com.multiboom.studio.data.Scene
import com.multiboom.studio.data.Transitions
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class RenderLine(val speaker: String, val text: String, val start: Float, val end: Float, val env: FloatArray?)

class RenderScene(
    val index: Int,
    val scene: Scene,
    val start: Float,
    val duration: Float,
    val lines: List<RenderLine>,
    val keyframe: File?,
    val clip: File?,
    val chars: List<CharacterEntity>,
    val locationPalette: IntArray,
) {
    val end get() = start + duration
    val isLocal get() = clip == null && keyframe == null
}

/**
 * Рисует кадры мультфильма:
 *  - ИИ-клип сцены (если есть) — кадры из видео;
 *  - ключевой кадр — с движением камеры (наезд/отъезд/панорама);
 *  - локальный режим — простая процедурная анимация героев (дыхание, моргание, движение рта по громкости реплики).
 * Плюс переходы, субтитры, титры.
 */
class FrameRenderer(
    val w: Int, val h: Int,
    private val scenes: List<RenderScene>,
    private val seriesTitle: String,
    private val episodeTitle: String,
    private val titleDur: Float,
    private val endDur: Float,
    private val subtitles: Boolean,
) {
    val totalDuration: Float = (scenes.lastOrNull()?.end ?: titleDur) + endDur

    private val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private val prevBmp by lazy { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }
    private val curBmp by lazy { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val u = min(w, h) / 1080f
    private val transitionSec = 0.6f

    private val keyCache = LinkedHashMap<String, Bitmap>()
    private val retrievers = HashMap<String, MediaMetadataRetriever>()
    private val clipDur = HashMap<String, Float>()

    fun frameAt(t: Float): Bitmap {
        val c = Canvas(out)
        when {
            titleDur > 0 && t < titleDur -> drawTitle(c, t)
            t >= totalDuration - endDur -> drawEnd(c, t - (totalDuration - endDur))
            else -> {
                val i = scenes.indexOfLast { t >= it.start }.coerceAtLeast(0)
                val rs = scenes[i]
                val lt = t - rs.start
                if (i > 0 && lt < transitionSec && rs.scene.transition != Transitions.CUT) {
                    val prev = scenes[i - 1]
                    drawScene(Canvas(prevBmp), prev, prev.duration + lt, t)
                    drawScene(Canvas(curBmp), rs, lt, t)
                    composite(c, rs.scene.transition, smooth(lt / transitionSec))
                } else {
                    drawScene(c, rs, lt, t)
                }
                if (subtitles) {
                    val line = rs.lines.firstOrNull { t >= it.start && t <= it.end + 0.15f }
                    if (line != null) drawSubtitle(c, line)
                }
            }
        }
        return out
    }

    private fun smooth(x: Float) = x * x * (3 - 2 * x)

    private fun composite(c: Canvas, transition: String, p: Float) {
        when (transition) {
            Transitions.SLIDE -> {
                c.drawBitmap(prevBmp, -w * p, 0f, bmpPaint)
                c.drawBitmap(curBmp, w * (1 - p), 0f, bmpPaint)
            }
            Transitions.ZOOM -> {
                c.drawBitmap(prevBmp, 0f, 0f, bmpPaint)
                val s = 1.25f - 0.25f * p
                c.save(); c.scale(s, s, w / 2f, h / 2f)
                bmpPaint.alpha = (255 * p).toInt()
                c.drawBitmap(curBmp, 0f, 0f, bmpPaint)
                bmpPaint.alpha = 255
                c.restore()
            }
            else -> { // FADE: через затемнение
                if (p < 0.5f) {
                    c.drawBitmap(prevBmp, 0f, 0f, bmpPaint)
                    c.drawColor(Color.argb((255 * p * 2).toInt(), 0, 0, 0))
                } else {
                    c.drawBitmap(curBmp, 0f, 0f, bmpPaint)
                    c.drawColor(Color.argb((255 * (1 - p) * 2).toInt(), 0, 0, 0))
                }
            }
        }
    }

    fun drawScene(c: Canvas, rs: RenderScene, lt: Float, t: Float) {
        val clip = rs.clip
        val key = rs.keyframe
        when {
            clip != null && clip.exists() -> drawClip(c, rs, clip, lt)
            key != null && key.exists() -> drawKeyframe(c, rs, key, lt)
            else -> drawLocal(c, rs, lt, t)
        }
    }

    // ---------- ИИ-клип ----------
    private fun drawClip(c: Canvas, rs: RenderScene, f: File, lt: Float) {
        val r = retrievers.getOrPut(f.absolutePath) { MediaMetadataRetriever().apply { setDataSource(f.absolutePath) } }
        val dur = clipDur.getOrPut(f.absolutePath) {
            (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toFloatOrNull() ?: 5000f) / 1000f
        }
        val at = (lt + rs.scene.trimStartSec).coerceIn(0f, max(0f, dur - 0.05f))
        val frame = r.getFrameAtTime((at * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)
        if (frame == null) { drawLocal(c, rs, lt, lt); return }
        // после конца клипа держим последний кадр с лёгким наездом (честно: это стоп-кадр)
        val extra = max(0f, lt + rs.scene.trimStartSec - dur)
        drawCover(c, frame, 1f + 0.02f * extra, 0f)
        frame.recycle()
    }

    // ---------- Ключевой кадр с движением камеры ----------
    private fun drawKeyframe(c: Canvas, rs: RenderScene, f: File, lt: Float) {
        val bmp = loadKey(f) ?: run { drawLocal(c, rs, lt, lt); return }
        val p = (lt / max(0.1f, rs.duration)).coerceIn(0f, 1.2f)
        val cam = rs.scene.camera.lowercase()
        val (scale, pan) = when {
            cam.contains("отъезд") || cam.contains("zoom out") -> (1.18f - 0.16f * p) to 0f
            cam.contains("панорам") || cam.contains("pan") -> 1.12f to (p - 0.5f) * 0.1f
            cam.contains("круп") || cam.contains("close") -> (1.15f + 0.1f * p) to 0f
            else -> (1.02f + 0.1f * p) to 0f
        }
        drawCover(c, bmp, scale, pan)
    }

    private fun drawCover(c: Canvas, bmp: Bitmap, scale: Float, panX: Float) {
        c.drawColor(Color.BLACK)
        val k = max(w.toFloat() / bmp.width, h.toFloat() / bmp.height) * scale
        val m = Matrix()
        m.postScale(k, k)
        m.postTranslate((w - bmp.width * k) / 2f + panX * w, (h - bmp.height * k) / 2f)
        c.drawBitmap(bmp, m, bmpPaint)
    }

    private fun loadKey(f: File): Bitmap? {
        keyCache[f.absolutePath]?.let { return it }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, opts)
        var sample = 1
        while (opts.outWidth / (sample * 2) >= w && opts.outHeight / (sample * 2) >= h) sample *= 2
        val b = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        if (keyCache.size >= 3) keyCache.remove(keyCache.keys.first())?.recycle()
        keyCache[f.absolutePath] = b
        return b
    }

    // ---------- Локальная процедурная анимация ----------
    private fun drawLocal(c: Canvas, rs: RenderScene, lt: Float, t: Float) {
        val pal = rs.locationPalette
        val p = (lt / max(0.1f, rs.duration)).coerceIn(0f, 1.2f)
        val cam = rs.scene.camera.lowercase()
        val z = when {
            cam.contains("отъезд") -> 1.12f - 0.1f * p
            cam.contains("круп") -> 1.2f + 0.05f * p
            cam.contains("наезд") -> 1f + 0.15f * p
            else -> 1f + 0.04f * p
        }
        c.save()
        c.scale(z, z, w / 2f, h * 0.6f)
        // небо
        fill.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), pal[0], pal[1], Shader.TileMode.CLAMP)
        c.drawRect(-w * 0.2f, -h * 0.2f, w * 1.2f, h * 1.2f, fill)
        fill.shader = null
        // солнце/луна
        fill.color = Color.argb(230, 255, 230, 140)
        c.drawCircle(w * 0.82f, h * 0.2f, 70 * u * (1 + 0.03f * sin(t * 2f)), fill)
        // облака
        fill.color = Color.argb(200, 255, 255, 255)
        for (k in 0 until 3) {
            val speed = 18f * u * (k + 1)
            val x = ((k * 0.37f * w + t * speed) % (w * 1.5f)) - w * 0.25f
            val y = h * (0.12f + 0.08f * k)
            c.drawOval(RectF(x, y, x + 180 * u, y + 60 * u), fill)
            c.drawOval(RectF(x + 60 * u, y - 30 * u, x + 160 * u, y + 40 * u), fill)
        }
        // холмы
        val ground = darken(pal[1], 0.55f)
        fill.color = darken(pal[1], 0.75f)
        hill(c, h * 0.66f, 0.7f, t * 0.1f)
        fill.color = ground
        hill(c, h * 0.74f, 1.1f, 0f)
        c.drawRect(-w * 0.2f, h * 0.8f, w * 1.2f, h * 1.3f, fill)

        // персонажи
        val chars = rs.chars.ifEmpty {
            rs.lines.map { it.speaker }.distinct().filter { !isNarrator(it) }.map { CharacterEntity(seriesId = 0, name = it, palette = hashPalette(it)) }
        }
        val n = chars.size
        val activeLine = rs.lines.firstOrNull { t >= it.start && t <= it.end }
        chars.forEachIndexed { i, ch ->
            val cx = w * (i + 1f) / (n + 1f)
            val size = min(h * 0.36f, w / (n + 1f) * 0.9f)
            val speaking = activeLine != null && activeLine.speaker.trim().equals(ch.name.trim(), ignoreCase = true)
            var amp = 0f
            if (speaking) {
                val env = activeLine!!.env
                amp = if (env != null) {
                    val idx = ((t - activeLine.start) * 50).toInt().coerceIn(0, env.size - 1)
                    env[idx]
                } else abs(sin(t * 14f)) * 0.7f
            }
            drawCharacter(c, ch, cx, h * 0.82f, size, t, i, amp, speaking, rs.scene.emotion)
        }
        c.restore()
    }

    private fun isNarrator(s: String) = s.lowercase().let { it.contains("рассказ") || it.contains("narrator") || it.isBlank() }

    private fun hill(c: Canvas, baseY: Float, freq: Float, shift: Float) {
        val path = Path()
        path.moveTo(-w * 0.2f, h * 1.2f)
        var x = -w * 0.2f
        while (x <= w * 1.2f) {
            path.lineTo(x, baseY - 40 * u * sin((x / w) * PI.toFloat() * 2 * freq + shift))
            x += w / 40f
        }
        path.lineTo(w * 1.2f, h * 1.2f)
        path.close()
        c.drawPath(path, fill)
    }

    private fun drawCharacter(c: Canvas, ch: CharacterEntity, cx: Float, groundY: Float, s: Float, t: Float, i: Int, amp: Float, speaking: Boolean, emotion: String) {
        val colors = parsePalette(ch.palette)
        val main = colors.getOrElse(0) { Color.rgb(255, 120, 170) }
        val second = colors.getOrElse(1) { lighten(main, 0.4f) }
        val breath = sin(t * 2f * PI.toFloat() * 0.6f + i * 1.7f)
        val bob = breath * s * 0.015f + if (speaking) abs(sin(t * 7f)) * s * 0.03f else 0f
        val squash = 1f + breath * 0.02f
        val top = groundY - s * squash - bob
        val bw = s * 0.42f
        // тень
        fill.color = Color.argb(60, 0, 0, 0)
        c.drawOval(RectF(cx - bw * 0.9f, groundY - s * 0.04f, cx + bw * 0.9f, groundY + s * 0.05f), fill)
        // ноги
        fill.color = darken(main, 0.7f)
        c.drawRoundRect(RectF(cx - bw * 0.55f, groundY - s * 0.12f, cx - bw * 0.15f, groundY), s * 0.05f, s * 0.05f, fill)
        c.drawRoundRect(RectF(cx + bw * 0.15f, groundY - s * 0.12f, cx + bw * 0.55f, groundY), s * 0.05f, s * 0.05f, fill)
        // руки (машут при речи)
        val wave = if (speaking) sin(t * 9f) * 0.35f else breath * 0.08f
        fill.color = darken(main, 0.85f)
        c.save(); c.rotate(-30f - wave * 60f, cx - bw * 0.9f, top + s * 0.55f)
        c.drawRoundRect(RectF(cx - bw * 1.15f, top + s * 0.5f, cx - bw * 0.75f, top + s * 0.82f), s * 0.06f, s * 0.06f, fill)
        c.restore()
        c.save(); c.rotate(30f + wave * 30f, cx + bw * 0.9f, top + s * 0.55f)
        c.drawRoundRect(RectF(cx + bw * 0.75f, top + s * 0.5f, cx + bw * 1.15f, top + s * 0.82f), s * 0.06f, s * 0.06f, fill)
        c.restore()
        // тело
        fill.color = main
        c.drawOval(RectF(cx - bw, top, cx + bw, groundY - s * 0.08f), fill)
        fill.color = second
        c.drawOval(RectF(cx - bw * 0.6f, top + s * 0.5f, cx + bw * 0.6f, groundY - s * 0.14f), fill)
        // глаза
        val eyeY = top + s * 0.28f
        val blink = ((t + i * 0.77f) % 3.3f) < 0.13f
        val eyeR = s * 0.085f
        for (dx in listOf(-0.32f, 0.32f)) {
            val ex = cx + bw * dx
            if (blink) {
                fill.color = Color.rgb(40, 30, 50); fill.strokeWidth = s * 0.02f
                c.drawLine(ex - eyeR, eyeY, ex + eyeR, eyeY, fill)
            } else {
                fill.color = Color.WHITE; c.drawCircle(ex, eyeY, eyeR, fill)
                fill.color = Color.rgb(35, 25, 45)
                val look = sin(t * 0.7f + i) * eyeR * 0.3f
                c.drawCircle(ex + look, eyeY + eyeR * 0.1f, eyeR * 0.52f, fill)
                fill.color = Color.WHITE; c.drawCircle(ex + look + eyeR * 0.18f, eyeY - eyeR * 0.15f, eyeR * 0.16f, fill)
            }
        }
        // щёчки
        fill.color = Color.argb(110, 255, 110, 140)
        c.drawCircle(cx - bw * 0.55f, eyeY + s * 0.12f, s * 0.05f, fill)
        c.drawCircle(cx + bw * 0.55f, eyeY + s * 0.12f, s * 0.05f, fill)
        // рот: открывается по громкости реплики
        val mouthY = eyeY + s * 0.17f
        if (amp > 0.06f) {
            fill.color = Color.rgb(120, 30, 50)
            val mh = s * (0.025f + amp * 0.11f)
            c.drawOval(RectF(cx - s * 0.075f, mouthY - mh / 2, cx + s * 0.075f, mouthY + mh / 2), fill)
        } else {
            val sad = emotion.lowercase().let { it.contains("груст") || it.contains("печал") || it.contains("sad") }
            fill.color = Color.rgb(90, 30, 50)
            fill.style = Paint.Style.STROKE; fill.strokeWidth = s * 0.022f; fill.strokeCap = Paint.Cap.ROUND
            val r = RectF(cx - s * 0.08f, mouthY - s * 0.06f, cx + s * 0.08f, mouthY + s * 0.04f)
            if (sad) c.drawArc(RectF(r.left, mouthY, r.right, mouthY + s * 0.1f), 200f, 140f, false, fill)
            else c.drawArc(r, 20f, 140f, false, fill)
            fill.style = Paint.Style.FILL
        }
    }

    // ---------- Субтитры и титры ----------
    private val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 44 * u; typeface = Typeface.DEFAULT_BOLD }

    private fun drawSubtitle(c: Canvas, line: RenderLine) {
        val text = if (isNarrator(line.speaker)) line.text else "${line.speaker}: ${line.text}"
        val maxW = (w * 0.86f).toInt()
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, subPaint, maxW).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        val boxH = layout.height + 28 * u
        val top = h - boxH - h * 0.06f
        fill.color = Color.argb(150, 10, 8, 20)
        c.drawRoundRect(RectF((w - maxW) / 2f - 20 * u, top, (w + maxW) / 2f + 20 * u, top + boxH), 22 * u, 22 * u, fill)
        c.save(); c.translate((w - maxW) / 2f, top + 14 * u); layout.draw(c); c.restore()
    }

    private fun drawTitle(c: Canvas, t: Float) {
        fill.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(46, 16, 101), Color.rgb(255, 79, 163), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill); fill.shader = null
        // искры
        fill.color = Color.argb(160, 255, 210, 63)
        for (k in 0 until 24) {
            val x = (k * 97 % 100) / 100f * w; val y = ((k * 53 + t * 40 * (k % 5 + 1)) % 100) / 100f * h
            c.drawCircle(x, y, (4 + k % 4 * 2) * u, fill)
        }
        val appear = smooth((t / 0.7f).coerceIn(0f, 1f))
        val fadeOut = ((titleDur - t) / 0.5f).coerceIn(0f, 1f)
        c.save(); c.scale(0.7f + 0.3f * appear, 0.7f + 0.3f * appear, w / 2f, h / 2f)
        val big = TextPaint(subPaint).apply { textSize = 96 * u; alpha = (255 * appear * fadeOut).toInt() }
        val small = TextPaint(subPaint).apply { textSize = 54 * u; color = Color.rgb(255, 230, 150); alpha = (255 * appear * fadeOut).toInt() }
        centered(c, seriesTitle, big, h * 0.42f)
        centered(c, episodeTitle, small, h * 0.58f)
        c.restore()
    }

    private fun drawEnd(c: Canvas, lt: Float) {
        fill.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.rgb(20, 12, 40), Color.rgb(46, 16, 101), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill); fill.shader = null
        val a = (lt / 0.6f).coerceIn(0f, 1f)
        val big = TextPaint(subPaint).apply { textSize = 90 * u; alpha = (255 * a).toInt() }
        val small = TextPaint(subPaint).apply { textSize = 46 * u; color = Color.rgb(255, 210, 63); alpha = (255 * a).toInt() }
        centered(c, "Конец", big, h * 0.45f)
        centered(c, seriesTitle, small, h * 0.58f)
    }

    private fun centered(c: Canvas, text: String, p: TextPaint, cy: Float) {
        val maxW = (w * 0.9f).toInt()
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, p, maxW).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        c.save(); c.translate((w - maxW) / 2f, cy - layout.height / 2f); layout.draw(c); c.restore()
    }

    fun release() {
        retrievers.values.forEach { runCatching { it.release() } }
        retrievers.clear()
        keyCache.values.forEach { it.recycle() }
        keyCache.clear()
    }

    companion object {
        fun parsePalette(s: String): List<Int> = s.split(',', ' ', ';').mapNotNull { p ->
            val x = p.trim(); if (x.isEmpty()) null else runCatching { Color.parseColor(if (x.startsWith("#")) x else "#$x") }.getOrNull()
        }

        private val presets = listOf(
            intArrayOf(Color.rgb(120, 200, 255), Color.rgb(200, 240, 210)),
            intArrayOf(Color.rgb(255, 190, 140), Color.rgb(255, 230, 180)),
            intArrayOf(Color.rgb(40, 30, 90), Color.rgb(110, 70, 170)),
            intArrayOf(Color.rgb(140, 220, 200), Color.rgb(230, 250, 200)),
            intArrayOf(Color.rgb(255, 170, 210), Color.rgb(250, 230, 255)),
        )

        fun locationPalette(name: String, palette: String?): IntArray {
            val p = palette?.let { parsePalette(it) }.orEmpty()
            if (p.size >= 2) return intArrayOf(p[0], p[1])
            return presets[Math.floorMod(name.hashCode(), presets.size)]
        }

        fun hashPalette(name: String): String {
            val hues = listOf("#FF6FAE,#FFE08A", "#5EC8FF,#D9F3FF", "#9B7BFF,#E3D9FF", "#FFB347,#FFF0C9", "#58D68D,#D5F5E3", "#FF7F6E,#FFE1DC")
            return hues[Math.floorMod(name.hashCode(), hues.size)]
        }

        fun darken(c: Int, k: Float) = Color.rgb((Color.red(c) * k).toInt(), (Color.green(c) * k).toInt(), (Color.blue(c) * k).toInt())
        fun lighten(c: Int, k: Float) = Color.rgb(
            (Color.red(c) + (255 - Color.red(c)) * k).toInt(), (Color.green(c) + (255 - Color.green(c)) * k).toInt(), (Color.blue(c) + (255 - Color.blue(c)) * k).toInt()
        )
    }
}
