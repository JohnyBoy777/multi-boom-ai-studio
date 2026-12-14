package com.multiboom.studio.media

import android.graphics.Bitmap
import com.multiboom.studio.MultiBoomApp
import com.multiboom.studio.ai.PromptBuilder
import com.multiboom.studio.data.CharacterEntity
import com.multiboom.studio.data.DialogueLine
import com.multiboom.studio.data.Episode
import com.multiboom.studio.data.LocationEntity
import com.multiboom.studio.data.Scene
import com.multiboom.studio.data.Series
import com.multiboom.studio.data.VideoExport
import java.io.File
import java.security.MessageDigest
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Полная сборка серии в MP4: озвучка → таймлайн → аудиомикс → кадры → H.264/AAC. */
class EpisodeRenderer(private val app: MultiBoomApp) {
    private val db get() = app.db

    data class Dims(val w: Int, val h: Int)

    fun dims(aspect: String, preview: Boolean = false): Dims {
        val short = if (preview) 360 else app.settings.resolution
        val long = short * 16 / 9
        return if (aspect == "9:16") Dims(short, long) else Dims(long, short)
    }

    class Voice(val name: String, val pitch: Float, val rate: Float)

    fun voiceFor(speaker: String, chars: List<CharacterEntity>): Voice {
        val c = chars.firstOrNull { it.name.trim().equals(speaker.trim(), ignoreCase = true) }
        return if (c != null) Voice(c.voiceName, c.voicePitch, c.voiceRate) else Voice("", 1.0f, 0.95f)
    }

    /** Озвучивает реплику (с кешированием по тексту и параметрам голоса). */
    suspend fun voiceLine(line: DialogueLine, chars: List<CharacterEntity>, language: String): File {
        val v = voiceFor(line.speaker, chars)
        val (pk, rk) = TtsEngine.emotionTweak(line.emotion)
        val pitch = v.pitch * pk; val rate = v.rate * rk
        val key = md5("${line.text}|${v.name}|$pitch|$rate|$language")
        val f = File(app.repo.mediaDir("voice"), "$key.wav")
        if (!f.exists() || f.length() < 100) app.tts.synthesize(line.text, v.name, language, pitch, rate, f)
        return f
    }

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    class Plan(val scenes: List<RenderScene>, val titleDur: Float, val endDur: Float, val voices: List<Pair<RenderLine, FloatArray>>)

    private suspend fun plan(
        series: Series, episode: Episode, withAudio: Boolean, onlySceneId: Long? = null,
        onVoice: (Int, Int) -> Unit = { _, _ -> },
    ): Plan {
        val scenes = db.scenes().byEpisode(episode.id).let { l -> if (onlySceneId != null) l.filter { it.id == onlySceneId } else l }
        require(scenes.isNotEmpty()) { "В серии нет сцен. Сначала создайте сценарий." }
        val chars = db.characters().bySeries(series.id)
        val locs = db.locations().bySeries(series.id)
        val titleDur = if (episode.titleCard && onlySceneId == null) 3f else 0f
        val endDur = if (episode.titleCard && onlySceneId == null) 2.5f else 0f
        var t = titleDur
        val result = ArrayList<RenderScene>()
        val voices = ArrayList<Pair<RenderLine, FloatArray>>()
        val totalLines = scenes.sumOf { db.dialogue().byScene(it.id).size }
        var done = 0
        scenes.forEachIndexed { i, sc ->
            val lines = db.dialogue().byScene(sc.id)
            var cursor = t + 0.5f
            val rl = ArrayList<RenderLine>()
            lines.forEach { l ->
                if (withAudio) {
                    val wav = voiceLine(l, chars, series.language)
                    val samples = Wav.trimSilence(Wav.readMono44k(wav))
                    val len = samples.size / SAMPLE_RATE.toFloat()
                    val r = RenderLine(l.speaker, l.text, cursor, cursor + len, Wav.envelope(samples))
                    rl += r; voices += r to samples
                    cursor += len + 0.3f
                    onVoice(++done, totalLines)
                } else {
                    val len = max(1.2f, l.text.length / 14f)
                    rl += RenderLine(l.speaker, l.text, cursor, cursor + len, null)
                    cursor += len + 0.3f
                }
            }
            val dur = max(sc.durationSec, cursor - t + 0.4f)
            val loc = matchLocation(sc, locs)
            result += RenderScene(
                index = i, scene = sc, start = t, duration = dur, lines = rl,
                keyframe = sc.keyframePath?.let { File(it) }?.takeIf { it.exists() },
                clip = sc.clipPath?.let { File(it) }?.takeIf { it.exists() },
                chars = PromptBuilder.sceneCharacters(sc, chars),
                locationPalette = FrameRenderer.locationPalette(sc.locationName, loc?.palette),
            )
            t += dur
        }
        return Plan(result, titleDur, endDur, voices)
    }

    private fun matchLocation(sc: Scene, locs: List<LocationEntity>) =
        locs.firstOrNull { it.name.equals(sc.locationName, true) } ?: locs.firstOrNull { sc.locationName.contains(it.name, true) }

    /** Быстрый предпросмотр одного кадра сцены (без звука). */
    suspend fun previewFrame(sceneId: Long, fraction: Float): Bitmap {
        val sc = db.scenes().get(sceneId) ?: error("Сцена не найдена")
        val ep = db.episodes().get(sc.episodeId)!!
        val series = db.series().get(ep.seriesId)!!
        val p = plan(series, ep, withAudio = false, onlySceneId = sceneId)
        val d = dims(ep.aspect, preview = true)
        val r = FrameRenderer(d.w, d.h, p.scenes, series.title, ep.title, 0f, 0f, ep.subtitles)
        val rs = p.scenes.first()
        val bmp = r.frameAt(rs.start + rs.duration * fraction.coerceIn(0f, 0.99f))
        val copy = bmp.copy(Bitmap.Config.ARGB_8888, false)
        r.release()
        return copy
    }

    /** Полная сборка. Возвращает запись о готовом видео. */
    suspend fun render(episodeId: Long, onProgress: (Float, String) -> Unit, isCancelled: () -> Boolean): VideoExport {
        val ep = db.episodes().get(episodeId) ?: error("Серия не найдена")
        val series = db.series().get(ep.seriesId) ?: error("Сериал не найден")
        onProgress(0.01f, "Озвучивание реплик…")
        val p = plan(series, ep, withAudio = true) { d, n -> onProgress(0.02f + 0.18f * d / max(1, n), "Озвучивание: $d из $n") }
        val d = dims(ep.aspect)
        val fps = app.settings.fps
        val renderer = FrameRenderer(d.w, d.h, p.scenes, series.title, "Серия ${ep.number}. ${ep.title}", p.titleDur, p.endDur, ep.subtitles)
        val total = renderer.totalDuration

        onProgress(0.2f, "Сведение звука…")
        val audio = FloatArray(ceil(total * SAMPLE_RATE).toInt() + SAMPLE_RATE / 10)
        MusicSynth.generateInto(audio, ep.musicMood, (series.id * 31 + ep.id).toInt(), ep.musicVolume)
        // приглушаем музыку во время реплик (ducking), прямо в буфере
        val ramp = SAMPLE_RATE / 5
        p.voices.forEach { (l, _) ->
            val a = (l.start * SAMPLE_RATE).toInt(); val b = (l.end * SAMPLE_RATE).toInt()
            for (i in max(0, a - ramp) until min(audio.size, b + ramp)) {
                val k = when { i < a -> (a - i).toFloat() / ramp; i > b -> (i - b).toFloat() / ramp; else -> 0f }
                audio[i] *= 0.4f + 0.6f * k
            }
        }
        p.voices.forEach { (l, s) -> Mixer.addInto(audio, s, (l.start * SAMPLE_RATE).toInt(), ep.voiceVolume) }
        p.scenes.forEach { rs -> Sfx.forDescription(rs.scene.sfx)?.let { Mixer.addInto(audio, it, ((rs.start + 0.25f) * SAMPLE_RATE).toInt(), 0.6f) } }
        val pcm = Mixer.toPcm16(audio)

        val dir = app.repo.mediaDir("videos")
        val stamp = System.currentTimeMillis()
        val file = File(dir, "s${series.id}_e${ep.id}_${ep.aspect.replace(':', 'x')}_$stamp.mp4")
        val frames = ceil(total * fps).toInt()
        try {
            Mp4Encoder(file, d.w, d.h, fps, app.settings.videoMbps * 1_000_000).encode(
                totalFrames = frames,
                pcm = pcm,
                renderFrame = { i -> renderer.frameAt(i.toFloat() / fps) },
                onProgress = { f -> onProgress(0.22f + 0.77f * f, "Кадры: ${(f * frames).toInt()} из $frames") },
                isCancelled = isCancelled,
            )
        } finally {
            renderer.release()
        }
        val srt = File(dir, file.nameWithoutExtension + ".srt")
        srt.writeText(buildSrt(p.scenes.flatMap { it.lines }))

        val v = VideoExport(
            seriesId = series.id, episodeId = ep.id, title = "${series.title} — ${ep.title}", path = file.absolutePath,
            aspect = ep.aspect, width = d.w, height = d.h, durationSec = total, sizeBytes = file.length(),
            containsAiVideo = p.scenes.any { it.clip != null }, subtitlesPath = srt.absolutePath,
        )
        val id = db.videos().insert(v)
        db.episodes().update(ep.copy(status = "RENDERED"))
        return v.copy(id = id)
    }

    companion object {
        fun buildSrt(lines: List<RenderLine>): String = buildString {
            lines.forEachIndexed { i, l ->
                appendLine(i + 1)
                appendLine("${ts(l.start)} --> ${ts(l.end)}")
                appendLine(if (l.speaker.lowercase().contains("рассказ") || l.speaker.isBlank()) l.text else "${l.speaker}: ${l.text}")
                appendLine()
            }
        }

        fun ts(sec: Float): String {
            val ms = (sec * 1000).toLong()
            return "%02d:%02d:%02d,%03d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
        }
    }
}
