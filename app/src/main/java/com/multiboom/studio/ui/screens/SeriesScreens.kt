package com.multiboom.studio.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multiboom.studio.data.AnimationStyles
import com.multiboom.studio.data.Genres
import com.multiboom.studio.data.Series
import com.multiboom.studio.ui.LocalNav
import com.multiboom.studio.ui.ScreenScaffold
import com.multiboom.studio.ui.StudioViewModel
import com.multiboom.studio.ui.components.*
import com.multiboom.studio.ui.theme.BoomCyan
import com.multiboom.studio.ui.theme.BoomGreen
import com.multiboom.studio.ui.theme.BoomYellow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun SeriesListScreen(vm: StudioViewModel) {
    val nav = LocalNav.current
    val list by vm.seriesList.collectAsState(initial = null)
    val active by vm.activeJobs.collectAsState(initial = emptyList())
    ScreenScaffold("Мои мультсериалы", vm, root = true,
        fab = { ExtendedFloatingActionButton(onClick = { nav.go("seriesEdit/0") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Новый сериал") }) }) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(pad),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                GradientHeader("MULTI BOOM AI Studio", "Придумайте мир, героев — и соберите серию в MP4")
            }
            if (active.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                SectionCard("Идёт генерация") {
                    active.take(3).forEach { JobRow(it) }
                    TextButton(onClick = { nav.go("jobs") }) { Text("Открыть журнал") }
                }
            }
            val l = list
            if (l != null && l.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState("Пока нет мультсериалов", "Создайте первый сериал: название, мир, стиль. Потом добавьте героев и серии.") {
                    Button(onClick = { nav.go("seriesEdit/0") }) { Text("Создать сериал") }
                }
            }
            items(l ?: emptyList(), key = { it.id }) { s ->
                Card(Modifier.clickable { nav.go("seriesDetail/${s.id}") }, shape = RoundedCornerShape(20.dp)) {
                    FileImage(s.coverPath, Modifier.fillMaxWidth().aspectRatio(16f / 10f))
                    Column(Modifier.padding(12.dp)) {
                        Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(AnimationStyles.byId(s.style).title + " · " + s.audience, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun SeriesEditScreen(vm: StudioViewModel, id: Long) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var s by remember { mutableStateOf(Series(title = "")) }
    var loaded by remember { mutableStateOf(id == 0L) }
    LaunchedEffect(id) { if (id != 0L) { vm.series(id).first()?.let { s = it }; loaded = true } }
    var ideas by remember { mutableStateOf<List<Triple<String, String, String>>?>(null) }
    var titles by remember { mutableStateOf<List<String>?>(null) }
    var wish by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch { runCatching { vm.importImage(uri, "covers") }.onSuccess { s = s.copy(coverPath = it) }.onFailure { vm.say(it.message ?: "Ошибка") } }
    }

    ScreenScaffold(if (id == 0L) "Новый мультсериал" else "Редактирование", vm) { pad ->
        if (!loaded) { FullCenter { CircularProgressIndicator() }; return@ScreenScaffold }
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard("Идея от ИИ") {
                Field("Пожелание (например: про космос, для малышей)", wish, { wish = it })
                OutlinedButton(onClick = { vm.suggestSeries(wish) { ideas = it } }) { Icon(Icons.Default.AutoAwesome, null); Spacer(Modifier.width(8.dp)); Text("Предложить идеи сериала") }
            }
            SectionCard("Основное") {
                Field("Название", s.title, { s = s.copy(title = it) })
                TextButton(onClick = { vm.suggestTitles(s.description.ifBlank { s.world.ifBlank { wish } }) { titles = it } }) { Text("Генератор названий (ИИ)") }
                Field("Описание", s.description, { s = s.copy(description = it) }, minLines = 3)
                Text("Возраст зрителей")
                ChoiceRow(listOf("0–3 лет", "3–6 лет", "6–9 лет", "9–12 лет").map { it to it }, s.audience) { s = s.copy(audience = it) }
                Text("Язык озвучки")
                ChoiceRow(listOf("ru" to "Русский", "en" to "English"), s.language) { s = s.copy(language = it) }
            }
            SectionCard("Стиль анимации") {
                ChoiceRow(AnimationStyles.all.map { it.id to it.title }, s.style) { s = s.copy(style = it) }
                Field("Уточнения стиля", s.styleNotes, { s = s.copy(styleNotes = it) }, minLines = 2)
            }
            SectionCard("Мир сериала") {
                Field("Мир, правила, атмосфера", s.world, { s = s.copy(world = it) }, minLines = 3)
            }
            SectionCard("Обложка") {
                FileImage(s.coverPath, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)))
                OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Выбрать изображение") }
            }
            Button(
                onClick = {
                    if (s.title.isBlank()) { vm.say("Введите название"); return@Button }
                    vm.saveSeries(s) { newId -> if (id == 0L) { nav.back(); nav.go("seriesDetail/$newId") } else nav.back() }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Сохранить") }
        }
    }

    ideas?.let { list ->
        AlertDialog(onDismissRequest = { ideas = null }, title = { Text("Идеи сериалов") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list) { (t, d, w) ->
                        Card(Modifier.fillMaxWidth().clickable { s = s.copy(title = t, description = d, world = w); ideas = null }) {
                            Column(Modifier.padding(12.dp)) { Text(t, fontWeight = FontWeight.Bold); Text(d, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { ideas = null }) { Text("Закрыть") } })
    }
    titles?.let { list ->
        AlertDialog(onDismissRequest = { titles = null }, title = { Text("Варианты названий") },
            text = { Column { list.forEach { t -> TextButton(onClick = { s = s.copy(title = t); titles = null }) { Text(t) } } } },
            confirmButton = { TextButton(onClick = { titles = null }) { Text("Закрыть") } })
    }
}

@Composable
fun SeriesDetailScreen(vm: StudioViewModel, id: Long) {
    val nav = LocalNav.current
    val series by vm.series(id).collectAsState(initial = null)
    val episodes by vm.episodes(id).collectAsState(initial = emptyList())
    val chars by vm.characters(id).collectAsState(initial = emptyList())
    val locs by vm.locations(id).collectAsState(initial = emptyList())
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var newEpisode by remember { mutableStateOf(false) }
    var planSeason by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) vm.exportProject(id, uri) }

    val s = series
    ScreenScaffold(s?.title ?: "Сериал", vm, actions = {
        IconButton(onClick = { nav.go("seriesEdit/$id") }) { Icon(Icons.Default.Edit, "Изменить") }
        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Удалить") }
    }) { pad ->
        if (s == null) { FullCenter { CircularProgressIndicator() }; return@ScreenScaffold }
        Column(Modifier.padding(pad)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                FileImage(s.coverPath, Modifier.size(84.dp).clip(RoundedCornerShape(18.dp)))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(s.title, style = MaterialTheme.typography.titleLarge)
                    Text("${AnimationStyles.byId(s.style).title} · ${s.audience}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${episodes.size} серий · ${chars.size} героев · ${locs.size} локаций", style = MaterialTheme.typography.bodySmall)
                }
            }
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp, containerColor = MaterialTheme.colorScheme.background) {
                listOf("Серии", "Персонажи", "Локации", "История сюжета").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { newEpisode = true }) { Icon(Icons.Default.Add, null); Text(" Новая серия") }
                            OutlinedButton(onClick = { planSeason = true }) { Text("План сезона (ИИ)") }
                        }
                    }
                    if (episodes.isEmpty()) item { EmptyState("Серий пока нет", "Создайте серию вручную или спланируйте сезон с ИИ.") }
                    items(episodes, key = { it.id }) { e ->
                        Card(Modifier.fillMaxWidth().clickable { nav.go("episode/${e.id}") }, shape = RoundedCornerShape(18.dp)) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("С${e.season} · Серия ${e.number}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    Text(e.title, style = MaterialTheme.typography.titleMedium)
                                    if (e.logline.isNotBlank()) Text(e.logline, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Chip(statusLabel(e.status), if (e.status == "RENDERED") BoomGreen else BoomYellow)
                            }
                        }
                    }
                }
                1 -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { Button(onClick = { nav.go("character/$id/0") }) { Icon(Icons.Default.Add, null); Text(" Новый персонаж") } }
                    if (chars.isEmpty()) item { EmptyState("Нет персонажей", "Герои сохраняют внешность, голос и характер во всех сериях.") }
                    items(chars, key = { it.id }) { c -> CharacterCard(c) { nav.go("character/$id/${c.id}") } }
                }
                2 -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { Button(onClick = { nav.go("location/$id/0") }) { Icon(Icons.Default.Add, null); Text(" Новая локация") } }
                    if (locs.isEmpty()) item { EmptyState("Нет локаций", "Опишите места действия — ИИ будет рисовать их одинаково.") }
                    items(locs, key = { it.id }) { l -> LocationCard(l) { nav.go("location/$id/${l.id}") } }
                }
                else -> {
                    var memory by remember(s.id) { mutableStateOf(s.storyMemory) }
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionCard("Память сериала") {
                            Text("Итоги серий автоматически добавляются сюда после генерации сценария. ИИ учитывает их, чтобы не противоречить прошлым событиям.", style = MaterialTheme.typography.bodySmall)
                            Field("История сюжета", memory, { memory = it }, minLines = 8)
                            Button(onClick = { vm.saveSeries(s.copy(storyMemory = memory)); vm.say("Сохранено") }) { Text("Сохранить") }
                        }
                        SectionCard("Проект") {
                            OutlinedButton(onClick = { exporter.launch("${s.title}.multiboom.json") }) { Icon(Icons.Default.Upload, null); Text(" Экспорт проекта (JSON)") }
                            Text("Экспортируются сериал, герои, локации, серии, сценарии и реплики (без медиафайлов).", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }

    if (newEpisode) NewEpisodeDialog(onDismiss = { newEpisode = false }) { t, g, d, l ->
        newEpisode = false
        vm.createEpisode(id, t, g, d, l) { nav.go("episode/$it") }
    }
    if (planSeason) {
        var season by remember { mutableStateOf("1") }
        var count by remember { mutableStateOf("6") }
        AlertDialog(onDismissRequest = { planSeason = false }, title = { Text("Планировщик сезона") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ИИ придумает названия и сюжеты серий с учётом героев и истории сериала.")
                    Field("Сезон", season, { season = it.filter(Char::isDigit) })
                    Field("Количество серий", count, { count = it.filter(Char::isDigit) })
                    Text("≈ $${"%.4f".format(vm.estimateScriptUsd(60))} (текстовый ИИ)", color = BoomYellow)
                }
            },
            confirmButton = { TextButton(onClick = { planSeason = false; vm.planSeason(id, season.toIntOrNull() ?: 1, (count.toIntOrNull() ?: 6).coerceIn(1, 26)) }) { Text("Спланировать") } },
            dismissButton = { TextButton(onClick = { planSeason = false }) { Text("Отмена") } })
    }
    if (confirmDelete && s != null) ConfirmDelete("сериал «${s.title}» со всеми сериями", { vm.deleteSeries(s); nav.back() }) { confirmDelete = false }
}

@Composable
fun NewEpisodeDialog(onDismiss: () -> Unit, initialIdea: String = "", initialGenre: String = Genres.all.first(), initialDuration: Int = 60, onCreate: (String, String, Int, String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf(initialGenre) }
    var duration by remember { mutableFloatStateOf(initialDuration.toFloat()) }
    var logline by remember { mutableStateOf(initialIdea) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Новая серия") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Название (можно оставить ИИ)", title, { title = it })
                Field("Идея / о чём серия", logline, { logline = it }, minLines = 2)
                Text("Жанр")
                ChoiceRow(Genres.all.map { it to it }, genre) { genre = it }
                Text("Длительность: ${formatDuration(duration)}")
                Slider(value = duration, onValueChange = { duration = (it / 30).toInt() * 30f }, valueRange = 30f..900f)
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(title, genre, duration.toInt().coerceAtLeast(30), logline) }) { Text("Создать") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
}

@Composable
fun CharacterCard(c: com.multiboom.studio.data.CharacterEntity, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            FileImage(c.references.lines().firstOrNull { it.isNotBlank() }, Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.titleMedium)
                Text(c.ageRole, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(c.personality, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PaletteDots(c.palette)
        }
    }
}

@Composable
fun LocationCard(l: com.multiboom.studio.data.LocationEntity, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            FileImage(l.imagePath, Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(l.name, style = MaterialTheme.typography.titleMedium)
                Text(l.description, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            PaletteDots(l.palette)
        }
    }
}

@Composable
fun PaletteDots(palette: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        com.multiboom.studio.media.FrameRenderer.parsePalette(palette).take(4).forEach { c ->
            Box(Modifier.size(14.dp).clip(RoundedCornerShape(50)).background(Color(c)))
        }
    }
}
