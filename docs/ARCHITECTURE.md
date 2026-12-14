# Архитектура

Kotlin · Jetpack Compose (Material 3) · MVVM · Room · WorkManager · OkHttp · MediaCodec/MediaMuxer.

```
app/src/main/java/com/multiboom/studio/
├── MultiBoomApp.kt        DI-контейнер: БД, репозиторий, клиенты ИИ, TTS, очередь
├── MainActivity.kt
├── data/                  Room: Series, CharacterEntity, LocationEntity, Episode, Scene,
│                          DialogueLine, GenerationJob, CostEntry, VideoExport;
│                          Repository (сценарии, память сюжета, экспорт/импорт JSON);
│                          SecureStore (зашифрованные ключи), AppSettings
├── ai/                    LlmClient (OpenAI-совместимый chat), ScriptGenerator (промпты,
│                          разбиение длинных серий на части, разбор JSON), PromptBuilder
│                          (стабильность героев), OpenAiImageClient, RunwayClient, SafetyFilter
├── media/                 TtsEngine, Wav/Mixer, MusicSynth, Sfx, FrameRenderer
│                          (клипы, кадры с камерой, процедурная анимация, переходы, титры,
│                          субтитры), Mp4Encoder (H.264+AAC), EpisodeRenderer (таймлайн)
├── work/                  JobScheduler + JobWorker: SCRIPT, STORYBOARD, SCENE_IMAGE,
│                          SCENE_VIDEO, RENDER
└── ui/                    StudioViewModel, StudioApp (☰-меню, навигация), screens/*
```

## Поток данных

UI (Compose) → `StudioViewModel` → Room DAO (Flow) / `JobScheduler`.
Тяжёлые операции идут через `GenerationJob` в Room и `JobWorker` (WorkManager, foreground-сервис dataSync). При перезапуске `MultiBoomApp` переставляет в очередь незавершённые задания; раскадровка пропускает уже готовые кадры, поэтому оплаченные кадры не генерируются повторно.

## Сборка серии

1. Каждая реплика озвучивается TTS в WAV (кеш по хешу текста и голоса), обрезается тишина, считается огибающая громкости.
2. Таймлайн: титры → сцены (длительность = max(заданная, реплики + паузы)) → финал.
3. Аудио 32 кГц моно: музыка (синтез) с приглушением под репликами + голоса + эффекты → мягкий лимитер → AAC.
4. Кадры: для сцены берётся ИИ-клип (MediaMetadataRetriever), иначе ключевой кадр с движением камеры, иначе процедурная анимация; переходы; субтитры. RGB → YUV420 → H.264.
5. MediaMuxer → MP4, рядом .srt; запись `VideoExport`.

## Расширение

Новый генератор изображений/видео — класс по образцу `OpenAiImageClient`/`RunwayClient`, ключ в `SecureStore`, ветка в `JobWorker`. Загрузка на YouTube — отдельный `JobTypes.UPLOAD` с OAuth (метаданные уже хранятся в `Episode`).
