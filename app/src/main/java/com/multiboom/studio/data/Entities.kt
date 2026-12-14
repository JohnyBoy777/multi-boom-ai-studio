package com.multiboom.studio.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "series")
data class Series(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val description: String = "",
    val audience: String = "3–6 лет",
    val style: String = AnimationStyles.all.first().id,
    val styleNotes: String = "",
    val world: String = "",
    val coverPath: String? = null,
    /** Накопленная «библия» сюжета: краткие итоги серий, которые подаются ИИ как память. */
    val storyMemory: String = "",
    val language: String = "ru",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "characters",
    foreignKeys = [ForeignKey(entity = Series::class, parentColumns = ["id"], childColumns = ["seriesId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("seriesId")]
)
data class CharacterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val seriesId: Long,
    val name: String,
    val ageRole: String = "",
    val appearance: String = "",
    /** Цвета палитры в формате #RRGGBB через запятую. Первый — основной. */
    val palette: String = "#FF4FA3,#FFD23F",
    val outfit: String = "",
    val personality: String = "",
    val habits: String = "",
    val speechStyle: String = "",
    val relationships: String = "",
    val expressions: String = "радость, удивление, грусть, смех",
    /** Жёсткие правила, которые добавляются в каждый запрос генерации изображения. */
    val consistencyRules: String = "",
    /** Пути к референсам внутри хранилища приложения, по одному на строку. */
    val references: String = "",
    val voiceName: String = "",
    val voicePitch: Float = 1.0f,
    val voiceRate: Float = 1.0f,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "locations",
    foreignKeys = [ForeignKey(entity = Series::class, parentColumns = ["id"], childColumns = ["seriesId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("seriesId")]
)
data class LocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val seriesId: Long,
    val name: String,
    val description: String = "",
    val palette: String = "#2B1B4F,#5B3FA0",
    val imagePath: String? = null,
)

@Entity(
    tableName = "episodes",
    foreignKeys = [ForeignKey(entity = Series::class, parentColumns = ["id"], childColumns = ["seriesId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("seriesId")]
)
data class Episode(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val seriesId: Long,
    val season: Int = 1,
    val number: Int = 1,
    val title: String,
    val logline: String = "",
    val genre: String = Genres.all.first(),
    val targetDurationSec: Int = 60,
    /** IDEA, SCRIPT, STORYBOARD, RENDERED */
    val status: String = "IDEA",
    val summary: String = "",
    val releaseDate: Long? = null,
    val musicMood: String = "весёлая",
    val musicVolume: Float = 0.25f,
    val voiceVolume: Float = 1.0f,
    val aspect: String = "16:9",
    val titleCard: Boolean = true,
    val subtitles: Boolean = true,
    val ytTitle: String = "",
    val ytDescription: String = "",
    val ytTags: String = "",
    val madeForKids: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "scenes",
    foreignKeys = [ForeignKey(entity = Episode::class, parentColumns = ["id"], childColumns = ["episodeId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("episodeId")]
)
data class Scene(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val episodeId: Long,
    val orderIndex: Int,
    val title: String = "",
    val action: String = "",
    val locationName: String = "",
    /** Имена персонажей в кадре через запятую. */
    val characters: String = "",
    val emotion: String = "",
    val camera: String = "общий план",
    val durationSec: Float = 5f,
    val transition: String = Transitions.FADE,
    val sfx: String = "",
    val keyframePath: String? = null,
    /** AI — сгенерировано внешним ИИ; LOCAL — схематичный кадр приложения; USER — картинка пользователя. */
    val keyframeSource: String? = null,
    val clipPath: String? = null,
    val clipProvider: String? = null,
    val trimStartSec: Float = 0f,
)

@Entity(
    tableName = "dialogue",
    foreignKeys = [ForeignKey(entity = Scene::class, parentColumns = ["id"], childColumns = ["sceneId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sceneId")]
)
data class DialogueLine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sceneId: Long,
    val orderIndex: Int,
    /** Имя персонажа или «Рассказчик». */
    val speaker: String,
    val text: String,
    val emotion: String = "",
    val audioPath: String? = null,
)

@Entity(tableName = "jobs")
data class GenerationJob(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** SCRIPT, STORYBOARD, SCENE_IMAGE, SCENE_VIDEO, VOICE, RENDER */
    val type: String,
    val seriesId: Long? = null,
    val episodeId: Long? = null,
    val sceneId: Long? = null,
    /** QUEUED, RUNNING, DONE, FAILED, CANCELLED */
    val status: String = "QUEUED",
    val progress: Float = 0f,
    val message: String = "",
    val error: String? = null,
    val params: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "costs")
data class CostEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val provider: String,
    val operation: String,
    val estimatedUsd: Double,
    val jobId: Long? = null,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "videos")
data class VideoExport(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val seriesId: Long,
    val episodeId: Long,
    val title: String,
    val path: String,
    val aspect: String,
    val width: Int,
    val height: Int,
    val durationSec: Float,
    val sizeBytes: Long,
    /** true, если в ролике есть клипы, сгенерированные внешним видео-ИИ. */
    val containsAiVideo: Boolean = false,
    val subtitlesPath: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

object Transitions {
    const val CUT = "CUT"
    const val FADE = "FADE"
    const val SLIDE = "SLIDE"
    const val ZOOM = "ZOOM"
    val all = listOf(CUT to "Склейка", FADE to "Затемнение", SLIDE to "Сдвиг", ZOOM to "Наезд")
    fun label(id: String) = all.firstOrNull { it.first == id }?.second ?: id
}

object Genres {
    val all = listOf("Развлекательная", "Обучающая", "Приключение", "Комедия", "Музыкальная", "Добрый урок")
}

data class AnimationStyle(val id: String, val title: String, val prompt: String)

object AnimationStyles {
    val all = listOf(
        AnimationStyle("soft3d", "Мягкое 3D", "soft 3D cartoon render, rounded shapes, warm studio lighting, vibrant but gentle colors"),
        AnimationStyle("flat2d", "Плоская 2D-графика", "flat 2D vector cartoon, clean bold outlines, simple shapes, bright palette"),
        AnimationStyle("watercolor", "Акварель", "children's book watercolor illustration, soft textures, pastel colors"),
        AnimationStyle("clay", "Пластилин", "claymation style, handmade plasticine look, soft shadows"),
        AnimationStyle("paper", "Бумажная аппликация", "paper cut-out collage style, layered colored paper, craft texture"),
        AnimationStyle("pixel", "Пиксель-арт", "cute pixel art, 16-bit style, bright colors"),
    )
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all.first()
}
