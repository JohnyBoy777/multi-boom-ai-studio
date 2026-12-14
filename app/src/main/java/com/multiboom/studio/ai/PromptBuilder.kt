package com.multiboom.studio.ai

import com.multiboom.studio.data.AnimationStyles
import com.multiboom.studio.data.CharacterEntity
import com.multiboom.studio.data.LocationEntity
import com.multiboom.studio.data.Scene
import com.multiboom.studio.data.Series

/**
 * Собирает промпт ключевого кадра. Для стабильности внешности в КАЖДЫЙ запрос
 * подставляется полное описание героя + его неизменяемые правила + стиль сериала.
 */
object PromptBuilder {
    fun sceneCharacters(scene: Scene, all: List<CharacterEntity>): List<CharacterEntity> {
        val names = scene.characters.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return all.filter { c -> names.any { n -> n == c.name.lowercase() || n.contains(c.name.lowercase()) } }
    }

    fun keyframePrompt(series: Series, scene: Scene, chars: List<CharacterEntity>, location: LocationEntity?, vertical: Boolean): String = buildString {
        val style = AnimationStyles.byId(series.style)
        append("Children's animated series keyframe. Style: ${style.prompt}. ${series.styleNotes}. ")
        append(if (vertical) "Vertical 9:16 composition. " else "Wide 16:9 cinematic composition. ")
        append("Camera: ${scene.camera}. Scene: ${scene.action}. Mood/emotion: ${scene.emotion}. ")
        if (location != null) {
            append("Location \"${location.name}\": ${location.description}. Colors: ${location.palette}. ")
        } else if (scene.locationName.isNotBlank()) {
            append("Location: ${scene.locationName}. ")
        }
        if (chars.isNotEmpty()) {
            append("Characters (must look EXACTLY like their fixed design, same face, proportions, outfit and colors every time): ")
            chars.forEach { c ->
                append("[${c.name}: ${c.appearance}; outfit: ${c.outfit}; color palette ${c.palette}; rules: ${c.consistencyRules}] ")
            }
        }
        append("Friendly, safe for young children, original design, no text, no logos, no watermarks.")
    }
}
