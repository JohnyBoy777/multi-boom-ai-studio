package com.multiboom.studio.data

import android.content.Context
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Единая точка доступа к данным для ViewModel'ей и фоновых задач. */
class Repository(private val context: Context, val db: AppDatabase) {

    val filesRoot: File get() = context.filesDir
    fun mediaDir(sub: String): File = File(context.filesDir, sub).apply { mkdirs() }

    // ---------- Сериалы ----------
    suspend fun createSeries(s: Series): Long = db.series().insert(s)
    suspend fun updateSeries(s: Series) = db.series().update(s.copy(updatedAt = System.currentTimeMillis()))
    suspend fun deleteSeries(s: Series) = db.series().delete(s)

    suspend fun appendStoryMemory(seriesId: Long, line: String) {
        val s = db.series().get(seriesId) ?: return
        val memory = (s.storyMemory.lines().filter { it.isNotBlank() } + line.trim()).takeLast(60).joinToString("\n")
        db.series().update(s.copy(storyMemory = memory, updatedAt = System.currentTimeMillis()))
    }

    // ---------- Серии и сцены ----------
    suspend fun createEpisode(seriesId: Long, title: String, season: Int = 1, genre: String = Genres.all.first(), durationSec: Int = 60, logline: String = ""): Long {
        val n = db.episodes().maxNumber(seriesId, season) + 1
        return db.episodes().insert(Episode(seriesId = seriesId, season = season, number = n, title = title, genre = genre, targetDurationSec = durationSec, logline = logline))
    }

    /** Полностью заменяет сценарий серии новыми сценами и репликами. */
    suspend fun replaceScript(episodeId: Long, scenes: List<Pair<Scene, List<DialogueLine>>>) {
        db.withTransaction {
            db.scenes().deleteByEpisode(episodeId)
            scenes.forEachIndexed { i, (scene, lines) ->
                val sid = db.scenes().insert(scene.copy(id = 0, episodeId = episodeId, orderIndex = i))
                db.dialogue().insertAll(lines.mapIndexed { j, l -> l.copy(id = 0, sceneId = sid, orderIndex = j) })
            }
        }
    }

    suspend fun addScene(episodeId: Long): Long {
        val count = db.scenes().byEpisode(episodeId).size
        return db.scenes().insert(Scene(episodeId = episodeId, orderIndex = count, title = "Новая сцена"))
    }

    suspend fun moveScene(episodeId: Long, sceneId: Long, delta: Int) {
        val list = db.scenes().byEpisode(episodeId).toMutableList()
        val i = list.indexOfFirst { it.id == sceneId }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        val tmp = list[i]; list[i] = list[j]; list[j] = tmp
        db.scenes().updateAll(list.mapIndexed { idx, s -> s.copy(orderIndex = idx) })
    }

    suspend fun deleteScene(scene: Scene) {
        db.scenes().delete(scene)
        val rest = db.scenes().byEpisode(scene.episodeId)
        db.scenes().updateAll(rest.mapIndexed { idx, s -> s.copy(orderIndex = idx) })
    }

    // ---------- Задания и расходы ----------
    suspend fun logCost(provider: String, operation: String, usd: Double, jobId: Long? = null, note: String = "") {
        db.costs().insert(CostEntry(provider = provider, operation = operation, estimatedUsd = usd, jobId = jobId, note = note))
    }

    // ---------- Экспорт / импорт проекта ----------
    suspend fun exportSeriesJson(seriesId: Long): String {
        val s = db.series().get(seriesId) ?: error("Сериал не найден")
        val root = JSONObject()
        root.put("format", "multiboom-project")
        root.put("version", 1)
        root.put("series", JSONObject().apply {
            put("title", s.title); put("description", s.description); put("audience", s.audience)
            put("style", s.style); put("styleNotes", s.styleNotes); put("world", s.world)
            put("storyMemory", s.storyMemory); put("language", s.language)
        })
        root.put("characters", JSONArray().apply {
            db.characters().bySeries(seriesId).forEach { c ->
                put(JSONObject().apply {
                    put("name", c.name); put("ageRole", c.ageRole); put("appearance", c.appearance)
                    put("palette", c.palette); put("outfit", c.outfit); put("personality", c.personality)
                    put("habits", c.habits); put("speechStyle", c.speechStyle); put("relationships", c.relationships)
                    put("expressions", c.expressions); put("consistencyRules", c.consistencyRules)
                    put("voiceName", c.voiceName); put("voicePitch", c.voicePitch.toDouble()); put("voiceRate", c.voiceRate.toDouble())
                })
            }
        })
        root.put("locations", JSONArray().apply {
            db.locations().bySeries(seriesId).forEach { l ->
                put(JSONObject().apply { put("name", l.name); put("description", l.description); put("palette", l.palette) })
            }
        })
        root.put("episodes", JSONArray().apply {
            db.episodes().bySeries(seriesId).forEach { e ->
                put(JSONObject().apply {
                    put("season", e.season); put("number", e.number); put("title", e.title); put("logline", e.logline)
                    put("genre", e.genre); put("targetDurationSec", e.targetDurationSec); put("status", e.status)
                    put("summary", e.summary); put("musicMood", e.musicMood); put("aspect", e.aspect)
                    put("ytTitle", e.ytTitle); put("ytDescription", e.ytDescription); put("ytTags", e.ytTags)
                    put("madeForKids", e.madeForKids)
                    e.releaseDate?.let { put("releaseDate", it) }
                    put("scenes", JSONArray().apply {
                        db.scenes().byEpisode(e.id).forEach { sc ->
                            put(JSONObject().apply {
                                put("title", sc.title); put("action", sc.action); put("location", sc.locationName)
                                put("characters", sc.characters); put("emotion", sc.emotion); put("camera", sc.camera)
                                put("durationSec", sc.durationSec.toDouble()); put("transition", sc.transition); put("sfx", sc.sfx)
                                put("dialogue", JSONArray().apply {
                                    db.dialogue().byScene(sc.id).forEach { d ->
                                        put(JSONObject().apply { put("speaker", d.speaker); put("text", d.text); put("emotion", d.emotion) })
                                    }
                                })
                            })
                        }
                    })
                })
            }
        })
        return root.toString(2)
    }

    suspend fun importSeriesJson(json: String): Long {
        val root = JSONObject(json)
        require(root.optString("format") == "multiboom-project") { "Это не файл проекта MULTI BOOM" }
        val s = root.getJSONObject("series")
        return db.withTransaction {
            val sid = db.series().insert(
                Series(
                    title = s.optString("title", "Импорт") + " (импорт)",
                    description = s.optString("description"), audience = s.optString("audience", "3–6 лет"),
                    style = s.optString("style", AnimationStyles.all.first().id), styleNotes = s.optString("styleNotes"),
                    world = s.optString("world"), storyMemory = s.optString("storyMemory"), language = s.optString("language", "ru"),
                )
            )
            val chars = root.optJSONArray("characters") ?: JSONArray()
            for (i in 0 until chars.length()) {
                val c = chars.getJSONObject(i)
                db.characters().insert(
                    CharacterEntity(
                        seriesId = sid, name = c.optString("name"), ageRole = c.optString("ageRole"),
                        appearance = c.optString("appearance"), palette = c.optString("palette", "#FF4FA3"),
                        outfit = c.optString("outfit"), personality = c.optString("personality"), habits = c.optString("habits"),
                        speechStyle = c.optString("speechStyle"), relationships = c.optString("relationships"),
                        expressions = c.optString("expressions"), consistencyRules = c.optString("consistencyRules"),
                        voiceName = c.optString("voiceName"), voicePitch = c.optDouble("voicePitch", 1.0).toFloat(),
                        voiceRate = c.optDouble("voiceRate", 1.0).toFloat(),
                    )
                )
            }
            val locs = root.optJSONArray("locations") ?: JSONArray()
            for (i in 0 until locs.length()) {
                val l = locs.getJSONObject(i)
                db.locations().insert(LocationEntity(seriesId = sid, name = l.optString("name"), description = l.optString("description"), palette = l.optString("palette", "#2B1B4F,#5B3FA0")))
            }
            val eps = root.optJSONArray("episodes") ?: JSONArray()
            for (i in 0 until eps.length()) {
                val e = eps.getJSONObject(i)
                val eid = db.episodes().insert(
                    Episode(
                        seriesId = sid, season = e.optInt("season", 1), number = e.optInt("number", i + 1),
                        title = e.optString("title"), logline = e.optString("logline"), genre = e.optString("genre", Genres.all.first()),
                        targetDurationSec = e.optInt("targetDurationSec", 60), status = e.optString("status", "IDEA").let { if (it == "RENDERED") "STORYBOARD" else it },
                        summary = e.optString("summary"), musicMood = e.optString("musicMood", "весёлая"), aspect = e.optString("aspect", "16:9"),
                        ytTitle = e.optString("ytTitle"), ytDescription = e.optString("ytDescription"), ytTags = e.optString("ytTags"),
                        madeForKids = e.optBoolean("madeForKids", true),
                        releaseDate = if (e.has("releaseDate")) e.getLong("releaseDate") else null,
                    )
                )
                val scenes = e.optJSONArray("scenes") ?: JSONArray()
                for (k in 0 until scenes.length()) {
                    val sc = scenes.getJSONObject(k)
                    val scId = db.scenes().insert(
                        Scene(
                            episodeId = eid, orderIndex = k, title = sc.optString("title"), action = sc.optString("action"),
                            locationName = sc.optString("location"), characters = sc.optString("characters"),
                            emotion = sc.optString("emotion"), camera = sc.optString("camera", "общий план"),
                            durationSec = sc.optDouble("durationSec", 5.0).toFloat(), transition = sc.optString("transition", Transitions.FADE),
                            sfx = sc.optString("sfx"),
                        )
                    )
                    val dl = sc.optJSONArray("dialogue") ?: JSONArray()
                    for (m in 0 until dl.length()) {
                        val d = dl.getJSONObject(m)
                        db.dialogue().insert(DialogueLine(sceneId = scId, orderIndex = m, speaker = d.optString("speaker"), text = d.optString("text"), emotion = d.optString("emotion")))
                    }
                }
            }
            sid
        }
    }
}
