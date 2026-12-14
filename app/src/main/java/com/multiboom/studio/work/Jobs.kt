package com.multiboom.studio.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.multiboom.studio.MultiBoomApp
import com.multiboom.studio.R
import com.multiboom.studio.ai.PromptBuilder
import com.multiboom.studio.ai.SafetyFilter
import com.multiboom.studio.ai.ScriptGenerator
import com.multiboom.studio.data.AppDatabase
import com.multiboom.studio.data.GenerationJob
import com.multiboom.studio.media.EpisodeRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

object JobTypes {
    const val SCRIPT = "SCRIPT"
    const val STORYBOARD = "STORYBOARD"
    const val SCENE_IMAGE = "SCENE_IMAGE"
    const val SCENE_VIDEO = "SCENE_VIDEO"
    const val RENDER = "RENDER"
    fun label(t: String) = when (t) {
        SCRIPT -> "Сценарий"; STORYBOARD -> "Раскадровка (ИИ)"; SCENE_IMAGE -> "Кадр сцены (ИИ)"
        SCENE_VIDEO -> "Видео сцены (Runway)"; RENDER -> "Сборка MP4"; else -> t
    }
}

/** Очередь заданий: хранится в Room, исполняется WorkManager'ом, переживает перезапуск приложения. */
class JobScheduler(private val context: Context, private val db: AppDatabase) {
    private val wm get() = WorkManager.getInstance(context)

    suspend fun enqueue(job: GenerationJob): Long {
        val id = db.jobs().insert(job.copy(status = "QUEUED", message = "В очереди"))
        schedule(id, ExistingWorkPolicy.KEEP)
        return id
    }

    private fun schedule(id: Long, policy: ExistingWorkPolicy) {
        wm.enqueueUniqueWork("job-$id", policy, OneTimeWorkRequestBuilder<JobWorker>().setInputData(workDataOf("jobId" to id)).build())
    }

    suspend fun resumePending() {
        db.jobs().active().forEach { schedule(it.id, ExistingWorkPolicy.KEEP) }
    }

    suspend fun cancel(id: Long) {
        wm.cancelUniqueWork("job-$id")
        db.jobs().get(id)?.let { db.jobs().update(it.copy(status = "CANCELLED", message = "Отменено", updatedAt = System.currentTimeMillis())) }
    }

    suspend fun retry(id: Long) {
        val j = db.jobs().get(id) ?: return
        db.jobs().update(j.copy(status = "QUEUED", progress = 0f, error = null, message = "Повтор", updatedAt = System.currentTimeMillis()))
        schedule(id, ExistingWorkPolicy.REPLACE)
    }
}

class JobWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    private val app = ctx.applicationContext as MultiBoomApp
    private val db get() = app.db
    private var lastWrite = 0L

    override suspend fun doWork(): Result {
        val id = inputData.getLong("jobId", -1)
        var job = db.jobs().get(id) ?: return Result.success()
        if (job.status == "DONE" || job.status == "CANCELLED") return Result.success()
        job = job.copy(status = "RUNNING", message = "Выполняется", error = null, updatedAt = System.currentTimeMillis())
        db.jobs().update(job)
        tryForeground(job)
        return try {
            val msg = when (job.type) {
                JobTypes.SCRIPT -> runScript(job)
                JobTypes.STORYBOARD -> runStoryboard(job)
                JobTypes.SCENE_IMAGE -> { runSceneImage(job, job.sceneId!!); "Кадр готов" }
                JobTypes.SCENE_VIDEO -> runSceneVideo(job)
                JobTypes.RENDER -> runRender(job)
                else -> error("Неизвестный тип задания")
            }
            finish(id, "DONE", 1f, msg, null)
            Result.success()
        } catch (e: CancellationException) {
            val cur = db.jobs().get(id)
            if (cur?.status == "RUNNING") db.jobs().update(cur.copy(status = "QUEUED", message = "Прервано системой — продолжится автоматически"))
            throw e
        } catch (e: InterruptedException) {
            finish(id, "CANCELLED", 0f, "Отменено", null)
            Result.success()
        } catch (e: Throwable) {
            finish(id, "FAILED", job.progress, "Ошибка", e.message ?: e.javaClass.simpleName)
            Result.success()
        }
    }

    private suspend fun finish(id: Long, status: String, progress: Float, msg: String, err: String?) {
        val cur = db.jobs().get(id) ?: return
        if (cur.status == "CANCELLED" && status != "CANCELLED") return
        db.jobs().update(cur.copy(status = status, progress = progress, message = msg, error = err, updatedAt = System.currentTimeMillis()))
    }

    private suspend fun progress(id: Long, p: Float, msg: String) {
        val now = System.currentTimeMillis()
        if (now - lastWrite < 700 && p < 1f) return
        lastWrite = now
        db.jobs().get(id)?.let { if (it.status == "RUNNING") db.jobs().update(it.copy(progress = p, message = msg, updatedAt = now)) }
        setProgress(workDataOf("p" to p))
    }

    @Volatile private var repP = -1f
    @Volatile private var repMsg = ""

    /** Обычные (не suspend) колбэки прогресса → периодическая запись в БД. */
    private suspend fun <T> withReporter(id: Long, block: suspend (report: (Float, String) -> Unit) -> T): T = coroutineScope {
        val ticker = launch {
            var last = -2f
            while (isActive) {
                delay(800)
                if (repP >= 0f && repP != last) { last = repP; progress(id, repP, repMsg) }
            }
        }
        try {
            block { p, m -> repP = p; repMsg = m }
        } finally {
            ticker.cancel()
        }
    }

    private suspend fun tryForeground(job: GenerationJob) {
        try {
            val n = NotificationCompat.Builder(applicationContext, MultiBoomApp.CHANNEL_JOBS)
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setContentTitle("MULTI BOOM: ${JobTypes.label(job.type)}")
                .setContentText("Идёт работа в фоне")
                .setOngoing(true).setProgress(0, 0, true).build()
            val info = if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(job.id.toInt(), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else ForegroundInfo(job.id.toInt(), n)
            setForeground(info)
        } catch (_: Throwable) {
            // Система может запретить фоновый сервис — работа продолжится как обычная задача.
        }
    }

    private fun params(job: GenerationJob) = runCatching { JSONObject(job.params) }.getOrDefault(JSONObject())

    private suspend fun runScript(job: GenerationJob): String {
        val ep = db.episodes().get(job.episodeId!!) ?: error("Серия удалена")
        val series = db.series().get(ep.seriesId)!!
        val gen = ScriptGenerator(app.llm)
        val result = withReporter(job.id) { report ->
            gen.generateEpisode(series, db.characters().bySeries(series.id), db.locations().bySeries(series.id), ep, params(job).optString("idea"), report)
        }
        app.repo.logCost("Текстовый ИИ (${app.settings.llmModel})", "Сценарий серии", gen.tokensUsed / 1000.0 * app.settings.llmUsdPer1k, job.id, "${gen.tokensUsed} токенов")
        val fullText = result.scenes.joinToString("\n") { (s, l) -> s.action + " " + l.joinToString(" ") { it.text } }
        val report = SafetyFilter.check(fullText)
        app.repo.replaceScript(ep.id, result.scenes)
        db.episodes().update(ep.copy(
            title = result.title.ifBlank { ep.title }, logline = result.logline.ifBlank { ep.logline },
            summary = result.summary, status = "SCRIPT",
        ))
        if (result.summary.isNotBlank()) app.repo.appendStoryMemory(series.id, "S${ep.season}E${ep.number} «${result.title.ifBlank { ep.title }}»: ${result.summary}")
        return if (report.hasWarnings) "Готово, но проверьте: ${report.describe()}" else "Сценарий готов: ${result.scenes.size} сцен, проверка безопасности пройдена"
    }

    private suspend fun runSceneImage(job: GenerationJob, sceneId: Long) {
        val sc = db.scenes().get(sceneId) ?: error("Сцена удалена")
        val ep = db.episodes().get(sc.episodeId)!!
        val series = db.series().get(ep.seriesId)!!
        val chars = PromptBuilder.sceneCharacters(sc, db.characters().bySeries(series.id))
        val loc = db.locations().bySeries(series.id).firstOrNull { it.name.equals(sc.locationName, true) }
        val prompt = PromptBuilder.keyframePrompt(series, sc, chars, loc, ep.aspect == "9:16")
        val refs = chars.flatMap { c -> c.references.lines().filter { it.isNotBlank() }.map { File(it) } }
        val out = File(app.repo.mediaDir("keyframes"), "scene_${sc.id}_${System.currentTimeMillis()}.png")
        app.images.generate(prompt, ep.aspect == "9:16", refs, out)
        app.repo.logCost("Изображения (${app.settings.imageModel})", "Ключевой кадр", app.settings.imageUsdEach, job.id, sc.title)
        db.scenes().update(sc.copy(keyframePath = out.absolutePath, keyframeSource = "AI"))
    }

    private suspend fun runStoryboard(job: GenerationJob): String {
        val force = params(job).optBoolean("force", false)
        val scenes = db.scenes().byEpisode(job.episodeId!!).filter { force || it.keyframePath == null }
        if (scenes.isEmpty()) return "Все кадры уже есть"
        scenes.forEachIndexed { i, sc ->
            if (isStopped) throw CancellationException()
            progress(job.id, i.toFloat() / scenes.size, "Кадр ${i + 1} из ${scenes.size}")
            // при возобновлении без force уже готовые кадры отфильтрованы выше и не оплачиваются повторно
            if (db.scenes().get(sc.id) != null) runSceneImage(job, sc.id)
        }
        db.episodes().get(job.episodeId)?.let { if (it.status == "SCRIPT" || it.status == "IDEA") db.episodes().update(it.copy(status = "STORYBOARD")) }
        return "Создано кадров: ${scenes.size}"
    }

    private suspend fun runSceneVideo(job: GenerationJob): String {
        val sc = db.scenes().get(job.sceneId!!) ?: error("Сцена удалена")
        val key = sc.keyframePath?.let { File(it) }?.takeIf { it.exists() } ?: error("Сначала создайте или загрузите ключевой кадр сцены")
        val ep = db.episodes().get(sc.episodeId)!!
        val series = db.series().get(ep.seriesId)!!
        val chars = PromptBuilder.sceneCharacters(sc, db.characters().bySeries(series.id))
        val prompt = "${sc.action}. Emotion: ${sc.emotion}. Camera: ${sc.camera}. Gentle cartoon motion, keep characters' design unchanged: " +
            chars.joinToString("; ") { "${it.name}: ${it.appearance}, ${it.outfit}" }
        val seconds = app.runway.clipSeconds(sc.durationSec)
        val out = File(app.repo.mediaDir("clips"), "scene_${sc.id}_${System.currentTimeMillis()}.mp4")
        withReporter(job.id) { report ->
            app.runway.imageToVideo(key, prompt, ep.aspect == "9:16", seconds, out) { m -> report(0.5f, m) }
        }
        app.repo.logCost("Runway (${app.settings.runwayModel})", "Видео сцены $seconds с", seconds * app.settings.runwayUsdPerSec, job.id, sc.title)
        db.scenes().update(sc.copy(clipPath = out.absolutePath, clipProvider = "Runway"))
        return "Клип $seconds с готов"
    }

    private suspend fun runRender(job: GenerationJob): String {
        val v = withReporter(job.id) { report -> EpisodeRenderer(app).render(job.episodeId!!, report, { isStopped }) }
        return "Видео готово: ${v.width}×${v.height}, ${"%.1f".format(v.durationSec)} с"
    }
}
