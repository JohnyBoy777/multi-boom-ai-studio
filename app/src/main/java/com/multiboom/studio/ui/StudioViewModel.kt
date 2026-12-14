package com.multiboom.studio.ui

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.multiboom.studio.MultiBoomApp
import com.multiboom.studio.ai.ScriptGenerator
import com.multiboom.studio.data.CharacterEntity
import com.multiboom.studio.data.DialogueLine
import com.multiboom.studio.data.Episode
import com.multiboom.studio.data.GenerationJob
import com.multiboom.studio.data.LocationEntity
import com.multiboom.studio.data.Scene
import com.multiboom.studio.data.Series
import com.multiboom.studio.data.VideoExport
import com.multiboom.studio.media.EpisodeRenderer
import com.multiboom.studio.media.TtsEngine
import com.multiboom.studio.work.JobTypes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import kotlin.math.max

class StudioViewModel(application: Application) : AndroidViewModel(application) {
    val app = application as MultiBoomApp
    private val db = app.db
    val repo = app.repo
    val settings = app.settings

    var darkTheme by mutableStateOf(settings.darkTheme)
        private set
    fun setDark(v: Boolean) { darkTheme = v; settings.darkTheme = v }

    /** Сообщения для Snackbar. */
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    fun say(m: String) { messages.tryEmit(m) }

    var busy by mutableStateOf<String?>(null)
        private set

    fun task(label: String? = null, block: suspend () -> Unit) {
        viewModelScope.launch {
            busy = label
            try { block() } catch (e: Throwable) { say(e.message ?: e.javaClass.simpleName) } finally { busy = null }
        }
    }

    // ---------- Потоки данных ----------
    val seriesList = db.series().observeAll()
    fun series(id: Long) = db.series().observe(id)
    fun characters(seriesId: Long) = db.characters().observeBySeries(seriesId)
    val allCharacters = db.characters().observeAll()
    fun locations(seriesId: Long) = db.locations().observeBySeries(seriesId)
    val allLocations = db.locations().observeAll()
    fun episodes(seriesId: Long) = db.episodes().observeBySeries(seriesId)
    fun episode(id: Long) = db.episodes().observe(id)
    val scheduled = db.episodes().observeScheduled()
    fun scenes(episodeId: Long) = db.scenes().observeByEpisode(episodeId)
    fun scene(id: Long) = db.scenes().observe(id)
    fun dialogue(sceneId: Long) = db.dialogue().observeByScene(sceneId)
    fun episodeDialogue(episodeId: Long) = db.dialogue().observeByEpisode(episodeId)
    val jobs = db.jobs().observeAll()
    val activeJobs = db.jobs().observeActive()
    fun episodeJobs(episodeId: Long) = db.jobs().observeByEpisode(episodeId)
    val videos = db.videos().observeAll()
    fun episodeVideos(episodeId: Long) = db.videos().observeByEpisode(episodeId)
    val costs = db.costs().observeAll()
    val costTotal = db.costs().observeTotal()

    val llmReady get() = app.llm.isConfigured
    val imagesReady get() = app.images.isConfigured && settings.useAiImages
    val runwayReady get() = app.runway.isConfigured

    // ---------- Сериалы ----------
    fun saveSeries(s: Series, onSaved: (Long) -> Unit = {}) = task {
        val id = if (s.id == 0L) repo.createSeries(s) else { repo.updateSeries(s); s.id }
        onSaved(id)
    }
    fun deleteSeries(s: Series) = task { repo.deleteSeries(s); say("Сериал удалён") }

    // ---------- Персонажи / локации ----------
    suspend fun getCharacter(id: Long) = db.characters().get(id)
    suspend fun getLocation(id: Long) = db.locations().get(id)
    fun saveCharacter(c: CharacterEntity, done: () -> Unit = {}) = task {
        if (c.id == 0L) db.characters().insert(c) else db.characters().update(c); done()
    }
    fun deleteCharacter(c: CharacterEntity) = task { db.characters().delete(c) }
    fun saveLocation(l: LocationEntity, done: () -> Unit = {}) = task {
        if (l.id == 0L) db.locations().insert(l) else db.locations().update(l); done()
    }
    fun deleteLocation(l: LocationEntity) = task { db.locations().delete(l) }

    /** Копирует выбранное изображение в хранилище приложения. */
    suspend fun importImage(uri: Uri, sub: String): String = withContext(Dispatchers.IO) {
        val f = File(repo.mediaDir(sub), "img_${System.currentTimeMillis()}.jpg")
        val bmp = app.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) } ?: error("Не удалось открыть изображение")
        val k = minOf(1f, 1536f / max(bmp.width, bmp.height))
        val scaled = if (k < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true) else bmp
        f.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        f.absolutePath
    }

    // ---------- Серии ----------
    fun createEpisode(seriesId: Long, title: String, genre: String, duration: Int, logline: String, season: Int = 1, onCreated: (Long) -> Unit = {}) = task {
        onCreated(repo.createEpisode(seriesId, title.ifBlank { "Новая серия" }, season, genre, duration, logline))
    }
    fun saveEpisode(e: Episode) = task { db.episodes().update(e) }
    fun deleteEpisode(e: Episode) = task { db.episodes().delete(e) }

    // ---------- Сцены и реплики ----------
    fun saveScene(s: Scene) = task { db.scenes().update(s) }
    fun addScene(episodeId: Long, onCreated: (Long) -> Unit = {}) = task { onCreated(repo.addScene(episodeId)) }
    fun moveScene(s: Scene, delta: Int) = task { repo.moveScene(s.episodeId, s.id, delta) }
    fun deleteScene(s: Scene) = task { repo.deleteScene(s) }
    fun saveLine(d: DialogueLine) = task { db.dialogue().update(d) }
    fun addLine(sceneId: Long, count: Int, speaker: String) = task { db.dialogue().insert(DialogueLine(sceneId = sceneId, orderIndex = count, speaker = speaker, text = "")) }
    fun deleteLine(d: DialogueLine) = task { db.dialogue().delete(d) }
    suspend fun getScene(id: Long) = db.scenes().get(id)
    suspend fun getVideo(id: Long) = db.videos().get(id)
    suspend fun episodeScenes(id: Long) = db.scenes().byEpisode(id)
    suspend fun getLines(sceneId: Long) = db.dialogue().byScene(sceneId)
    suspend fun getEpisode(id: Long) = db.episodes().get(id)
    suspend fun getSeries(id: Long) = db.series().get(id)
    suspend fun seriesCharacters(seriesId: Long) = db.characters().bySeries(seriesId)

    /** Сохраняет сцену вместе со всеми репликами. */
    fun saveSceneWithLines(s: Scene, lines: List<DialogueLine>, done: () -> Unit = {}) = task {
        db.scenes().update(s)
        db.dialogue().deleteByScene(s.id)
        db.dialogue().insertAll(lines.filter { it.text.isNotBlank() }.mapIndexed { i, l -> l.copy(id = 0, sceneId = s.id, orderIndex = i) })
        say("Сцена сохранена")
        done()
    }

    fun setUserKeyframe(s: Scene, uri: Uri) = task("Загружаю кадр…") {
        val path = importImage(uri, "keyframes")
        db.scenes().update(s.copy(keyframePath = path, keyframeSource = "USER"))
    }

    fun clearClip(s: Scene) = task { db.scenes().update(s.copy(clipPath = null, clipProvider = null)) }
    fun clearKeyframe(s: Scene) = task { db.scenes().update(s.copy(keyframePath = null, keyframeSource = null)) }

    suspend fun previewFrame(sceneId: Long, fraction: Float): Bitmap = withContext(Dispatchers.Default) {
        EpisodeRenderer(app).previewFrame(sceneId, fraction)
    }

    // ---------- Задания ----------
    fun startScript(episodeId: Long, seriesId: Long, idea: String) = task {
        if (!llmReady) error("Подключите текстовый ИИ в разделе «ИИ-сервисы»")
        app.jobs.enqueue(GenerationJob(type = JobTypes.SCRIPT, episodeId = episodeId, seriesId = seriesId, params = JSONObject().put("idea", idea).toString()))
        say("Сценарий поставлен в очередь")
    }
    fun startStoryboard(episodeId: Long, force: Boolean) = task {
        if (!imagesReady) error("Включите и подключите генерацию изображений в «ИИ-сервисы»")
        app.jobs.enqueue(GenerationJob(type = JobTypes.STORYBOARD, episodeId = episodeId, params = JSONObject().put("force", force).toString()))
        say("Раскадровка поставлена в очередь")
    }
    fun startSceneImage(scene: Scene) = task {
        if (!imagesReady) error("Включите и подключите генерацию изображений в «ИИ-сервисы»")
        app.jobs.enqueue(GenerationJob(type = JobTypes.SCENE_IMAGE, episodeId = scene.episodeId, sceneId = scene.id))
        say("Кадр сцены в очереди")
    }
    fun startSceneVideo(scene: Scene) = task {
        if (!runwayReady) error("Подключите Runway в «ИИ-сервисы»")
        app.jobs.enqueue(GenerationJob(type = JobTypes.SCENE_VIDEO, episodeId = scene.episodeId, sceneId = scene.id))
        say("Видео сцены в очереди Runway")
    }
    fun startRender(episodeId: Long) = task {
        app.jobs.enqueue(GenerationJob(type = JobTypes.RENDER, episodeId = episodeId))
        say("Сборка MP4 запущена. Можно свернуть приложение.")
    }
    fun cancelJob(id: Long) = task { app.jobs.cancel(id) }
    fun retryJob(id: Long) = task { app.jobs.retry(id) }
    fun clearFinishedJobs() = task { db.jobs().clearFinished() }

    // ---------- Оценка стоимости ----------
    fun estimateScriptUsd(durationSec: Int) = ScriptGenerator.estimateTokens(durationSec) / 1000.0 * settings.llmUsdPer1k
    fun estimateImageUsd(count: Int) = count * settings.imageUsdEach
    fun estimateClipUsd(scene: Scene) = app.runway.estimateUsd(scene.durationSec)
    fun clipSeconds(scene: Scene) = app.runway.clipSeconds(scene.durationSec)

    // ---------- Быстрые ИИ-помощники ----------
    private suspend fun <T> ai(label: String, block: suspend (ScriptGenerator) -> T): T {
        if (!llmReady) error("Подключите текстовый ИИ в разделе «ИИ-сервисы»")
        val g = ScriptGenerator(app.llm)
        val r = block(g)
        repo.logCost("Текстовый ИИ (${settings.llmModel})", label, g.tokensUsed / 1000.0 * settings.llmUsdPer1k, note = "${g.tokensUsed} токенов")
        return r
    }

    fun suggestSeries(wish: String, onResult: (List<Triple<String, String, String>>) -> Unit) = task("ИИ придумывает идеи…") { onResult(ai("Идеи сериалов") { it.suggestSeriesIdeas(wish) }) }
    fun suggestTitles(desc: String, onResult: (List<String>) -> Unit) = task("ИИ подбирает названия…") { onResult(ai("Названия") { it.suggestTitles(desc) }) }
    fun characterFromText(text: String, onResult: (JSONObject) -> Unit) = task("ИИ создаёт персонажа…") { onResult(ai("Персонаж") { it.characterFromText(text) }) }

    fun planSeason(seriesId: Long, season: Int, count: Int) = task("ИИ планирует сезон…") {
        val s = db.series().get(seriesId)!!
        val plan = ai("План сезона") { it.planSeason(s, db.characters().bySeries(seriesId), db.locations().bySeries(seriesId), season, count) }
        plan.forEach { (t, l) -> repo.createEpisode(seriesId, t, season, logline = l) }
        say("Добавлено серий: ${plan.size}")
    }

    fun regenerateScene(scene: Scene, wish: String) = task("ИИ переписывает сцену…") {
        val ep = db.episodes().get(scene.episodeId)!!
        val s = db.series().get(ep.seriesId)!!
        val (ns, lines) = ai("Перегенерация сцены") { it.regenerateScene(s, db.characters().bySeries(s.id), db.locations().bySeries(s.id), "${ep.title}. ${ep.logline}", scene, wish) }
        db.scenes().update(ns.copy(keyframePath = scene.keyframePath, keyframeSource = scene.keyframeSource, clipPath = null, clipProvider = null))
        db.dialogue().deleteByScene(scene.id)
        db.dialogue().insertAll(lines.mapIndexed { i, l -> l.copy(sceneId = scene.id, orderIndex = i) })
        say("Сцена переписана")
    }

    fun youtubeMeta(episode: Episode) = task("ИИ готовит описание…") {
        val s = db.series().get(episode.seriesId)!!
        val text = db.scenes().byEpisode(episode.id).joinToString(" ") { it.action }
        val m = ai("Метаданные YouTube") { it.youtubeMetadata(s, episode, text) }
        val tags = m.optJSONArray("tags")?.let { a -> (0 until a.length()).joinToString(", ") { a.getString(it) } } ?: ""
        db.episodes().update(episode.copy(ytTitle = m.optString("title"), ytDescription = m.optString("description"), ytTags = tags))
    }

    // ---------- Голоса ----------
    suspend fun voices(): List<TtsEngine.VoiceInfo> = app.tts.voices()
    fun speak(text: String, voice: String, pitch: Float, rate: Float, lang: String) = task { app.tts.speak(text, voice, lang, pitch, rate) }
    fun speakLine(line: DialogueLine, chars: List<CharacterEntity>, lang: String) = task {
        val v = EpisodeRenderer(app).voiceFor(line.speaker, chars)
        val (pk, rk) = TtsEngine.emotionTweak(line.emotion)
        app.tts.speak(line.text, v.name, lang, v.pitch * pk, v.rate * rk)
    }

    // ---------- Видео ----------
    fun deleteVideo(v: VideoExport) = task {
        File(v.path).delete(); v.subtitlesPath?.let { File(it).delete() }
        db.videos().delete(v)
    }

    fun saveToGallery(v: VideoExport) = task("Сохраняю в галерею…") {
        withContext(Dispatchers.IO) {
            val resolver = app.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, File(v.path).name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MultiBoom")
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("Нет доступа к галерее")
            resolver.openOutputStream(uri)!!.use { o -> File(v.path).inputStream().use { it.copyTo(o) } }
        }
        say("Сохранено в Фильмы/MultiBoom")
    }

    /** Миниатюра YouTube 1280×720: кадр сцены + крупное название. */
    fun makeThumbnail(episode: Episode, scene: Scene?, onDone: (String) -> Unit) = task("Создаю миниатюру…") {
        val path = withContext(Dispatchers.Default) {
            val w = 1280; val h = 720
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val src = scene?.keyframePath?.let { BitmapFactory.decodeFile(it) }
                ?: scene?.let { EpisodeRenderer(app).previewFrame(it.id, 0.5f) }
            if (src != null) {
                val k = max(w.toFloat() / src.width, h.toFloat() / src.height)
                val m = Matrix().apply { postScale(k, k); postTranslate((w - src.width * k) / 2, (h - src.height * k) / 2) }
                c.drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
            } else {
                c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(124, 77, 255), Color.rgb(255, 79, 163), Shader.TileMode.CLAMP) })
            }
            c.drawRect(0f, h * 0.62f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, h * 0.62f, 0f, h.toFloat(), Color.TRANSPARENT, Color.argb(200, 0, 0, 0), Shader.TileMode.CLAMP) })
            val title = episode.ytTitle.ifBlank { episode.title }
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 76f; typeface = Typeface.DEFAULT_BOLD; setShadowLayer(8f, 0f, 4f, Color.BLACK) }
            val layout = StaticLayout.Builder.obtain(title, 0, title.length, tp, w - 80).setAlignment(Layout.Alignment.ALIGN_NORMAL).setMaxLines(2).build()
            c.save(); c.translate(40f, h - layout.height - 40f); layout.draw(c); c.restore()
            val f = File(repo.mediaDir("thumbnails"), "thumb_e${episode.id}_${System.currentTimeMillis()}.jpg")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            f.absolutePath
        }
        onDone(path)
    }

    // ---------- ИИ-сервисы ----------
    fun hasKey(name: String) = app.secure.has(name)
    fun setKey(name: String, value: String?) { app.secure.put(name, value) }
    fun testLlm() = task("Проверка подключения…") {
        val r = app.llm.chat("Отвечай очень коротко.", "Ответь словом: работает", json = false, temperature = 0.0)
        say("Текстовый ИИ отвечает: ${r.text.trim().take(60)}")
    }

    fun storageMb(): Double = repo.filesRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1_048_576.0
    fun clearVoiceCache() = task { repo.mediaDir("voice").listFiles()?.forEach { it.delete() }; say("Кеш озвучки очищен") }

    // ---------- Резервные копии ----------
    fun exportProject(seriesId: Long, uri: Uri) = task("Экспорт проекта…") {
        val json = repo.exportSeriesJson(seriesId)
        withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(uri)!!.use { it.write(json.toByteArray()) } }
        say("Проект сохранён")
    }

    fun importProject(uri: Uri) = task("Импорт проекта…") {
        val json = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }
        repo.importSeriesJson(json)
        say("Проект импортирован")
    }
}
