package com.multiboom.studio

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multiboom.studio.data.CharacterEntity
import com.multiboom.studio.data.DialogueLine
import com.multiboom.studio.data.Episode
import com.multiboom.studio.data.Scene
import com.multiboom.studio.data.Series
import com.multiboom.studio.data.Transitions
import com.multiboom.studio.media.EpisodeRenderer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Проверки на реальном Android (эмулятор в CI): запуск UI, превью кадра, сборка MP4, экспорт/импорт. */
@RunWith(AndroidJUnit4::class)
class DeviceSmokeTest {
    private val app = ApplicationProvider.getApplicationContext<MultiBoomApp>()

    private fun seed(aspect: String, withDialogue: Boolean): Long = runBlocking {
        val sid = app.repo.createSeries(Series(title = "Тест-сериал", world = "Лесная поляна"))
        app.db.characters().insert(CharacterEntity(seriesId = sid, name = "Пуговка", palette = "#FF6FAE,#FFE08A"))
        app.db.characters().insert(CharacterEntity(seriesId = sid, name = "Ёжик", palette = "#8E5B3A,#F0D9B5"))
        val eid = app.db.episodes().insert(Episode(seriesId = sid, title = "Проверка", aspect = aspect, targetDurationSec = 30))
        val transitions = listOf(Transitions.CUT, Transitions.FADE, Transitions.SLIDE, Transitions.ZOOM)
        for (i in 0 until 4) {
            val scId = app.db.scenes().insert(
                Scene(episodeId = eid, orderIndex = i, title = "Сцена $i", action = "Герои играют", locationName = "Поляна",
                    characters = "Пуговка, Ёжик", camera = listOf("наезд", "отъезд", "панорама", "общий план")[i],
                    durationSec = 2.5f, transition = transitions[i], sfx = if (i == 1) "звон" else "")
            )
            if (withDialogue && i == 0) app.db.dialogue().insert(DialogueLine(sceneId = scId, orderIndex = 0, speaker = "Пуговка", text = "Привет! Как дела?", emotion = "радость"))
        }
        eid
    }

    @Test fun appLaunchesMainScreen() {
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            Thread.sleep(2500)
            sc.onActivity { assertTrue(!it.isFinishing) }
        }
    }

    @Test fun previewFrameRenders() = runBlocking {
        val eid = seed("16:9", withDialogue = false)
        val scene = app.db.scenes().byEpisode(eid).first()
        val bmp = EpisodeRenderer(app).previewFrame(scene.id, 0.5f)
        assertEquals(640, bmp.width); assertEquals(360, bmp.height)
        // кадр не пустой: есть разные цвета
        val colors = (0 until 50).map { bmp.getPixel(it * 12, 100 + it * 4) }.toSet()
        assertTrue("кадр однотонный", colors.size > 3)
    }

    private fun checkMp4(path: String, w: Int, h: Int, minSec: Float) {
        val f = File(path)
        assertTrue("нет файла", f.exists() && f.length() > 20_000)
        val ex = MediaExtractor(); ex.setDataSource(path)
        val mimes = (0 until ex.trackCount).map { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!! }
        ex.release()
        assertTrue("нет H.264: $mimes", mimes.contains(MediaFormat.MIMETYPE_VIDEO_AVC))
        assertTrue("нет AAC: $mimes", mimes.contains(MediaFormat.MIMETYPE_AUDIO_AAC))
        val r = MediaMetadataRetriever(); r.setDataSource(path)
        val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000f
        val vw = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
        val vh = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
        val frame = r.getFrameAtTime(4_000_000, MediaMetadataRetriever.OPTION_CLOSEST)
        r.release()
        assertEquals(w, vw); assertEquals(h, vh)
        assertTrue("длительность $dur < $minSec", dur >= minSec)
        assertTrue("кадр не декодируется", frame != null)
    }

    @Test fun rendersHorizontalMp4() = runBlocking {
        app.settings.resolution = 720
        val eid = seed("16:9", withDialogue = false)
        val v = withTimeout(600_000) { EpisodeRenderer(app).render(eid, { _, _ -> }, { false }) }
        checkMp4(v.path, 1280, 720, 15f)
        assertTrue(File(v.subtitlesPath!!).exists())
        assertEquals("RENDERED", app.db.episodes().get(eid)!!.status)
    }

    @Test fun rendersVerticalShortsMp4() = runBlocking {
        app.settings.resolution = 720
        val eid = seed("9:16", withDialogue = false)
        val v = withTimeout(600_000) { EpisodeRenderer(app).render(eid, { _, _ -> }, { false }) }
        checkMp4(v.path, 720, 1280, 15f)
    }

    /** С озвучкой: выполняется, только если на устройстве есть синтезатор речи. */
    @Test fun rendersWithVoiceIfTtsAvailable() = runBlocking {
        val ttsOk = runCatching { withTimeout(20_000) { app.tts.voices() } }.isSuccess
        org.junit.Assume.assumeTrue("TTS недоступен на этом образе", ttsOk)
        app.settings.resolution = 720
        val eid = seed("16:9", withDialogue = true)
        val v = withTimeout(600_000) { EpisodeRenderer(app).render(eid, { _, _ -> }, { false }) }
        checkMp4(v.path, 1280, 720, 15f)
        assertTrue(File(v.subtitlesPath!!).readText().contains("Пуговка: Привет!"))
    }

    @Test fun exportImportRoundTrip() = runBlocking {
        val eid = seed("16:9", withDialogue = true)
        val sid = app.db.episodes().get(eid)!!.seriesId
        val json = app.repo.exportSeriesJson(sid)
        val newSid = app.repo.importSeriesJson(json)
        assertEquals(2, app.db.characters().bySeries(newSid).size)
        val ep = app.db.episodes().bySeries(newSid).single()
        assertEquals(4, app.db.scenes().byEpisode(ep.id).size)
    }
}
