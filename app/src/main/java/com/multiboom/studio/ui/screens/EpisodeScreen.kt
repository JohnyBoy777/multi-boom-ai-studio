package com.multiboom.studio.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multiboom.studio.ai.SafetyFilter
import com.multiboom.studio.data.Episode
import com.multiboom.studio.data.Genres
import com.multiboom.studio.data.Scene
import com.multiboom.studio.data.Transitions
import com.multiboom.studio.data.VideoExport
import com.multiboom.studio.media.MusicSynth
import com.multiboom.studio.ui.LocalNav
import com.multiboom.studio.ui.ScreenScaffold
import com.multiboom.studio.ui.StudioViewModel
import com.multiboom.studio.ui.components.*
import com.multiboom.studio.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeScreen(vm: StudioViewModel, id: Long) {
    val nav = LocalNav.current
    val ep by vm.episode(id).collectAsState(initial = null)
    val scenes by vm.scenes(id).collectAsState(initial = emptyList())
    val lines by vm.episodeDialogue(id).collectAsState(initial = emptyList())
    val jobs by vm.episodeJobs(id).collectAsState(initial = emptyList())
    val videos by vm.episodeVideos(id).collectAsState(initial = emptyList())
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }

    val e = ep
    ScreenScaffold(e?.let { "Серия ${it.number}: ${it.title}" } ?: "Серия", vm, actions = {
        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Удалить серию") }
    }) { pad ->
        if (e == null) { FullCenter { CircularProgressIndicator() }; return@ScreenScaffold }
        Column(Modifier.padding(pad)) {
            val running = jobs.filter { it.status == "RUNNING" || it.status == "QUEUED" }
            val failed = jobs.firstOrNull { it.status == "FAILED" }
            if (running.isNotEmpty() || failed != null) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    running.forEach { j -> JobRow(j) { TextButton(onClick = { vm.cancelJob(j.id) }) { Text("Отменить") } } }
                    if (running.isEmpty() && failed != null) JobRow(failed) {
                        Row { TextButton(onClick = { vm.retryJob(failed.id) }) { Text("Повторить") }; TextButton(onClick = { nav.go("jobs") }) { Text("Журнал") } }
                    }
                }
            }
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp, containerColor = MaterialTheme.colorScheme.background) {
                listOf("Сценарий", "Раскадровка", "Монтаж", "Видео").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> ScriptTab(vm, e, scenes, lines)
                1 -> StoryboardTab(vm, e, scenes)
                2 -> TimelineTab(vm, e, scenes)
                else -> VideoTab(vm, e, scenes, videos)
            }
        }
    }
    if (confirmDelete && e != null) ConfirmDelete("серию «${e.title}»", { vm.deleteEpisode(e); nav.back() }) { confirmDelete = false }
}

@Composable
private fun ScriptTab(vm: StudioViewModel, e: Episode, scenes: List<Scene>, lines: List<com.multiboom.studio.data.DialogueLine>) {
    val nav = LocalNav.current
    var idea by remember(e.id) { mutableStateOf(e.logline) }
    var genre by remember(e.id) { mutableStateOf(e.genre) }
    var duration by remember(e.id) { mutableFloatStateOf(e.targetDurationSec.toFloat()) }
    var confirm by remember { mutableStateOf(false) }
    val fullText = remember(scenes, lines) { scenes.joinToString(" ") { it.action + " " + it.title } + " " + lines.joinToString(" ") { it.text } }
    val report = remember(fullText) { SafetyFilter.check(fullText) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard("Сценарий с ИИ") {
                Field("Идея серии", idea, { idea = it }, minLines = 2)
                ChoiceRow(Genres.all.map { it to it }, genre) { genre = it }
                Text("Длительность: ${formatDuration(duration)} · сцен ≈ ${(duration / 7).toInt().coerceIn(3, 128)}")
                Slider(duration, { duration = (it / 15).toInt() * 15f }, valueRange = 30f..900f)
                Button(onClick = { confirm = true }, enabled = vm.llmReady) {
                    Icon(Icons.Default.AutoAwesome, null); Text(if (scenes.isEmpty()) " Написать сценарий" else " Переписать сценарий")
                }
                if (!vm.llmReady) TextButton(onClick = { nav.go("providers") }) { Text("Подключить текстовый ИИ →") }
                if (scenes.isNotEmpty()) Text("Новый сценарий заменит текущие сцены, кадры и клипы этой серии.", style = MaterialTheme.typography.bodySmall, color = BoomYellow)
            }
        }
        if (scenes.isNotEmpty()) item {
            if (report.hasWarnings) SectionCard("Проверка детского контента") {
                Text(report.describe(), color = BoomRed)
                Text("Отредактируйте сцены перед генерацией видео.", style = MaterialTheme.typography.bodySmall)
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Verified, null, tint = BoomGreen); Text("  Базовая проверка безопасности пройдена", color = BoomGreen)
            }
        }
        if (scenes.isEmpty()) item { EmptyState("Сценария ещё нет", "Сгенерируйте его с ИИ или добавьте сцены вручную.") }
        items(scenes, key = { it.id }) { s ->
            val sl = lines.filter { it.sceneId == s.id }
            Card(Modifier.fillMaxWidth().clickable { nav.go("scene/${s.id}") }, shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Сцена ${s.orderIndex + 1}", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Text(s.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${"%.0f".format(s.durationSec)} с", style = MaterialTheme.typography.labelMedium)
                    }
                    Text("🎥 ${s.camera} · 📍 ${s.locationName} · 😊 ${s.emotion}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (s.characters.isNotBlank()) Text("Герои: ${s.characters}", style = MaterialTheme.typography.bodySmall)
                    Text(s.action, style = MaterialTheme.typography.bodyMedium)
                    sl.forEach { l -> Text("${l.speaker}${if (l.emotion.isNotBlank()) " (${l.emotion})" else ""}: ${l.text}", style = MaterialTheme.typography.bodySmall, color = BoomCyan) }
                }
            }
        }
        item { OutlinedButton(onClick = { vm.addScene(e.id) { nav.go("scene/$it") } }) { Icon(Icons.Default.Add, null); Text(" Добавить сцену вручную") } }
    }

    if (confirm) CostConfirmDialog(
        "Сгенерировать сценарий?",
        "Модель: ${vm.settings.llmModel}. Серия ${formatDuration(duration)}, жанр «$genre». Учитываются герои, локации и история сериала.",
        vm.estimateScriptUsd(duration.toInt()),
        onConfirm = {
            confirm = false
            vm.saveEpisode(e.copy(logline = idea, genre = genre, targetDurationSec = duration.toInt()))
            vm.startScript(e.id, e.seriesId, idea)
        },
        onDismiss = { confirm = false },
    )
}

@Composable
private fun StoryboardTab(vm: StudioViewModel, e: Episode, scenes: List<Scene>) {
    val nav = LocalNav.current
    var confirm by remember { mutableStateOf<Boolean?>(null) }
    val missing = scenes.count { it.keyframePath == null }
    LazyVerticalGrid(GridCells.Adaptive(160.dp), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionCard("Ключевые кадры") {
                if (vm.imagesReady) {
                    Text("Без кадра: $missing из ${scenes.size}. Внешность героев берётся из их карточек и референсов.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { confirm = false }, enabled = missing > 0) { Text("Создать недостающие") }
                        OutlinedButton(onClick = { confirm = true }, enabled = scenes.isNotEmpty()) { Text("Перерисовать все") }
                    }
                } else {
                    Text("Генерация изображений ИИ не подключена. Сцены без кадра собираются в режиме «Простая анимация»: фон локации и герои в их цветах, моргание, движение рта синхронно с голосом, движения камеры.")
                    TextButton(onClick = { nav.go("providers") }) { Text("Подключить генератор изображений →") }
                }
            }
        }
        if (scenes.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyState("Нет сцен", "Сначала создайте сценарий.") }
        items(scenes, key = { it.id }) { s ->
            Card(Modifier.clickable { nav.go("scene/${s.id}") }, shape = RoundedCornerShape(16.dp)) {
                ScenePreview(vm, s, Modifier.fillMaxWidth().aspectRatio(if (e.aspect == "9:16") 9f / 16f else 16f / 9f))
                Column(Modifier.padding(8.dp)) {
                    Text("${s.orderIndex + 1}. ${s.title}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { SourceBadges(s) }
                }
            }
        }
    }
    confirm?.let { force ->
        val n = if (force) scenes.size else missing
        CostConfirmDialog("Создать $n кадров?", "Модель: ${vm.settings.imageModel}. Каждая сцена — отдельный запрос.", vm.estimateImageUsd(n),
            onConfirm = { confirm = null; vm.startStoryboard(e.id, force) }, onDismiss = { confirm = null })
    }
}

@Composable
fun SourceBadges(s: Scene) {
    when {
        s.clipPath != null -> Chip("ИИ-видео", BoomGreen)
        s.keyframeSource == "AI" -> Chip("ИИ-кадр", BoomCyan)
        s.keyframeSource == "USER" -> Chip("Ваше фото", BoomYellow)
        else -> Chip("Простая анимация", BoomViolet)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimelineTab(vm: StudioViewModel, e: Episode, scenes: List<Scene>) {
    val nav = LocalNav.current
    var selectedId by remember { mutableStateOf<Long?>(null) }
    val selected = scenes.firstOrNull { it.id == selectedId } ?: scenes.firstOrNull()
    var showDate by remember { mutableStateOf(false) }
    val total = scenes.sumOf { it.durationSec.toDouble() }.toFloat() + if (e.titleCard) 5.5f else 0f

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard("Временная шкала · ≈ ${formatDuration(total)}") {
            Text("Длительность сцен с репликами может увеличиться при сборке, чтобы все реплики прозвучали.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (e.titleCard) Box(Modifier.width(36.dp).height(64.dp).clip(RoundedCornerShape(10.dp)).background(BoomGradient), contentAlignment = Alignment.Center) { Text("T", color = Color.White) }
                scenes.forEach { s ->
                    val sel = s.id == selected?.id
                    Box(
                        Modifier.width((s.durationSec * 14).dp.coerceAtLeast(40.dp)).height(64.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (s.clipPath != null) BoomGreen.copy(alpha = 0.5f) else if (s.keyframePath != null) BoomCyan.copy(alpha = 0.45f) else BoomViolet.copy(alpha = 0.45f))
                            .border(if (sel) BorderStroke(2.dp, BoomYellow) else BorderStroke(0.dp, Color.Transparent), RoundedCornerShape(10.dp))
                            .clickable { selectedId = s.id }
                            .padding(6.dp),
                    ) {
                        Column {
                            Text("${s.orderIndex + 1}", fontWeight = FontWeight.Bold, color = Color.White)
                            Text("${"%.1f".format(s.durationSec)}с", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                    }
                }
                if (e.titleCard) Box(Modifier.width(32.dp).height(64.dp).clip(RoundedCornerShape(10.dp)).background(BoomGradient), contentAlignment = Alignment.Center) { Text("К", color = Color.White) }
            }
        }
        if (selected != null) SectionCard("Сцена ${selected.orderIndex + 1}: ${selected.title}") {
            ScenePreview(vm, selected, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.moveScene(selected, -1) }, enabled = selected.orderIndex > 0) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Левее") }
                OutlinedButton(onClick = { vm.moveScene(selected, 1) }, enabled = selected.orderIndex < scenes.size - 1) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Правее") }
                Button(onClick = { nav.go("scene/${selected.id}") }) { Text("Редактор") }
            }
            var dur by remember(selected.id) { mutableFloatStateOf(selected.durationSec) }
            Text("Длительность: ${"%.1f".format(dur)} с")
            Slider(dur, { dur = (it * 2).toInt() / 2f }, valueRange = 2f..30f, onValueChangeFinished = { vm.saveScene(selected.copy(durationSec = dur)) })
            if (selected.clipPath != null) {
                var trim by remember(selected.id) { mutableFloatStateOf(selected.trimStartSec) }
                Text("Обрезка начала ИИ-клипа: ${"%.1f".format(trim)} с")
                Slider(trim, { trim = (it * 2).toInt() / 2f }, valueRange = 0f..5f, onValueChangeFinished = { vm.saveScene(selected.copy(trimStartSec = trim)) })
            }
            Text("Переход в эту сцену")
            ChoiceRow(Transitions.all, selected.transition) { vm.saveScene(selected.copy(transition = it)) }
        }
        SectionCard("Звук") {
            Text("Фоновая музыка (синтезируется приложением, оригинальная)")
            ChoiceRow(MusicSynth.moods.map { it to it }, e.musicMood) { vm.saveEpisode(e.copy(musicMood = it)) }
            var mv by remember(e.id) { mutableFloatStateOf(e.musicVolume) }
            Text("Громкость музыки: ${(mv * 100).toInt()}%")
            Slider(mv, { mv = it }, valueRange = 0f..1f, onValueChangeFinished = { vm.saveEpisode(e.copy(musicVolume = mv)) })
            var vv by remember(e.id) { mutableFloatStateOf(e.voiceVolume) }
            Text("Громкость реплик: ${(vv * 100).toInt()}%")
            Slider(vv, { vv = it }, valueRange = 0f..1.5f, onValueChangeFinished = { vm.saveEpisode(e.copy(voiceVolume = vv)) })
        }
        SectionCard("Формат и оформление") {
            ChoiceRow(listOf("16:9" to "16:9 · YouTube", "9:16" to "9:16 · Shorts"), e.aspect) { vm.saveEpisode(e.copy(aspect = it)) }
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(e.subtitles, { vm.saveEpisode(e.copy(subtitles = it)) }); Text("  Субтитры в кадре") }
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(e.titleCard, { vm.saveEpisode(e.copy(titleCard = it)) }); Text("  Начальные и финальные титры") }
            Text("Дата выпуска: " + (e.releaseDate?.let { formatDate(it) } ?: "не назначена"))
            Row { TextButton(onClick = { showDate = true }) { Text("Выбрать дату") }; if (e.releaseDate != null) TextButton(onClick = { vm.saveEpisode(e.copy(releaseDate = null)) }) { Text("Убрать") } }
        }
    }
    if (showDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = e.releaseDate ?: System.currentTimeMillis())
        DatePickerDialog(onDismissRequest = { showDate = false },
            confirmButton = { TextButton(onClick = { showDate = false; vm.saveEpisode(e.copy(releaseDate = state.selectedDateMillis)) }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Отмена") } }) { DatePicker(state) }
    }
}

@Composable
private fun VideoTab(vm: StudioViewModel, e: Episode, scenes: List<Scene>, videos: List<VideoExport>) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    var play by remember { mutableStateOf<String?>(null) }
    var del by remember { mutableStateOf<VideoExport?>(null) }
    val ai = scenes.count { it.clipPath != null }
    val keys = scenes.count { it.clipPath == null && it.keyframePath != null }
    val local = scenes.size - ai - keys
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard("Сборка MP4") {
                Text("Формат: ${e.aspect}, ${vm.settings.resolution}p, ${vm.settings.fps} к/с, H.264 + AAC")
                Text("Сцен: ${scenes.size} · ИИ-видео: $ai · ИИ/фото-кадры с движением камеры: $keys · простая анимация: $local", style = MaterialTheme.typography.bodySmall)
                if (ai == 0) Text("В ролике нет клипов видео-ИИ: это анимация, собранная приложением.", style = MaterialTheme.typography.bodySmall, color = BoomYellow)
                Button(onClick = { vm.startRender(e.id) }, enabled = scenes.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Movie, null); Text(" Собрать серию") }
                Text("Озвучка, музыка и сборка выполняются на телефоне бесплатно. Можно свернуть приложение — сборка продолжится.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (videos.isEmpty()) item { EmptyState("Готовых видео нет", "После сборки ролик появится здесь.") }
        items(videos, key = { it.id }) { v -> VideoCard(v, onPlay = { play = v.path }, onShare = { shareFile(ctx, v.path, "video/mp4") },
            onGallery = { vm.saveToGallery(v) }, onYoutube = { nav.go("youtube/${v.id}") }, onDelete = { del = v }) }
    }
    play?.let { VideoPlayerDialog(it) { play = null } }
    del?.let { v -> ConfirmDelete("видео", { vm.deleteVideo(v) }) { del = null } }
}

@Composable
fun VideoCard(v: VideoExport, onPlay: () -> Unit, onShare: () -> Unit, onGallery: () -> Unit, onYoutube: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(v.title, style = MaterialTheme.typography.titleMedium)
            Text("${v.width}×${v.height} · ${formatDuration(v.durationSec)} · ${"%.1f".format(v.sizeBytes / 1_048_576.0)} МБ · ${formatDateTime(v.createdAt)}", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(v.aspect, BoomCyan)
                Chip(if (v.containsAiVideo) "есть ИИ-видео" else "анимация приложения", if (v.containsAiVideo) BoomGreen else BoomViolet)
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(onClick = onPlay) { Icon(Icons.Default.PlayArrow, null); Text("Смотреть") }
                TextButton(onClick = onShare) { Icon(Icons.Default.Share, null); Text("Отправить") }
                TextButton(onClick = onGallery) { Icon(Icons.Default.SaveAlt, null); Text("В галерею") }
                TextButton(onClick = onYoutube) { Icon(Icons.Default.SmartDisplay, null); Text("YouTube") }
                TextButton(onClick = onDelete) { Icon(Icons.Default.Delete, null) }
            }
        }
    }
}
