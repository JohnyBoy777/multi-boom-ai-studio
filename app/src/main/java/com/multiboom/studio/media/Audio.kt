package com.multiboom.studio.media

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** 32 кГц моно: хорошее качество речи и музыки при умеренной памяти для 15-минутных серий. */
const val SAMPLE_RATE = 32000

object Wav {
    /** Читает WAV PCM 16-бит (моно/стерео, любая частота) и возвращает моно float @44.1 кГц. */
    fun readMono44k(file: File): FloatArray {
        val bytes = file.readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(bytes.size > 44 && String(bytes, 0, 4) == "RIFF") { "Некорректный WAV" }
        var pos = 12
        var channels = 1; var rate = 22050; var bits = 16
        var dataStart = -1; var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val len = bb.getInt(pos + 4)
            if (id == "fmt ") {
                channels = bb.getShort(pos + 10).toInt()
                rate = bb.getInt(pos + 12)
                bits = bb.getShort(pos + 22).toInt()
            } else if (id == "data") {
                dataStart = pos + 8
                dataLen = if (len <= 0 || dataStart + len > bytes.size) bytes.size - dataStart else len
                break
            }
            pos += 8 + len + (len and 1)
        }
        require(dataStart > 0 && bits == 16) { "Поддерживается только WAV PCM 16 бит" }
        val frames = dataLen / (2 * channels)
        val mono = FloatArray(frames)
        for (i in 0 until frames) {
            var s = 0f
            for (c in 0 until channels) s += bb.getShort(dataStart + (i * channels + c) * 2) / 32768f
            mono[i] = s / channels
        }
        return resample(mono, rate, SAMPLE_RATE)
    }

    fun resample(src: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to || src.isEmpty()) return src
        val outLen = (src.size.toLong() * to / from).toInt()
        val out = FloatArray(outLen)
        val ratio = from.toDouble() / to
        for (i in 0 until outLen) {
            val x = i * ratio
            val i0 = x.toInt().coerceAtMost(src.size - 1)
            val i1 = min(i0 + 1, src.size - 1)
            val f = (x - i0).toFloat()
            out[i] = src[i0] * (1 - f) + src[i1] * f
        }
        return out
    }

    /** Обрезает тишину по краям. */
    fun trimSilence(s: FloatArray, threshold: Float = 0.01f): FloatArray {
        var a = 0; var b = s.size - 1
        while (a < b && abs(s[a]) < threshold) a++
        while (b > a && abs(s[b]) < threshold) b--
        val pad = SAMPLE_RATE / 50
        return s.copyOfRange(max(0, a - pad), min(s.size, b + pad))
    }

    /** Огибающая громкости с шагом 1/50 с — для движения рта персонажа. */
    fun envelope(s: FloatArray): FloatArray {
        val win = SAMPLE_RATE / 50
        val n = s.size / win + 1
        val env = FloatArray(n)
        var peak = 0.0001f
        for (k in 0 until n) {
            var acc = 0.0
            val st = k * win; val en = min(s.size, st + win)
            for (i in st until en) acc += s[i] * s[i]
            env[k] = sqrt(acc / max(1, en - st)).toFloat()
            peak = max(peak, env[k])
        }
        for (k in env.indices) env[k] = (env[k] / peak).coerceIn(0f, 1f)
        return env
    }
}

/**
 * Оригинальная фоновая музыка, синтезируемая алгоритмически прямо в приложении —
 * никаких чужих записей, права принадлежат автору проекта.
 */
object MusicSynth {
    val moods = listOf("весёлая", "спокойная", "приключенческая", "волшебная", "без музыки")

    private fun midiHz(n: Int) = 440.0 * 2.0.pow((n - 69) / 12.0)

    fun generate(seconds: Float, mood: String, seed: Int): FloatArray =
        FloatArray((seconds * SAMPLE_RATE).toInt()).also { generateInto(it, mood, seed, 1f) }

    /** Синтезирует музыку прямо в буфер (без лишних копий в памяти). */
    fun generateInto(out: FloatArray, mood: String, seed: Int, gain: Float) {
        val total = out.size
        if (mood == "без музыки" || total == 0 || gain <= 0f) return
        val rnd = Random(seed)
        // Аккордовые прогрессии (ступени от тоники) и параметры по настроению
        val (bpm, root, prog, minor) = when (mood) {
            "спокойная" -> Quad(78, 57, listOf(0, 5, 3, 4), false)
            "приключенческая" -> Quad(118, 57, listOf(0, 5, 3, 4), true)
            "волшебная" -> Quad(92, 62, listOf(0, 3, 4, 0), false)
            else -> Quad(112, 60, listOf(0, 4, 5, 3), false)
        }
        val major = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        val minorSc = intArrayOf(0, 2, 3, 5, 7, 8, 10)
        val scale = if (minor) minorSc else major
        fun degree(d: Int): Int { val oct = Math.floorDiv(d, 7); return scale[Math.floorMod(d, 7)] + 12 * oct }

        val beat = 60.0 / bpm
        val barSamples = (beat * 4 * SAMPLE_RATE).toInt()
        val step = (beat / 2 * SAMPLE_RATE).toInt() // восьмые
        // мелодия: случайная, но повторяющаяся каждые 4 такта
        val melody = IntArray(32) { if (rnd.nextFloat() < 0.25f) -100 else rnd.nextInt(0, 8) }

        var bar = 0
        var barStart = 0
        while (barStart < total) {
            val chordDeg = prog[bar % prog.size]
            val chord = intArrayOf(degree(chordDeg), degree(chordDeg + 2), degree(chordDeg + 4))
            // бас: половинные ноты
            for (h in 0 until 2) addNote(out, barStart + h * barSamples / 2, barSamples / 2, midiHz(root - 24 + chord[0]), 0.22f * gain, Wave.TRIANGLE)
            // арпеджио восьмыми
            for (s in 0 until 8) {
                val n = root + chord[s % 3] + if (s % 6 >= 3) 12 else 0
                addNote(out, barStart + s * step, step, midiHz(n), 0.07f * gain, Wave.SINE)
            }
            // мелодия
            for (s in 0 until 8) {
                val m = melody[(bar % 4) * 8 + s]
                if (m >= 0 && s % 2 == 0) addNote(out, barStart + s * step, step * 2, midiHz(root + 12 + degree(chordDeg + m) - degree(chordDeg) + chord[0]), 0.08f * gain, Wave.SQUARE_SOFT)
            }
            barStart += barSamples
            bar++
        }
        // плавное появление и затухание
        val fade = min(total / 4, 2 * SAMPLE_RATE)
        for (i in 0 until fade) { val k = i.toFloat() / fade; out[i] *= k; out[total - 1 - i] *= k }
    }

    private data class Quad(val a: Int, val b: Int, val c: List<Int>, val d: Boolean)

    enum class Wave { SINE, TRIANGLE, SQUARE_SOFT }

    fun addNote(buf: FloatArray, start: Int, len: Int, hz: Double, amp: Float, wave: Wave) {
        val attack = SAMPLE_RATE / 200
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= buf.size) return
            val t = i.toDouble() / SAMPLE_RATE
            val ph = 2 * PI * hz * t
            val v = when (wave) {
                Wave.SINE -> sin(ph)
                Wave.TRIANGLE -> 2 / PI * kotlin.math.asin(sin(ph))
                Wave.SQUARE_SOFT -> (sin(ph) + sin(3 * ph) / 3 + sin(5 * ph) / 5) * 0.8
            }
            val env = min(1.0, i.toDouble() / attack) * exp(-3.0 * i / len)
            buf[idx] += (v * env * amp).toFloat()
        }
    }
}

/** Простые синтезированные звуковые эффекты (оригинальные). */
object Sfx {
    fun forDescription(desc: String): FloatArray? {
        val d = desc.lowercase()
        return when {
            d.isBlank() -> null
            listOf("звон", "дзинь", "колокол", "волшеб", "magic", "bell", "искр").any { d.contains(it) } -> bell()
            listOf("прыж", "бойн", "пружин", "jump", "boing").any { d.contains(it) } -> boing()
            listOf("хлоп", "поп", "пуф", "pop", "лопн").any { d.contains(it) } -> pop()
            listOf("шаг", "топ", "step").any { d.contains(it) } -> steps()
            listOf("свист", "ветер", "whoosh", "вжух", "полёт", "полет").any { d.contains(it) } -> whoosh()
            else -> pop()
        }
    }

    private fun bell(): FloatArray { val b = FloatArray(SAMPLE_RATE); listOf(1318.5, 1760.0, 2637.0).forEachIndexed { i, f -> MusicSynth.addNote(b, i * 3000, SAMPLE_RATE - i * 3000, f, 0.18f, MusicSynth.Wave.SINE) }; return b }
    private fun boing(): FloatArray {
        val n = SAMPLE_RATE / 2; val b = FloatArray(n); var ph = 0.0
        for (i in 0 until n) { val f = 180 + 420 * exp(-6.0 * i / n) * (1 + 0.3 * sin(i / 400.0)); ph += 2 * PI * f / SAMPLE_RATE; b[i] = (sin(ph) * 0.35 * (1 - i.toDouble() / n)).toFloat() }
        return b
    }
    private fun pop(): FloatArray { val n = SAMPLE_RATE / 8; val b = FloatArray(n); var ph = 0.0; for (i in 0 until n) { ph += 2 * PI * (900 - 600.0 * i / n) / SAMPLE_RATE; b[i] = (sin(ph) * 0.4 * exp(-8.0 * i / n)).toFloat() }; return b }
    private fun steps(): FloatArray { val b = FloatArray(SAMPLE_RATE); val r = Random(7); for (k in 0 until 4) { val st = k * SAMPLE_RATE / 4; for (i in 0 until 1500) b[st + i] = ((r.nextFloat() * 2 - 1) * 0.3f * exp(-i / 300.0)).toFloat() }; return b }
    private fun whoosh(): FloatArray { val n = SAMPLE_RATE * 7 / 10; val b = FloatArray(n); val r = Random(3); var lp = 0f; for (i in 0 until n) { lp += 0.08f * ((r.nextFloat() * 2 - 1) - lp); b[i] = lp * 1.6f * sin(PI * i / n).toFloat() }; return b }
}

object Mixer {
    fun addInto(dst: FloatArray, src: FloatArray, startSample: Int, gain: Float) {
        for (i in src.indices) { val j = startSample + i; if (j in dst.indices) dst[j] += src[i] * gain }
    }

    /** Мягкий лимитер и перевод в PCM16. */
    fun toPcm16(buf: FloatArray): ShortArray = ShortArray(buf.size) { i ->
        val x = buf[i]
        val y = if (abs(x) <= 0.8f) x else (0.8f + 0.2f * kotlin.math.tanh((abs(x) - 0.8f) / 0.2f)) * kotlin.math.sign(x)
        (y.coerceIn(-1f, 1f) * 32767).toInt().toShort()
    }
}
