package com.multiboom.studio.ai

import com.multiboom.studio.data.AppSettings
import com.multiboom.studio.data.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class ApiException(message: String) : Exception(message)

data class LlmResult(val text: String, val totalTokens: Int)

/**
 * Клиент для любого OpenAI-совместимого API чата (/chat/completions):
 * OpenAI, OpenRouter, DeepSeek, Groq, Google Gemini (OpenAI-совместимый endpoint), локальные серверы.
 */
class LlmClient(private val http: OkHttpClient, private val settings: AppSettings, private val secure: SecureStore) {

    val isConfigured: Boolean get() = secure.has(SecureStore.LLM_KEY)

    suspend fun chat(system: String, user: String, json: Boolean = true, temperature: Double = 0.9): LlmResult = withContext(Dispatchers.IO) {
        val key = secure.get(SecureStore.LLM_KEY) ?: throw ApiException("Не задан API-ключ текстового ИИ. Откройте «ИИ-сервисы».")
        try {
            request(key, system, user, json, temperature)
        } catch (e: ApiException) {
            // Не все совместимые API поддерживают response_format — повторяем без него.
            if (json && e.message.orEmpty().contains("response_format", ignoreCase = true)) request(key, system, user, false, temperature)
            else throw e
        }
    }

    private fun request(key: String, system: String, user: String, json: Boolean, temperature: Double): LlmResult {
        val body = JSONObject().apply {
            put("model", settings.llmModel)
            put("temperature", temperature)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", system))
                put(JSONObject().put("role", "user").put("content", user))
            })
            if (json) put("response_format", JSONObject().put("type", "json_object"))
        }
        val req = Request.Builder()
            .url(settings.llmBaseUrl + "/chat/completions")
            .header("Authorization", "Bearer $key")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException("Ошибка текстового ИИ ${resp.code}: ${raw.take(400)}")
            val obj = JSONObject(raw)
            val content = obj.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
            val tokens = obj.optJSONObject("usage")?.optInt("total_tokens") ?: 0
            if (content.isBlank()) throw ApiException("Текстовый ИИ вернул пустой ответ")
            return LlmResult(content, tokens)
        }
    }
}

/** Извлекает JSON-объект из ответа модели (убирает ```json-обёртки и лишний текст). */
fun extractJsonObject(text: String): JSONObject {
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start < 0 || end <= start) throw ApiException("Ответ ИИ не содержит JSON")
    return JSONObject(text.substring(start, end + 1))
}
