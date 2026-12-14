package com.multiboom.studio.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Хранилище API-ключей. Значения шифруются AES-256 ключом из Android Keystore
 * (EncryptedSharedPreferences). Ключи никогда не попадают в код, Git или обычные настройки.
 */
class SecureStore(context: Context) {
    private val prefs: SharedPreferences = run {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context,
            "secure_keys",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun get(key: String): String? = prefs.getString(key, null)?.takeIf { it.isNotBlank() }
    fun put(key: String, value: String?) {
        prefs.edit().apply { if (value.isNullOrBlank()) remove(key) else putString(key, value.trim()) }.apply()
    }
    fun has(key: String) = get(key) != null

    companion object {
        const val LLM_KEY = "llm_api_key"
        const val IMAGE_KEY = "image_api_key"
        const val RUNWAY_KEY = "runway_api_key"
    }
}

/** Обычные (несекретные) настройки. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var darkTheme: Boolean
        get() = prefs.getBoolean("dark", true)
        set(v) = prefs.edit().putBoolean("dark", v).apply()

    var llmBaseUrl: String
        get() = prefs.getString("llm_base", "https://api.openai.com/v1")!!
        set(v) = prefs.edit().putString("llm_base", v.trim().trimEnd('/')).apply()
    var llmModel: String
        get() = prefs.getString("llm_model", "gpt-4o-mini")!!
        set(v) = prefs.edit().putString("llm_model", v.trim()).apply()
    /** Цена за 1000 токенов (ввод+вывод, усреднённо) для ориентировочного учёта. */
    var llmUsdPer1k: Double
        get() = prefs.getFloat("llm_price", 0.0006f).toDouble()
        set(v) = prefs.edit().putFloat("llm_price", v.toFloat()).apply()

    var imageBaseUrl: String
        get() = prefs.getString("img_base", "https://api.openai.com/v1")!!
        set(v) = prefs.edit().putString("img_base", v.trim().trimEnd('/')).apply()
    var imageModel: String
        get() = prefs.getString("img_model", "gpt-image-1")!!
        set(v) = prefs.edit().putString("img_model", v.trim()).apply()
    var imageUsdEach: Double
        get() = prefs.getFloat("img_price", 0.04f).toDouble()
        set(v) = prefs.edit().putFloat("img_price", v.toFloat()).apply()
    var useAiImages: Boolean
        get() = prefs.getBoolean("use_ai_img", false)
        set(v) = prefs.edit().putBoolean("use_ai_img", v).apply()

    var runwayModel: String
        get() = prefs.getString("runway_model", "gen4_turbo")!!
        set(v) = prefs.edit().putString("runway_model", v.trim()).apply()
    var runwayUsdPerSec: Double
        get() = prefs.getFloat("runway_price", 0.05f).toDouble()
        set(v) = prefs.edit().putFloat("runway_price", v.toFloat()).apply()

    /** 24 или 30 кадров/с */
    var fps: Int
        get() = prefs.getInt("fps", 24)
        set(v) = prefs.edit().putInt("fps", v).apply()
    /** Битрейт видео, Мбит/с */
    var videoMbps: Int
        get() = prefs.getInt("mbps", 6)
        set(v) = prefs.edit().putInt("mbps", v).apply()
    /** 1080 или 720 (по короткой стороне) */
    var resolution: Int
        get() = prefs.getInt("res", 1080)
        set(v) = prefs.edit().putInt("res", v).apply()
}
