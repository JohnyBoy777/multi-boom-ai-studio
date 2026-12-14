package com.multiboom.studio.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.multiboom.studio.data.AppSettings
import com.multiboom.studio.data.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Генерация ключевых кадров через OpenAI-совместимый Images API (документированный /images/generations и /images/edits).
 * Если у героев есть референсы и модель gpt-image-1 — используется /images/edits с референсами для стабильности внешности.
 */
class OpenAiImageClient(private val http: OkHttpClient, private val settings: AppSettings, private val secure: SecureStore) {
    val isConfigured get() = secure.has(SecureStore.IMAGE_KEY)

    suspend fun generate(prompt: String, vertical: Boolean, references: List<File>, out: File) = withContext(Dispatchers.IO) {
        val key = secure.get(SecureStore.IMAGE_KEY) ?: throw ApiException("Не задан API-ключ генерации изображений")
        val model = settings.imageModel
        val size = when {
            model.startsWith("dall-e-3") -> if (vertical) "1024x1792" else "1792x1024"
            model.startsWith("dall-e") -> "1024x1024"
            else -> if (vertical) "1024x1536" else "1536x1024"
        }
        val refs = references.filter { it.exists() }.take(4)
        val raw = if (refs.isNotEmpty() && model.startsWith("gpt-image")) {
            try { edits(key, model, prompt, size, refs) } catch (e: ApiException) { generations(key, model, prompt, size) }
        } else generations(key, model, prompt, size)

        val data = JSONObject(raw).getJSONArray("data").getJSONObject(0)
        val bytes = when {
            data.has("b64_json") -> Base64.decode(data.getString("b64_json"), Base64.DEFAULT)
            data.has("url") -> http.newCall(Request.Builder().url(data.getString("url")).build()).execute().use {
                if (!it.isSuccessful) throw ApiException("Не удалось скачать изображение: ${it.code}")
                it.body!!.bytes()
            }
            else -> throw ApiException("Ответ без изображения")
        }
        out.parentFile?.mkdirs()
        out.writeBytes(bytes)
        BitmapFactory.decodeFile(out.absolutePath) ?: throw ApiException("Получен повреждённый файл изображения")
        Unit
    }

    private fun generations(key: String, model: String, prompt: String, size: String): String {
        val body = JSONObject().apply {
            put("model", model); put("prompt", prompt); put("size", size); put("n", 1)
            if (model.startsWith("dall-e")) put("response_format", "b64_json")
        }
        return call(key, Request.Builder().url(settings.imageBaseUrl + "/images/generations")
            .post(body.toString().toRequestBody("application/json".toMediaType())))
    }

    private fun edits(key: String, model: String, prompt: String, size: String, refs: List<File>): String {
        val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("prompt", "Use the attached images as the exact character design references. $prompt")
            .addFormDataPart("size", size)
        refs.forEach { f ->
            val type = if (f.name.endsWith(".png", true)) "image/png" else "image/jpeg"
            mb.addFormDataPart("image[]", f.name, f.asRequestBody(type.toMediaType()))
        }
        return call(key, Request.Builder().url(settings.imageBaseUrl + "/images/edits").post(mb.build()))
    }

    private fun call(key: String, b: Request.Builder): String =
        http.newCall(b.header("Authorization", "Bearer $key").build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException("Ошибка генерации изображения ${resp.code}: ${raw.take(400)}")
            raw
        }
}

/**
 * Runway API (документирован на docs.dev.runwayml.com): image_to_video.
 * Превращает ключевой кадр сцены в короткий видеоклип (5 или 10 секунд). Синхронизации губ нет.
 */
class RunwayClient(private val http: OkHttpClient, private val settings: AppSettings, private val secure: SecureStore) {
    val isConfigured get() = secure.has(SecureStore.RUNWAY_KEY)
    private val base = "https://api.dev.runwayml.com/v1"

    fun clipSeconds(sceneSec: Float) = if (sceneSec > 7.5f) 10 else 5
    fun estimateUsd(sceneSec: Float) = clipSeconds(sceneSec) * settings.runwayUsdPerSec

    suspend fun imageToVideo(keyframe: File, prompt: String, vertical: Boolean, seconds: Int, out: File, onStatus: (String) -> Unit) = withContext(Dispatchers.IO) {
        val key = secure.get(SecureStore.RUNWAY_KEY) ?: throw ApiException("Не задан API-ключ Runway")
        val bmp = BitmapFactory.decodeFile(keyframe.absolutePath) ?: throw ApiException("Нет ключевого кадра")
        val scaled = scaleToMax(bmp, 1280)
        val bos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 88, bos)
        val dataUri = "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)

        val body = JSONObject().apply {
            put("model", settings.runwayModel)
            put("promptImage", dataUri)
            put("promptText", prompt.take(990))
            put("ratio", if (vertical) "720:1280" else "1280:720")
            put("duration", seconds)
        }
        val createRaw = call(key, Request.Builder().url("$base/image_to_video").post(body.toString().toRequestBody("application/json".toMediaType())))
        val taskId = JSONObject(createRaw).getString("id")
        onStatus("Задача Runway создана, ожидаю результат…")
        var url: String? = null
        val deadline = System.currentTimeMillis() + 15 * 60_000
        while (url == null) {
            if (System.currentTimeMillis() > deadline) throw ApiException("Runway не ответил за 15 минут")
            delay(6000)
            val t = JSONObject(call(key, Request.Builder().url("$base/tasks/$taskId").get()))
            when (val st = t.optString("status")) {
                "SUCCEEDED" -> url = t.getJSONArray("output").getString(0)
                "FAILED", "CANCELLED" -> throw ApiException("Runway: задача завершилась со статусом $st. ${t.optString("failure")}")
                else -> onStatus("Runway: $st ${(t.optDouble("progress", 0.0) * 100).toInt()}%")
            }
        }
        http.newCall(Request.Builder().url(url!!).build()).execute().use {
            if (!it.isSuccessful) throw ApiException("Не удалось скачать клип: ${it.code}")
            out.parentFile?.mkdirs()
            out.outputStream().use { o -> it.body!!.byteStream().copyTo(o) }
        }
        Unit
    }

    private fun call(key: String, b: Request.Builder): String =
        http.newCall(b.header("Authorization", "Bearer $key").header("X-Runway-Version", "2024-11-06").build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException("Ошибка Runway ${resp.code}: ${raw.take(400)}")
            raw
        }

    private fun scaleToMax(b: Bitmap, max: Int): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= max) return b
        val k = max.toFloat() / m
        return Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true)
    }
}
