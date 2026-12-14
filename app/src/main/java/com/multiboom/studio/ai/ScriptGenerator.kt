package com.multiboom.studio.ai

import com.multiboom.studio.data.AnimationStyles
import com.multiboom.studio.data.CharacterEntity
import com.multiboom.studio.data.DialogueLine
import com.multiboom.studio.data.Episode
import com.multiboom.studio.data.LocationEntity
import com.multiboom.studio.data.Scene
import com.multiboom.studio.data.Series
import com.multiboom.studio.data.Transitions
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.max

data class ParsedScript(val title: String, val logline: String, val summary: String, val scenes: List<Pair<Scene, List<DialogueLine>>>)

/** Строит промпты, вызывает текстовый ИИ и разбирает ответ в сцены. */
class ScriptGenerator(private val llm: LlmClient) {

    var tokensUsed = 0; private set

    fun seriesBible(series: Series, chars: List<CharacterEntity>, locs: List<LocationEntity>): String = buildString {
        appendLine("СЕРИАЛ: ${series.title}")
        if (series.description.isNotBlank()) appendLine("Описание: ${series.description}")
        appendLine("Аудитория: ${series.audience}")
        appendLine("Стиль: ${AnimationStyles.byId(series.style).title}. ${series.styleNotes}")
        if (series.world.isNotBlank()) appendLine("Мир: ${series.world}")
        if (chars.isNotEmpty()) {
            appendLine("ПОСТОЯННЫЕ ПЕРСОНАЖИ (характер и манеру речи соблюдать строго):")
            chars.forEach { c ->
                appendLine("- ${c.name} (${c.ageRole}). Характер: ${c.personality}. Привычки: ${c.habits}. Речь: ${c.speechStyle}. Отношения: ${c.relationships}")
            }
        }
        if (locs.isNotEmpty()) {
            appendLine("ЛОКАЦИИ: " + locs.joinToString("; ") { "${it.name} — ${it.description}" })
        }
        if (series.storyMemory.isNotBlank()) {
            appendLine("ЧТО УЖЕ ПРОИСХОДИЛО В ПРЕДЫДУЩИХ СЕРИЯХ (не противоречь этому):")
            appendLine(series.storyMemory.lines().takeLast(25).joinToString("\n"))
        }
    }

    private val sceneSchema = """
Верни ТОЛЬКО JSON без пояснений:
{"title":"название серии","logline":"одна фраза","summary":"2-3 предложения: что произошло (для памяти сериала)",
 "scenes":[{"title":"кратко","action":"что происходит в кадре, визуально","location":"название локации",
  "characters":["Имя"],"emotion":"основная эмоция","camera":"общий план|средний план|крупный план|наезд|отъезд|панорама",
  "duration_sec":6,"transition":"CUT|FADE|SLIDE|ZOOM","sfx":"звук или пусто",
  "dialogue":[{"speaker":"Имя или Рассказчик","text":"реплика","emotion":"эмоция"}]}]}
"""

    suspend fun generateEpisode(
        series: Series, chars: List<CharacterEntity>, locs: List<LocationEntity>, episode: Episode, idea: String,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): ParsedScript {
        val bible = seriesBible(series, chars, locs)
        val duration = episode.targetDurationSec.coerceIn(30, 900)
        val lang = if (series.language == "en") "Пиши реплики на английском языке." else "Пиши реплики на русском языке."
        val system = SafetyFilter.SYSTEM_RULES + "\n" + lang

        if (duration <= 180) {
            onProgress(0.2f, "Пишу сценарий…")
            val user = """$bible
Напиши сценарий серии №${episode.number} (сезон ${episode.season}). Жанр: ${episode.genre}. Длительность: около $duration секунд.
Идея: ${idea.ifBlank { episode.logline.ifBlank { "придумай сам" } }}
Количество сцен: ${sceneCountFor(duration)}. Сумма duration_sec ≈ $duration. В каждой сцене 0–3 реплики.
$sceneSchema"""
            val r = llm.chat(system, user)
            tokensUsed += r.totalTokens
            return parseScript(extractJsonObject(r.text))
        }

        // Длинные серии: сначала план частей, затем каждая часть отдельным запросом.
        val parts = ceil(duration / 120.0).toInt()
        onProgress(0.05f, "Составляю план из $parts частей…")
        val outlineReq = """$bible
Составь план серии №${episode.number} (сезон ${episode.season}), жанр ${episode.genre}, длительность $duration секунд, из $parts частей.
Идея: ${idea.ifBlank { episode.logline.ifBlank { "придумай сам" } }}
Верни JSON: {"title":"...","logline":"...","summary":"2-3 предложения","parts":["что происходит в части 1", "..."]}"""
        val o = llm.chat(system, outlineReq)
        tokensUsed += o.totalTokens
        val outline = extractJsonObject(o.text)
        val partList = outline.optJSONArray("parts") ?: JSONArray()
        val all = mutableListOf<Pair<Scene, List<DialogueLine>>>()
        val perPart = duration / max(1, partList.length())
        for (i in 0 until partList.length()) {
            onProgress(0.1f + 0.85f * i / partList.length(), "Пишу часть ${i + 1} из ${partList.length()}…")
            val prev = all.takeLast(3).joinToString(" ") { it.first.action }
            val user = """$bible
Полный план серии: ${partList.toString()}
Сейчас напиши ТОЛЬКО часть ${i + 1}: ${partList.optString(i)}
Предыдущие события: ${prev.ifBlank { "это начало серии" }}
Длительность части ≈ $perPart секунд, сцен: ${sceneCountFor(perPart)}.
$sceneSchema"""
            val r = llm.chat(system, user)
            tokensUsed += r.totalTokens
            all += parseScript(extractJsonObject(r.text)).scenes
        }
        return ParsedScript(outline.optString("title", episode.title), outline.optString("logline"), outline.optString("summary"), all)
    }

    suspend fun regenerateScene(series: Series, chars: List<CharacterEntity>, locs: List<LocationEntity>, context: String, scene: Scene, wish: String): Pair<Scene, List<DialogueLine>> {
        val user = """${seriesBible(series, chars, locs)}
Контекст серии: $context
Перепиши одну сцену. Текущая версия: ${scene.action}
Пожелание автора: ${wish.ifBlank { "сделай интереснее и смешнее" }}
$sceneSchema (в массиве scenes ровно одна сцена)"""
        val r = llm.chat(SafetyFilter.SYSTEM_RULES, user)
        tokensUsed += r.totalTokens
        val s = parseScript(extractJsonObject(r.text)).scenes.firstOrNull() ?: throw ApiException("ИИ не вернул сцену")
        return s.first.copy(id = scene.id, episodeId = scene.episodeId, orderIndex = scene.orderIndex) to s.second
    }

    suspend fun suggestSeriesIdeas(wish: String): List<Triple<String, String, String>> {
        val r = llm.chat(SafetyFilter.SYSTEM_RULES, """Предложи 5 оригинальных идей детских мультсериалов. Пожелание: ${wish.ifBlank { "любые" }}.
Верни JSON {"ideas":[{"title":"название","description":"о чём сериал, 2 предложения","world":"мир и главные герои"}]}""")
        tokensUsed += r.totalTokens
        val arr = extractJsonObject(r.text).optJSONArray("ideas") ?: JSONArray()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map { Triple(it.optString("title"), it.optString("description"), it.optString("world")) }
    }

    suspend fun suggestTitles(description: String): List<String> {
        val r = llm.chat(SafetyFilter.SYSTEM_RULES, """Придумай 8 коротких оригинальных названий детского мультсериала. Описание: $description
Названия не должны совпадать с существующими известными мультфильмами. Верни JSON {"titles":["..."]}""")
        tokensUsed += r.totalTokens
        val arr = extractJsonObject(r.text).optJSONArray("titles") ?: JSONArray()
        return (0 until arr.length()).map { arr.getString(it) }
    }

    suspend fun planSeason(series: Series, chars: List<CharacterEntity>, locs: List<LocationEntity>, season: Int, count: Int): List<Pair<String, String>> {
        val r = llm.chat(SafetyFilter.SYSTEM_RULES, """${seriesBible(series, chars, locs)}
Спланируй сезон $season из $count серий с развитием героев. Верни JSON {"episodes":[{"title":"...","logline":"о чём серия"}]}""")
        tokensUsed += r.totalTokens
        val arr = extractJsonObject(r.text).optJSONArray("episodes") ?: JSONArray()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map { it.optString("title") to it.optString("logline") }
    }

    suspend fun characterFromText(text: String): JSONObject {
        val r = llm.chat(SafetyFilter.SYSTEM_RULES, """По описанию создай карточку оригинального персонажа детского мультфильма: $text
Верни JSON {"name":"","ageRole":"","appearance":"очень подробно: форма тела, пропорции, лицо, глаза, причёска","palette":"#RRGGBB,#RRGGBB,#RRGGBB",
"outfit":"","personality":"","habits":"","speechStyle":"","expressions":"","consistencyRules":"3-5 правил, которые нельзя нарушать при рисовании"}""")
        tokensUsed += r.totalTokens
        return extractJsonObject(r.text)
    }

    suspend fun youtubeMetadata(series: Series, episode: Episode, scriptText: String): JSONObject {
        val r = llm.chat(SafetyFilter.SYSTEM_RULES, """Подготовь метаданные YouTube для детского мультфильма.
Сериал: ${series.title}. ${series.description}
Серия ${episode.number}: ${episode.title}. ${episode.logline}
Кратко сценарий: ${scriptText.take(1500)}
Правила: без кликбейта и вводящих в заблуждение обещаний, без чужих брендов и персонажей в тегах.
Верни JSON {"title":"до 90 символов","description":"3-6 предложений + призыв посмотреть другие серии","tags":["до 12 тегов"]}""", temperature = 0.7)
        tokensUsed += r.totalTokens
        return extractJsonObject(r.text)
    }

    companion object {
        fun sceneCountFor(durationSec: Int) = (durationSec / 7).coerceIn(3, 30)

        fun estimateTokens(durationSec: Int) = 1800 + durationSec * 22

        fun parseScript(obj: JSONObject): ParsedScript {
            val arr = obj.optJSONArray("scenes") ?: JSONArray()
            val scenes = (0 until arr.length()).map { i ->
                val s = arr.getJSONObject(i)
                val chars = s.optJSONArray("characters")?.let { a -> (0 until a.length()).joinToString(", ") { a.optString(it) } }
                    ?: s.optString("characters")
                val transition = s.optString("transition", Transitions.FADE).uppercase().let { t ->
                    if (Transitions.all.any { it.first == t }) t else Transitions.FADE
                }
                val scene = Scene(
                    episodeId = 0, orderIndex = i,
                    title = s.optString("title"), action = s.optString("action"), locationName = s.optString("location"),
                    characters = chars, emotion = s.optString("emotion"), camera = s.optString("camera", "общий план"),
                    durationSec = s.optDouble("duration_sec", 6.0).toFloat().coerceIn(2f, 30f),
                    transition = transition, sfx = s.optString("sfx"),
                )
                val dl = s.optJSONArray("dialogue") ?: JSONArray()
                val lines = (0 until dl.length()).map { j ->
                    val d = dl.getJSONObject(j)
                    DialogueLine(sceneId = 0, orderIndex = j, speaker = d.optString("speaker", "Рассказчик"), text = d.optString("text"), emotion = d.optString("emotion"))
                }.filter { it.text.isNotBlank() }
                scene to lines
            }
            if (scenes.isEmpty()) throw ApiException("ИИ не вернул ни одной сцены")
            return ParsedScript(obj.optString("title"), obj.optString("logline"), obj.optString("summary"), scenes)
        }
    }
}
