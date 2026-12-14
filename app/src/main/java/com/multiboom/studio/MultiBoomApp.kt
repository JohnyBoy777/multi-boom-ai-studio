package com.multiboom.studio

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.multiboom.studio.ai.LlmClient
import com.multiboom.studio.ai.OpenAiImageClient
import com.multiboom.studio.ai.RunwayClient
import com.multiboom.studio.data.AppDatabase
import com.multiboom.studio.data.AppSettings
import com.multiboom.studio.data.Repository
import com.multiboom.studio.data.SecureStore
import com.multiboom.studio.media.TtsEngine
import com.multiboom.studio.work.JobScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Простой DI-контейнер приложения. */
class MultiBoomApp : Application() {
    lateinit var db: AppDatabase; private set
    lateinit var repo: Repository; private set
    lateinit var secure: SecureStore; private set
    lateinit var settings: AppSettings; private set
    lateinit var http: OkHttpClient; private set
    lateinit var llm: LlmClient; private set
    lateinit var images: OpenAiImageClient; private set
    lateinit var runway: RunwayClient; private set
    lateinit var tts: TtsEngine; private set
    lateinit var jobs: JobScheduler; private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        instance = this
        db = AppDatabase.create(this)
        repo = Repository(this, db)
        secure = SecureStore(this)
        settings = AppSettings(this)
        http = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(240, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build()
        llm = LlmClient(http, settings, secure)
        images = OpenAiImageClient(http, settings, secure)
        runway = RunwayClient(http, settings, secure)
        tts = TtsEngine(this)
        jobs = JobScheduler(this, db)

        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL_JOBS, "Генерация и сборка", NotificationManager.IMPORTANCE_LOW)
        )
        // Восстановление очереди после перезапуска приложения.
        appScope.launch { jobs.resumePending() }
    }

    companion object {
        const val CHANNEL_JOBS = "jobs"
        lateinit var instance: MultiBoomApp; private set
    }
}
