package com.multiboom.studio.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.multiboom.studio.data.CharacterEntity
import com.multiboom.studio.data.LocationEntity
import com.multiboom.studio.media.TtsEngine
import com.multiboom.studio.ui.LocalNav
import com.multiboom.studio.ui.ScreenScaffold
import com.multiboom.studio.ui.StudioViewModel
import com.multiboom.studio.ui.components.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val palettePresets = listOf(
    "#FF6FAE,#FFE08A,#7C4DFF", "#5EC8FF,#D9F3FF,#FFB347", "#58D68D,#D5F5E3,#8E5B3A",
    "#FFB347,#FFF0C9,#5B3FA0", "#9B7BFF,#E3D9FF,#FFD23F", "#FF7F6E,#FFE1DC,#2E86C1",
)

@Composable
fun CharacterEditScreen(vm: StudioViewModel, seriesId: Long, id: Long) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var c by remember { mutableStateOf(CharacterEntity(seriesId = seriesId, name = "")) }
    var loaded by remember { mutableStateOf(id == 0L) }
    var voices by remember { mutableStateOf<List<TtsEngine.VoiceInfo>>(emptyList()) }
    var voiceDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var aiText by remember { mutableStateOf("") }
    val language = vm.series(seriesId).collectAsState(initial = null).value?.language ?: "ru"

    LaunchedEffect(id) { if (id != 0L) { vm.getCharacter(id)?.let { c = it }; loaded = true } }
    LaunchedEffect(Unit) { runCatching { vm.voices() }.onSuccess { voices = it }.onFailure { vm.say(it.message ?: "Синтезатор речи недоступен") } }

    val refPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { uris: List<Uri> ->
        scope.launch {
            val paths = uris.mapNotNull { u -> runCatching { vm.importImage(u, "references") }.getOrNull() }
            c = c.copy(references = (c.references.lines().filter { it.isNotBlank() } + paths).joinToString("\n"))
        }
    }

    ScreenScaffold(if (id == 0L) "Новый персонаж" else c.name.ifBlank { "Персонаж" }, vm, actions = {
        if (id != 0L) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Удалить") }
    }) { pad ->
        if (!loaded) { FullCenter { CircularProgressIndicator() }; return@ScreenScaffold }
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard("Создать с ИИ") {
                Field("Опишите героя своими словами", aiText, { aiText = it }, minLines = 2)
                OutlinedButton(onClick = {
                    vm.characterFromText(aiText) { j ->
                        c = c.copy(
                            name = j.optString("name", c.name), ageRole = j.optString("ageRole"), appearance = j.optString("appearance"),
                            palette = j.optString("palette", c.palette), outfit = j.optString("outfit"), personality = j.optString("personality"),
                            habits = j.optString("habits"), speechStyle = j.optString("speechStyle"), expressions = j.optString("expressions"),
                            consistencyRules = j.optString("consistencyRules"),
                        )
                    }
                }) { Icon(Icons.Default.AutoAwesome, null); Text(" Заполнить карточку") }
            }
            SectionCard("Кто это") {
                Field("Имя", c.name, { c = c.copy(name = it) })
                Field("Возраст и роль (например: 6 лет, любопытный главный герой)", c.ageRole, { c = c.copy(ageRole = it) })
                Field("Характер", c.personality, { c = c.copy(personality = it) }, minLines = 2)
                Field("Привычки", c.habits, { c = c.copy(habits = it) })
                Field("Отношения с другими героями", c.relationships, { c = c.copy(relationships = it) }, minLines = 2)
            }
            SectionCard("Внешность (для стабильной генерации)") {
                Field("Внешность: тело, пропорции, лицо, глаза, причёска", c.appearance, { c = c.copy(appearance = it) }, minLines = 3)
                Field("Одежда", c.outfit, { c = c.copy(outfit = it) }, minLines = 2)
                Field("Цветовая палитра (#RRGGBB через запятую)", c.palette, { c = c.copy(palette = it) })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    palettePresets.forEach { p -> Card(Modifier.clickable { c = c.copy(palette = p) }) { Box(Modifier.padding(8.dp)) { PaletteDots(p) } } }
                }
                Field("Выражения лица", c.expressions, { c = c.copy(expressions = it) })
                Field("Неизменяемые правила (что нельзя менять от сцены к сцене)", c.consistencyRules, { c = c.copy(consistencyRules = it) }, minLines = 3)
                Text("Эти правила и описание добавляются в каждый запрос генерации кадра.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SectionCard("Референсы (разные ракурсы)") {
                val refs = c.references.lines().filter { it.isNotBlank() }
                if (refs.isEmpty()) Text("Добавьте 1–4 изображения героя. С моделью gpt-image-1 они передаются генератору как образец внешности.", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    refs.forEach { r ->
                        Box {
                            FileImage(r, Modifier.size(96.dp).clip(RoundedCornerShape(14.dp)))
                            IconButton(onClick = { c = c.copy(references = refs.filter { it != r }.joinToString("\n")) }, modifier = Modifier.align(Alignment.TopEnd).size(28.dp)) {
                                Icon(Icons.Default.Close, "Убрать")
                            }
                        }
                    }
                }
                OutlinedButton(onClick = { refPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Icon(Icons.Default.AddPhotoAlternate, null); Text(" Добавить") }
            }
            SectionCard("Голос и речь") {
                Field("Манера речи", c.speechStyle, { c = c.copy(speechStyle = it) })
                val vLabel = voices.firstOrNull { it.name == c.voiceName }?.label ?: if (c.voiceName.isBlank()) "Голос по умолчанию" else c.voiceName
                OutlinedButton(onClick = { voiceDialog = true }) { Icon(Icons.Default.RecordVoiceOver, null); Text(" $vLabel") }
                Text("Высота голоса: ${"%.2f".format(c.voicePitch)}")
                Slider(c.voicePitch, { c = c.copy(voicePitch = it) }, valueRange = 0.5f..2.0f)
                Text("Темп речи: ${"%.2f".format(c.voiceRate)}")
                Slider(c.voiceRate, { c = c.copy(voiceRate = it) }, valueRange = 0.5f..1.6f)
                OutlinedButton(onClick = {
                    val phrase = if (language == "en") "Hi! I'm ${c.name}. Let's go on an adventure!" else "Привет! Я ${c.name}. Отправимся в приключение?"
                    vm.speak(phrase, c.voiceName, c.voicePitch, c.voiceRate, language)
                }) { Icon(Icons.Default.PlayArrow, null); Text(" Прослушать") }
                Text("Используется синтезатор речи Android. Голоса реальных людей не клонируются.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = {
                if (c.name.isBlank()) { vm.say("Введите имя"); return@Button }
                vm.saveCharacter(c) { nav.back() }
            }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Сохранить персонажа") }
        }
    }

    if (voiceDialog) AlertDialog(onDismissRequest = { voiceDialog = false }, title = { Text("Голос") },
        text = {
            LazyColumn {
                item { TextButton(onClick = { c = c.copy(voiceName = ""); voiceDialog = false }) { Text("Голос по умолчанию для языка") } }
                if (voices.isEmpty()) item { Text("Голоса не найдены. Установите «Синтезатор речи Google» и скачайте русский/английский голос в настройках Android.") }
                items(voices) { v -> TextButton(onClick = { c = c.copy(voiceName = v.name); voiceDialog = false }) { Text(v.label) } }
            }
        }, confirmButton = { TextButton(onClick = { voiceDialog = false }) { Text("Закрыть") } })
    if (confirmDelete) ConfirmDelete("персонажа «${c.name}»", { vm.deleteCharacter(c); nav.back() }) { confirmDelete = false }
}

@Composable
fun LocationEditScreen(vm: StudioViewModel, seriesId: Long, id: Long) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var l by remember { mutableStateOf(LocationEntity(seriesId = seriesId, name = "")) }
    var loaded by remember { mutableStateOf(id == 0L) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(id) { if (id != 0L) { vm.getLocation(id)?.let { l = it }; loaded = true } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch { runCatching { vm.importImage(uri, "locations") }.onSuccess { l = l.copy(imagePath = it) } }
    }
    ScreenScaffold(if (id == 0L) "Новая локация" else l.name, vm, actions = {
        if (id != 0L) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Удалить") }
    }) { pad ->
        if (!loaded) { FullCenter { CircularProgressIndicator() }; return@ScreenScaffold }
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard("Локация") {
                Field("Название", l.name, { l = l.copy(name = it) })
                Field("Описание: что здесь есть, время суток, атмосфера", l.description, { l = l.copy(description = it) }, minLines = 4)
                Field("Цвета (небо, земля)", l.palette, { l = l.copy(palette = it) })
                PaletteDots(l.palette)
            }
            SectionCard("Изображение-референс") {
                FileImage(l.imagePath, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)))
                OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Выбрать изображение") }
            }
            Button(onClick = {
                if (l.name.isBlank()) { vm.say("Введите название"); return@Button }
                vm.saveLocation(l) { nav.back() }
            }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Сохранить") }
        }
    }
    if (confirmDelete) ConfirmDelete("локацию «${l.name}»", { vm.deleteLocation(l); nav.back() }) { confirmDelete = false }
}

@Composable
fun CharacterLibraryScreen(vm: StudioViewModel) {
    val nav = LocalNav.current
    val chars by vm.allCharacters.collectAsState(initial = emptyList())
    val series by vm.seriesList.collectAsState(initial = emptyList())
    ScreenScaffold("Библиотека персонажей", vm, root = true) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (chars.isEmpty()) item { EmptyState("Персонажей пока нет", "Персонажи создаются внутри сериала — вкладка «Персонажи».") }
            items(chars, key = { it.id }) { c ->
                Text(series.firstOrNull { it.id == c.seriesId }?.title ?: "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                CharacterCard(c) { nav.go("character/${c.seriesId}/${c.id}") }
            }
        }
    }
}

@Composable
fun LocationLibraryScreen(vm: StudioViewModel) {
    val nav = LocalNav.current
    val locs by vm.allLocations.collectAsState(initial = emptyList())
    val series by vm.seriesList.collectAsState(initial = emptyList())
    ScreenScaffold("Библиотека локаций", vm, root = true) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (locs.isEmpty()) item { EmptyState("Локаций пока нет", "Локации создаются внутри сериала — вкладка «Локации».") }
            items(locs, key = { it.id }) { l ->
                Text(series.firstOrNull { it.id == l.seriesId }?.title ?: "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                LocationCard(l) { nav.go("location/${l.seriesId}/${l.id}") }
            }
        }
    }
}
