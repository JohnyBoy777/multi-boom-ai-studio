package com.multiboom.studio.media

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Озвучка через системный синтезатор речи Android (бесплатно, офлайн, если голоса скачаны).
 * Каждому персонажу — свой голос, высота и темп. Голоса реальных людей не клонируются.
 */
class TtsEngine(context: Context) {
    private val ctx = context.applicationContext
    private var tts: TextToSpeech? = null
    private var initDeferred: CompletableDeferred<Boolean>? = null
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val mutex = Mutex()
    @Volatile private var ready = false

    private suspend fun engine(): TextToSpeech {
        if (ready) tts?.let { return it }
        val d = initDeferred ?: CompletableDeferred<Boolean>().also { def ->
            initDeferred = def
            withContext(Dispatchers.Main) {
                tts = TextToSpeech(ctx) { status -> def.complete(status == TextToSpeech.SUCCESS) }.apply {
                    setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) { utteranceId?.let { pending.remove(it)?.complete(true) } }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) { utteranceId?.let { pending.remove(it)?.complete(false) } }
                        override fun onError(utteranceId: String?, errorCode: Int) { utteranceId?.let { pending.remove(it)?.complete(false) } }
                    })
                }
            }
        }
        val ok = withTimeout(15_000) { d.await() }
        ready = ok
        if (!ok) {
            initDeferred = null
            throw IllegalStateException("Синтезатор речи недоступен. Установите «Синтезатор речи Google» в настройках Android.")
        }
        return tts!!
    }

    data class VoiceInfo(val name: String, val locale: Locale, val offline: Boolean) {
        val label: String get() = "${locale.displayLanguage} (${locale.country}) · ${name.substringAfterLast('-').take(18)}" + if (offline) "" else " · онлайн"
    }

    suspend fun voices(): List<VoiceInfo> = mutex.withLock {
        val e = engine()
        (e.voices ?: emptySet<Voice>())
            .filter { it.locale.language == "ru" || it.locale.language == "en" }
            .filter { !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareBy({ it.locale.language != "ru" }, { it.isNetworkConnectionRequired }, { it.name }))
            .map { VoiceInfo(it.name, it.locale, !it.isNetworkConnectionRequired) }
    }

    private fun applyVoice(e: TextToSpeech, voiceName: String, language: String, pitch: Float, rate: Float) {
        val v = e.voices?.firstOrNull { it.name == voiceName }
        if (v != null) e.voice = v else e.language = if (language == "en") Locale.US else Locale("ru", "RU")
        e.setPitch(pitch.coerceIn(0.3f, 2.5f))
        e.setSpeechRate(rate.coerceIn(0.4f, 2.0f))
    }

    /** Синтезирует реплику в WAV-файл. */
    suspend fun synthesize(text: String, voiceName: String, language: String, pitch: Float, rate: Float, out: File) = mutex.withLock {
        val e = engine()
        applyVoice(e, voiceName, language, pitch, rate)
        out.parentFile?.mkdirs()
        val id = UUID.randomUUID().toString()
        val d = CompletableDeferred<Boolean>()
        pending[id] = d
        val res = e.synthesizeToFile(text, Bundle(), out, id)
        if (res != TextToSpeech.SUCCESS) { pending.remove(id); throw IllegalStateException("Ошибка синтеза речи") }
        val ok = withTimeout(60_000) { d.await() }
        if (!ok || !out.exists() || out.length() < 100) throw IllegalStateException("Синтезатор не смог озвучить: «${text.take(40)}»")
    }

    /** Прослушивание реплики прямо в приложении. */
    suspend fun speak(text: String, voiceName: String, language: String, pitch: Float, rate: Float) = mutex.withLock {
        val e = engine()
        applyVoice(e, voiceName, language, pitch, rate)
        e.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
    }

    fun stop() { tts?.stop() }

    companion object {
        /** Эмоция меняет интонацию: множители высоты и темпа. */
        fun emotionTweak(emotion: String): Pair<Float, Float> {
            val e = emotion.lowercase()
            return when {
                listOf("радост", "весел", "восторг", "счаст", "happy", "joy", "excit").any { e.contains(it) } -> 1.12f to 1.08f
                listOf("удивл", "surpris").any { e.contains(it) } -> 1.18f to 1.0f
                listOf("груст", "печал", "sad").any { e.contains(it) } -> 0.9f to 0.85f
                listOf("испуг", "страх", "волн", "scared", "afraid").any { e.contains(it) } -> 1.1f to 1.15f
                listOf("серд", "злой", "злит", "angry").any { e.contains(it) } -> 0.95f to 1.05f
                listOf("спокой", "задум", "calm").any { e.contains(it) } -> 1.0f to 0.9f
                else -> 1f to 1f
            }
        }
    }
}
