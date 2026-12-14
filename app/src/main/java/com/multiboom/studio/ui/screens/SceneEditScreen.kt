package com.multiboom.studio.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.multiboom.studio.ai.SafetyFilter
import com.multiboom.studio.data.CharacterEntity
import com.multiboom.studio.data.DialogueLine
import com.multiboom.studio.data.Scene
import com.multiboom.studio.data.Transitions
import com.multiboom.studio.ui.LocalNav
import com.multiboom.studio.ui.ScreenScaffold
import com.multiboom.studio.ui.StudioViewModel
import com.multiboom.studio.ui.components.*
import com.multiboom.studio.ui.theme.BoomRed
import com.multiboom.studio.ui.theme.BoomYellow

private val cameras = listOf("общий план", "средний план", "крупный план", "наезд", "отъезд", "панорама")

@Composable
fun SceneEditScreen(vm: StudioViewModel, id: Long) {
    val nav = LocalNav.current
    val live by vm.scene(id).collectAsState(initial = null)
    var s by remember { mutableStateOf<Scene?>(null) }
    var lines by remember { mutableStateOf<List<DialogueLine>>(emptyList()) }
    var chars by remember { mutableStateOf<List<CharacterEntity>>(emptyList()) }
    var language by remember { mutableStateOf("ru") }
    var aspect by remember { mutableStateOf("16:9") }
    var previewAt by remember { mutableFloatStateOf(0.5f) }
    var regen by remember { mutableStateOf(false) }
    var confirmImage by remember { mutableStateOf(false) }
    var confirmClip by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var playClip by remember { mutableStateOf(false) }
    var pendingReload by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        val sc = vm.getScene(id) ?: return@LaunchedEffect
        s = sc
        lines = vm.getLines(id)
        val ep = vm.getEpisode(sc.episodeId)
        if (ep != null) {
            aspect = ep.aspect
            chars = vm.seriesCharacters(ep.seriesId)
            language = vm.getSeries(ep.seriesId)?.language ?: "ru"
        }
    }
    // Медиа (кадр/клип) обновляются фоновыми заданиями — подхватываем их, не теряя правки текста.
    LaunchedEffect(live) {
        val l = live ?: return@LaunchedEffect
        s = s?.copy(keyframePath = l.keyframePath, keyframeSource = l.keyframeSource, clipPath = l.clipPath, clipProvider = l.clipProvider, orderIndex = l.orderIndex)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? -> if (uri != null) s?.let { vm.setUserKeyframe(it, uri) } }

    val sc = s
    ScreenScaffold(sc?.let { "Сцена ${it.orderIndex + 1}" } ?: "Сцена", vm, actions = {
        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Удалить сцену") }
    }) { pad ->
        if (sc == null) { FullCenter { CircularProgressIndicator() }; return@ScreenScaffold }
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard("Предпросмотр") {
                ScenePreview(vm, sc, Modifier.fillMaxWidth().aspectRatio(if (aspect == "9:16") 9f / 16f else 16f / 9f).clip(RoundedCornerShape(14.dp)), previewAt)
                if (sc.keyframePath == null) {
                    Text("Момент сцены: ${(previewAt * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(previewAt, { previewAt = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) { SourceBadges(sc); Spacer(Modifier.width(8.dp)); sc.clipProvider?.let { Text("клип: $it", style = MaterialTheme.typography.bodySmall) } }
                Text("Ключевой кадр", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { confirmImage = true }, enabled = vm.imagesReady) { Icon(Icons.Default.AutoAwesome, null); Text(" ИИ-кадр") }
                    OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Icon(Icons.Default.Image, null); Text(" Своё") }
                    if (sc.keyframePath != null) TextButton(onClick = { vm.clearKeyframe(sc) }) { Text("Убрать") }
                }
                Text("Видео сцены (Runway image-to-video)", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { confirmClip = true }, enabled = vm.runwayReady && sc.keyframePath != null) { Icon(Icons.Default.Movie, null); Text(if (sc.clipPath == null) " Сгенерировать" else " Перегенерировать") }
                    if (sc.clipPath != null) {
                        TextButton(onClick = { playClip = true }) { Text("Смотреть") }
                        TextButton(onClick = { vm.clearClip(sc) }) { Text("Убрать") }
                    }
                }
                if (!vm.runwayReady) Text("Runway не подключён — сцена будет собрана из кадра с движением камеры или простой анимацией.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (sc.keyframePath == null) Text("Для видео нужен ключевой кадр (ИИ или своё изображение).", style = MaterialTheme.typography.bodySmall, color = BoomYellow)
            }
            SectionCard("Действие") {
                Field("Название сцены", sc.title, { s = sc.copy(title = it) })
                Field("Что происходит в кадре", sc.action, { s = sc.copy(action = it) }, minLines = 3)
                Field("Локация", sc.locationName, { s = sc.copy(locationName = it) })
                Field("Герои в кадре (через запятую)", sc.characters, { s = sc.copy(characters = it) })
                if (chars.isNotEmpty()) ChoiceRow(chars.map { it.name to "+ ${it.name}" }, "") { n ->
                    val cur = sc.characters.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    if (n !in cur) s = sc.copy(characters = (cur + n).joinToString(", "))
                }
                Field("Эмоция сцены", sc.emotion, { s = sc.copy(emotion = it) })
                Text("Камера")
                ChoiceRow(cameras.map { it to it }, sc.camera) { s = sc.copy(camera = it) }
                Text("Длительность: ${"%.1f".format(sc.durationSec)} с")
                Slider(sc.durationSec, { s = sc.copy(durationSec = (it * 2).toInt() / 2f) }, valueRange = 2f..30f)
                Text("Переход")
                ChoiceRow(Transitions.all, sc.transition) { s = sc.copy(transition = it) }
                Field("Звуковой эффект (звон, прыжок, хлопок, шаги, свист)", sc.sfx, { s = sc.copy(sfx = it) })
            }
            SectionCard("Реплики") {
                val speakers = listOf("Рассказчик") + chars.map { it.name }
                lines.forEachIndexed { i, l ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ChoiceRow(speakers.map { it to it }, l.speaker) { sp -> lines = lines.toMutableList().also { it[i] = l.copy(speaker = sp) } }
                            Field("Текст", l.text, { t -> lines = lines.toMutableList().also { it[i] = l.copy(text = t) } }, minLines = 2)
                            Field("Эмоция (радость, удивление, грусть…)", l.emotion, { t -> lines = lines.toMutableList().also { it[i] = l.copy(emotion = t) } })
                            Row {
                                TextButton(onClick = { vm.speakLine(l, chars, language) }, enabled = l.text.isNotBlank()) { Icon(Icons.Default.PlayArrow, null); Text("Прослушать") }
                                TextButton(onClick = { lines = lines.filterIndexed { j, _ -> j != i } }) { Icon(Icons.Default.Delete, null); Text("Удалить") }
                            }
                        }
                    }
                }
                OutlinedButton(onClick = { lines = lines + DialogueLine(sceneId = sc.id, orderIndex = lines.size, speaker = chars.firstOrNull()?.name ?: "Рассказчик", text = "") }) {
                    Icon(Icons.Default.Add, null); Text(" Реплика")
                }
            }
            val report = SafetyFilter.check(sc.action + " " + lines.joinToString(" ") { it.text })
            if (report.hasWarnings) Text(report.describe(), color = BoomRed)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.saveSceneWithLines(sc, lines) }, modifier = Modifier.weight(1f).height(52.dp)) { Text("Сохранить") }
                OutlinedButton(onClick = { regen = true }, enabled = vm.llmReady, modifier = Modifier.height(52.dp)) { Icon(Icons.Default.Refresh, null); Text(" ИИ") }
            }
        }
    }

    if (regen && sc != null) {
        var wish by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { regen = false }, title = { Text("Перегенерировать сцену") },
            text = { Column { Text("ИИ перепишет только эту сцену (действие и реплики). Видеоклип будет сброшен."); Field("Пожелание", wish, { wish = it }, minLines = 2); Text("≈ $${"%.4f".format(vm.estimateScriptUsd(30))}", color = BoomYellow) } },
            confirmButton = { TextButton(onClick = { regen = false; pendingReload = true; vm.regenerateScene(sc, wish) }) { Text("Переписать") } },
            dismissButton = { TextButton(onClick = { regen = false }) { Text("Отмена") } })
    }
    // после перегенерации перечитываем текст сцены
    LaunchedEffect(vm.busy, pendingReload) {
        if (pendingReload && vm.busy == null) { vm.getScene(id)?.let { s = it }; lines = vm.getLines(id); pendingReload = false }
    }
    if (confirmImage && sc != null) CostConfirmDialog("Создать ИИ-кадр?", "Модель ${vm.settings.imageModel}. Описание героев и правила внешности подставляются автоматически.", vm.estimateImageUsd(1),
        { confirmImage = false; vm.saveSceneWithLines(sc, lines) { vm.startSceneImage(sc) } }, { confirmImage = false })
    if (confirmClip && sc != null) CostConfirmDialog("Сгенерировать видео ${vm.clipSeconds(sc)} с?", "Runway ${vm.settings.runwayModel}, из ключевого кадра. Синхронизации губ нет.", vm.estimateClipUsd(sc),
        { confirmClip = false; vm.saveSceneWithLines(sc, lines) { vm.startSceneVideo(sc) } }, { confirmClip = false })
    if (confirmDelete && sc != null) ConfirmDelete("сцену", { vm.deleteScene(sc); nav.back() }) { confirmDelete = false }
    if (playClip) sc?.clipPath?.let { VideoPlayerDialog(it) { playClip = false } }
}
