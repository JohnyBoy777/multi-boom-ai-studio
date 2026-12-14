package com.multiboom.studio.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.multiboom.studio.data.Genres
import com.multiboom.studio.data.SecureStore
import com.multiboom.studio.data.Series
import com.multiboom.studio.data.VideoExport
import com.multiboom.studio.ui.LocalNav
import com.multiboom.studio.ui.ScreenScaffold
import com.multiboom.studio.ui.StudioViewModel
import com.multiboom.studio.ui.components.*
import com.multiboom.studio.ui.theme.*

// ---------------- Готовые видео ----------------
@Composable
fun VideosScreen(vm: StudioViewModel) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val videos by vm.videos.collectAsState(initial = emptyList())
    var play by remember { mutableStateOf<String?>(null) }
    var del by remember { mutableStateOf<VideoExport?>(null) }
    ScreenScaffold("Готовые видео", vm, root = true) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (videos.isEmpty()) item { EmptyState("Хранилище пусто", "Соберите серию на вкладке «Видео» внутри серии.") }
            items(videos, key = { it.id }) { v ->
                VideoCard(v, { play = v.path }, { shareFile(ctx, v.path, "video/mp4") }, { vm.saveToGallery(v) }, { nav.go("youtube/${v.id}") }, { del = v })
            }
        }
    }
    play?.let { VideoPlayerDialog(it) { play = null } }
    del?.let { v -> ConfirmDelete("видео", { vm.deleteVideo(v) }) { del = null } }
}

// ---------------- Шаблоны ----------------
private data class Template(val title: String, val genre: String, val duration: Int, val idea: String)

private val templates = listOf(
    Template("Мини-история для Shorts", "Комедия", 45, "Короткая смешная ситуация с неожиданной развязкой за одну минуту."),
    Template("Учим цвета", "Обучающая", 120, "Герои находят предметы разных цветов и называют их, зритель повторяет."),
    Template("Учим счёт до 10", "Обучающая", 150, "Герои считают предметы во время игры, каждый раз число растёт."),
    Template("Большое приключение", "Приключение", 420, "Герои отправляются в путешествие за потерянной вещью и помогают новым друзьям."),
    Template("Добрый урок: делиться", "Добрый урок", 240, "Один герой не хочет делиться, но понимает, что вместе играть веселее."),
    Template("Песенка-танец", "Музыкальная", 90, "Герои придумывают весёлый танец и повторяют простые движения под музыку."),
    Template("Вечерняя сказка", "Развлекательная", 300, "Спокойная история перед сном, мягкие эмоции, финал — все засыпают."),
    Template("Полная серия 11 минут", "Приключение", 660, "Серия в классическом формате: завязка, три испытания, кульминация, вывод."),
)

@Composable
fun TemplatesScreen(vm: StudioViewModel) {
    val nav = LocalNav.current
    val series by vm.seriesList.collectAsState(initial = emptyList())
    var chosen by remember { mutableStateOf<Template?>(null) }
    var target by remember { mutableStateOf<Series?>(null) }
    ScreenScaffold("Шаблоны мультфильмов", vm, root = true) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(templates) { t ->
                Card(Modifier.fillMaxWidth().clickable { chosen = t }, shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Chip(formatDuration(t.duration.toFloat()), BoomCyan)
                        }
                        Text(t.genre, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                        Text(t.idea, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    chosen?.let { t ->
        if (target == null) AlertDialog(onDismissRequest = { chosen = null }, title = { Text("В какой сериал?") },
            text = {
                if (series.isEmpty()) Text("Сначала создайте мультсериал.")
                else LazyColumn { items(series) { s -> TextButton(onClick = { target = s }) { Text(s.title) } } }
            }, confirmButton = { TextButton(onClick = { chosen = null }) { Text("Отмена") } })
        else NewEpisodeDialog(onDismiss = { chosen = null; target = null }, initialIdea = t.idea, initialGenre = t.genre, initialDuration = t.duration) { title, g, d, l ->
            val sid = target!!.id
            chosen = null; target = null
            vm.createEpisode(sid, title.ifBlank { t.title }, g, d, l) { nav.go("episode/$it") }
        }
    }
}

// ---------------- Календарь ----------------
@Composable
fun CalendarScreen(vm: StudioViewModel) {
    val nav = LocalNav.current
    val eps by vm.scheduled.collectAsState(initial = emptyList())
    val series by vm.seriesList.collectAsState(initial = emptyList())
    ScreenScaffold("Календарь выпусков", vm, root = true) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (eps.isEmpty()) item { EmptyState("Выпуски не запланированы", "Назначьте дату на вкладке «Монтаж» любой серии.") }
            val now = System.currentTimeMillis()
            items(eps, key = { it.id }) { e ->
                val past = (e.releaseDate ?: 0) < now - 86_400_000
                Card(Modifier.fillMaxWidth().clickable { nav.go("episode/${e.id}") }, shape = RoundedCornerShape(18.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(formatDate(e.releaseDate!!), fontWeight = FontWeight.Bold, color = if (past) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
                            Text("${series.firstOrNull { it.id == e.seriesId }?.title ?: ""} · С${e.season}Е${e.number} ${e.title}")
                        }
                        Chip(statusLabel(e.status), if (e.status == "RENDERED") BoomGreen else BoomYellow)
                    }
                }
            }
        }
    }
}

// ---------------- Журнал ----------------
@Composable
fun JobsScreen(vm: StudioViewModel) {
    val jobs by vm.jobs.collectAsState(initial = emptyList())
    ScreenScaffold("Журнал генераций", vm, root = true, actions = { TextButton(onClick = { vm.clearFinishedJobs() }) { Text("Очистить") } }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp)) {
            if (jobs.isEmpty()) item { EmptyState("Журнал пуст", "Здесь появятся сценарии, кадры, клипы и сборки.") }
            items(jobs, key = { it.id }) { j ->
                JobRow(j) {
                    Row {
                        Text(formatDateTime(j.createdAt), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f).align(Alignment.CenterVertically))
                        if (j.status == "FAILED" || j.status == "CANCELLED") TextButton(onClick = { vm.retryJob(j.id) }) { Text(if (j.type == "SCENE_IMAGE" || j.type == "SCENE_VIDEO") "Повторить сцену" else "Повторить") }
                        if (j.status == "RUNNING" || j.status == "QUEUED") TextButton(onClick = { vm.cancelJob(j.id) }) { Text("Отменить") }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

// ---------------- Расходы ----------------
@Composable
fun CostsScreen(vm: StudioViewModel) {
    val costs by vm.costs.collectAsState(initial = emptyList())
    val total by vm.costTotal.collectAsState(initial = 0.0)
    ScreenScaffold("Расходы на API", vm, root = true) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                GradientHeader("≈ $${"%.3f".format(total)}", "Ориентировочно, по ценам из «ИИ-сервисов». Точные суммы — в кабинетах сервисов.")
            }
            if (costs.isEmpty()) item { EmptyState("Расходов нет", "Локальный режим (озвучка, музыка, анимация, сборка) — бесплатный.") }
            items(costs, key = { it.id }) { c ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.operation, fontWeight = FontWeight.SemiBold)
                        Text("${c.provider} · ${formatDateTime(c.createdAt)} ${c.note}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("$${"%.4f".format(c.estimatedUsd)}")
                }
                HorizontalDivider()
            }
        }
    }
}

// ---------------- ИИ-сервисы ----------------
@Composable
private fun KeyField(vm: StudioViewModel, keyName: String, label: String) {
    var value by remember { mutableStateOf("") }
    var has by remember { mutableStateOf(vm.hasKey(keyName)) }
    OutlinedTextField(value, { value = it }, label = { Text(if (has) "$label (сохранён, введите новый для замены)" else label) },
        visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    Row {
        TextButton(onClick = { if (value.isNotBlank()) { vm.setKey(keyName, value); value = ""; has = true; vm.say("Ключ сохранён в зашифрованном хранилище") } }) { Text("Сохранить ключ") }
        if (has) TextButton(onClick = { vm.setKey(keyName, null); has = false }) { Text("Удалить ключ") }
    }
}

@Composable
fun ProvidersScreen(vm: StudioViewModel) {
    val st = vm.settings
    var llmBase by remember { mutableStateOf(st.llmBaseUrl) }
    var llmModel by remember { mutableStateOf(st.llmModel) }
    var llmPrice by remember { mutableStateOf(st.llmUsdPer1k.toString()) }
    var imgOn by remember { mutableStateOf(st.useAiImages) }
    var imgBase by remember { mutableStateOf(st.imageBaseUrl) }
    var imgModel by remember { mutableStateOf(st.imageModel) }
    var imgPrice by remember { mutableStateOf(st.imageUsdEach.toString()) }
    var rwModel by remember { mutableStateOf(st.runwayModel) }
    var rwPrice by remember { mutableStateOf(st.runwayUsdPerSec.toString()) }

    ScreenScaffold("ИИ-сервисы", vm, root = true) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Ключи хранятся зашифрованными (Android Keystore) только на этом телефоне и не попадают в код или GitHub. Оплата — по вашим учётным записям у сервисов.", style = MaterialTheme.typography.bodySmall)
            SectionCard("Текстовый ИИ — сценарии, идеи, описания") {
                Text("Любой OpenAI-совместимый API")
                ChoiceRow(listOf(
                    "https://api.openai.com/v1" to "OpenAI", "https://openrouter.ai/api/v1" to "OpenRouter",
                    "https://api.deepseek.com/v1" to "DeepSeek", "https://generativelanguage.googleapis.com/v1beta/openai" to "Gemini",
                ), llmBase) { llmBase = it }
                Field("Адрес API", llmBase, { llmBase = it })
                Field("Модель", llmModel, { llmModel = it })
                Field("Цена, $ за 1000 токенов (для учёта)", llmPrice, { llmPrice = it })
                KeyField(vm, SecureStore.LLM_KEY, "API-ключ")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { st.llmBaseUrl = llmBase; st.llmModel = llmModel; llmPrice.replace(',', '.').toDoubleOrNull()?.let { st.llmUsdPer1k = it }; vm.say("Сохранено") }) { Text("Сохранить") }
                    OutlinedButton(onClick = { st.llmBaseUrl = llmBase; st.llmModel = llmModel; vm.testLlm() }) { Text("Проверить") }
                }
            }
            SectionCard("Изображения — ключевые кадры") {
                Row(verticalAlignment = Alignment.CenterVertically) { Switch(imgOn, { imgOn = it }); Text("  Использовать ИИ-кадры") }
                Field("Адрес API (OpenAI Images)", imgBase, { imgBase = it })
                ChoiceRow(listOf("gpt-image-1" to "gpt-image-1 (с референсами)", "dall-e-3" to "dall-e-3"), imgModel) { imgModel = it }
                Field("Модель", imgModel, { imgModel = it })
                Field("Цена за кадр, $ (для учёта)", imgPrice, { imgPrice = it })
                KeyField(vm, SecureStore.IMAGE_KEY, "API-ключ (можно тот же, что у OpenAI)")
                Button(onClick = { st.useAiImages = imgOn; st.imageBaseUrl = imgBase; st.imageModel = imgModel; imgPrice.replace(',', '.').toDoubleOrNull()?.let { st.imageUsdEach = it }; vm.say("Сохранено") }) { Text("Сохранить") }
            }
            SectionCard("Видео — Runway (image-to-video)") {
                Text("Документированный API Runway: оживляет ключевой кадр сцены в клип 5 или 10 секунд. Нужен ключ из кабинета разработчика Runway и кредиты на счёте.", style = MaterialTheme.typography.bodySmall)
                Field("Модель", rwModel, { rwModel = it })
                Field("Цена за секунду, $ (для учёта)", rwPrice, { rwPrice = it })
                KeyField(vm, SecureStore.RUNWAY_KEY, "API-ключ Runway")
                Button(onClick = { st.runwayModel = rwModel; rwPrice.replace(',', '.').toDoubleOrNull()?.let { st.runwayUsdPerSec = it }; vm.say("Сохранено") }) { Text("Сохранить") }
            }
            SectionCard("Бесплатно на телефоне") {
                Text("✓ Озвучка — синтезатор речи Android\n✓ Музыка и звуковые эффекты — синтез в приложении\n✓ Простая анимация и сборка MP4 — кодеки телефона", color = BoomGreen)
            }
            SectionCard("Пока не подключено") {
                Text("Higgsfield — адаптер не реализован: нужен стабильный публичный документированный API.\nElevenLabs и другие облачные голоса — не реализовано.\nYouTube Data API (OAuth) — не реализовано, см. раздел публикации.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ---------------- Настройки ----------------
@Composable
fun SettingsScreen(vm: StudioViewModel) {
    val st = vm.settings
    val series by vm.seriesList.collectAsState(initial = emptyList())
    var res by remember { mutableIntStateOf(st.resolution) }
    var fps by remember { mutableIntStateOf(st.fps) }
    var mbps by remember { mutableFloatStateOf(st.videoMbps.toFloat()) }
    var exportId by remember { mutableStateOf<Long?>(null) }
    val storage = remember { vm.storageMb() }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importProject(uri) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> val id = exportId; if (uri != null && id != null) vm.exportProject(id, uri) }

    ScreenScaffold("Настройки", vm, root = true) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard("Оформление") {
                Row(verticalAlignment = Alignment.CenterVertically) { Switch(!vm.darkTheme, { vm.setDark(!it) }); Text("  Светлая тема") }
            }
            SectionCard("Качество видео") {
                ChoiceRow(listOf(1080 to "1080p (1920×1080 / 1080×1920)", 720 to "720p — быстрее"), res) { res = it; st.resolution = it }
                ChoiceRow(listOf(24 to "24 к/с", 30 to "30 к/с"), fps) { fps = it; st.fps = it }
                Text("Битрейт: ${mbps.toInt()} Мбит/с")
                Slider(mbps, { mbps = it }, valueRange = 2f..16f, steps = 13, onValueChangeFinished = { st.videoMbps = mbps.toInt() })
            }
            SectionCard("Резервное копирование") {
                Text("Экспорт сохраняет сериал со всеми героями, локациями, сериями и сценариями в файл JSON.", style = MaterialTheme.typography.bodySmall)
                series.forEach { s -> TextButton(onClick = { exportId = s.id; exporter.launch("${s.title}.multiboom.json") }) { Icon(Icons.Default.Upload, null); Text(" Экспорт: ${s.title}") } }
                OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Icon(Icons.Default.Download, null); Text(" Импорт проекта") }
            }
            SectionCard("Хранилище") {
                Text("Занято медиафайлами: ${"%.1f".format(storage)} МБ")
                TextButton(onClick = { vm.clearVoiceCache() }) { Text("Очистить кеш озвучки") }
            }
        }
    }
}

// ---------------- Честный статус ----------------
@Composable
fun StatusScreen(vm: StudioViewModel) {
    val rows = listOf(
        "Работает без интернета и бесплатно" to listOf(
            "Сериалы, персонажи, локации, сезоны, серии — база Room",
            "Ручной редактор сценария, сцен, реплик, таймлайна",
            "Озвучка разными голосами (синтезатор речи Android, RU/EN), эмоции меняют интонацию",
            "Оригинальная фоновая музыка и звуковые эффекты (синтез в приложении)",
            "Простая анимация: фон локации, герои в их цветах, дыхание, моргание, рот двигается по громкости голоса, движения камеры",
            "Ключевые кадры из ваших изображений с наездом/отъездом/панорамой",
            "Переходы, титры, субтитры в кадре и файл .srt",
            "Сборка MP4 H.264+AAC, 16:9 и 9:16, 720p/1080p",
            "Очередь заданий с продолжением после перезапуска, журнал, отмена, повтор",
            "Миниатюра YouTube, экспорт/импорт проекта, календарь выпусков",
        ),
        "Работает с вашим API-ключом (платно у сервиса)" to listOf(
            "Сценарии, идеи, названия, план сезона, карточки героев, описание для YouTube — любой OpenAI-совместимый текстовый ИИ",
            "ИИ-кадры сцен (OpenAI Images; gpt-image-1 использует референсы героев)",
            "Видео сцены из кадра — Runway image-to-video, вставляется в итоговый MP4",
        ),
        "Ограничения" to listOf(
            "Стабильность внешности ИИ-кадров не гарантируется на 100%: используются полные описания, правила и референсы, но модели могут ошибаться — перегенерируйте сцену",
            "Синхронизации губ в ИИ-видео нет; в простой анимации рот двигается по громкости, без фонем",
            "Качество голоса зависит от синтезатора на телефоне",
            "Сборка 15-минутной серии в 1080p занимает десятки минут",
            "Проверка безопасности — базовая (словари + правила для ИИ). Просматривайте результат сами",
            "Адаптеры Runway и Images написаны по документации, но не проверялись на реальном ключе — первую генерацию делайте на одной сцене",
        ),
        "Не реализовано" to listOf(
            "Прямая загрузка на YouTube через Data API/OAuth (сейчас — через приложение YouTube вручную)",
            "Higgsfield и другие видео-генераторы, облачные голоса (ElevenLabs и т.п.)",
            "Покадровое редактирование и многодорожечный монтаж",
            "Облачная синхронизация проектов",
        ),
    )
    ScreenScaffold("Что реально работает", vm, root = true) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(rows) { (title, list) ->
                SectionCard(title) { list.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) } }
            }
            item { Text("Версия 0.1.0-mvp", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
