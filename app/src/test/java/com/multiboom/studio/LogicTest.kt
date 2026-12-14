package com.multiboom.studio

import com.multiboom.studio.ai.SafetyFilter
import com.multiboom.studio.ai.ScriptGenerator
import com.multiboom.studio.ai.extractJsonObject
import com.multiboom.studio.data.Transitions
import com.multiboom.studio.media.EpisodeRenderer
import com.multiboom.studio.media.RenderLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private val sample = """Вот сценарий:
```json
{"title":"Пуговка и радуга","logline":"Пуговка ищет радугу","summary":"Пуговка нашла радугу.",
 "scenes":[
  {"title":"Утро","action":"Пуговка просыпается","location":"Домик","characters":["Пуговка","Ёжик"],
   "emotion":"радость","camera":"общий план","duration_sec":6,"transition":"fade","sfx":"звон",
   "dialogue":[{"speaker":"Пуговка","text":"Доброе утро!","emotion":"радость"},{"speaker":"Ёжик","text":"","emotion":""}]},
  {"title":"Поиск","action":"Идут к холму","location":"Холм","characters":"Пуговка",
   "duration_sec":100,"transition":"WEIRD","dialogue":[]}
 ]}
```"""

    @Test fun parsesScriptFromWrappedJson() {
        val p = ScriptGenerator.parseScript(extractJsonObject(sample))
        assertEquals("Пуговка и радуга", p.title)
        assertEquals(2, p.scenes.size)
        val (s1, l1) = p.scenes[0]
        assertEquals("Пуговка, Ёжик", s1.characters)
        assertEquals(Transitions.FADE, s1.transition)
        assertEquals(1, l1.size) // пустая реплика отброшена
        val (s2, _) = p.scenes[1]
        assertEquals(30f, s2.durationSec) // ограничение длительности
        assertEquals(Transitions.FADE, s2.transition) // неизвестный переход
    }

    @Test fun safetyFlagsProtectedAndUnsafe() {
        assertTrue(SafetyFilter.check("Пришёл Пикачу и достал пистолет").protected.isNotEmpty())
        assertTrue(SafetyFilter.check("Пришёл Пикачу и достал пистолет").unsafe.isNotEmpty())
        assertFalse(SafetyFilter.check("Зайчик и Ёжик строят домик из листьев").hasWarnings)
    }

    @Test fun srtFormat() {
        val srt = EpisodeRenderer.buildSrt(listOf(RenderLine("Пуговка", "Привет!", 3.5f, 4.75f, null), RenderLine("Рассказчик", "Жила-была…", 61f, 62f, null)))
        assertTrue(srt.contains("00:00:03,500 --> 00:00:04,750"))
        assertTrue(srt.contains("Пуговка: Привет!"))
        assertTrue(srt.contains("00:01:01,000 --> 00:01:02,000\nЖила-была…"))
    }

    @Test fun sceneCount() {
        assertEquals(3, ScriptGenerator.sceneCountFor(20))
        assertEquals(30, ScriptGenerator.sceneCountFor(900))
    }
}
