package com.multiboom.studio.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.multiboom.studio.data.Scene
import com.multiboom.studio.data.VideoExport
import com.multiboom.studio.ui.LocalNav
import com.multiboom.studio.ui.ScreenScaffold
import com.multiboom.studio.ui.StudioViewModel
import com.multiboom.studio.ui.components.*
import com.multiboom.studio.ui.theme.BoomGreen
import com.multiboom.studio.ui.theme.BoomYellow

@Composable
fun YouTubeScreen(vm: StudioViewModel, videoId: Long) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var video by remember { mutableStateOf<VideoExport?>(null) }
    var scenes by remember { mutableStateOf<List<Scene>>(emptyList()) }
    var thumb by remember { mutableStateOf<String?>(null) }
    var thumbScene by remember { mutableStateOf<Scene?>(null) }
    var seriesTitle by remember { mutableStateOf("") }
    LaunchedEffect(videoId) {
        video = vm.getVideo(videoId)
        video?.let { v -> scenes = vm.episodeScenes(v.episodeId); thumbScene = scenes.firstOrNull { it.keyframePath != null } ?: scenes.firstOrNull(); seriesTitle = vm.getSeries(v.seriesId)?.title ?: "" }
    }
    val v = video
    val epFlow = remember(v?.episodeId) { if (v != null) vm.episode(v.episodeId) else kotlinx.coroutines.flow.flowOf(null) }
    val ep by epFlow.collectAsState(initial = null)

    ScreenScaffold("Публикация на YouTube", vm) { pad ->
        val e = ep
        if (v == null || e == null) { FullCenter { CircularProgressIndicator() }; return@ScreenScaffold }
        var title by remember(e.id) { mutableStateOf(e.ytTitle.ifBlank { "${seriesTitle} — ${e.title}".take(95) }) }
        var desc by remember(e.id) { mutableStateOf(e.ytDescription) }
        var tags by remember(e.id) { mutableStateOf(e.ytTags) }
        LaunchedEffect(e.ytTitle, e.ytDescription, e.ytTags) { if (e.ytTitle.isNotBlank()) title = e.ytTitle; if (e.ytDescription.isNotBlank()) desc = e.ytDescription; if (e.ytTags.isNotBlank()) tags = e.ytTags }

        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard("Видео") {
                Text(v.title); Text("${v.width}×${v.height} · ${formatDuration(v.durationSec)} · ${if (v.aspect == "9:16") "подходит для Shorts (до 3 мин)" else "обычный выпуск"}", style = MaterialTheme.typography.bodySmall)
            }
            SectionCard("Метаданные") {
                OutlinedButton(onClick = { vm.youtubeMeta(e) }, enabled = vm.llmReady) { Icon(Icons.Default.AutoAwesome, null); Text(" Сгенерировать название, описание, теги") }
                Field("Название (до 100 символов)", title, { title = it.take(100) })
                Field("Описание", desc, { desc = it }, minLines = 5)
                Field("Теги через запятую", tags, { tags = it })
                Text("Плейлист сериала: «$seriesTitle»", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(e.madeForKids, { vm.saveEpisode(e.copy(madeForKids = it)) })
                    Text("  Создано для детей")
                }
                Text("YouTube требует честно отмечать детский контент (правила COPPA). Для таких видео отключаются комментарии и персонализированная реклама. Проверьте актуальные требования в Творческой студии.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { vm.saveEpisode(e.copy(ytTitle = title, ytDescription = desc, ytTags = tags)); vm.say("Сохранено") }) { Text("Сохранить") }
            }
            SectionCard("Миниатюра 1280×720") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    scenes.take(12).forEach { s -> FilterChip(selected = thumbScene?.id == s.id, onClick = { thumbScene = s }, label = { Text("Сцена ${s.orderIndex + 1}") }) }
                }
                OutlinedButton(onClick = { vm.makeThumbnail(e.copy(ytTitle = title), thumbScene) { thumb = it } }) { Text("Создать миниатюру") }
                thumb?.let {
                    FileImage(it, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)))
                    TextButton(onClick = { shareFile(ctx, it, "image/jpeg") }) { Icon(Icons.Default.Share, null); Text(" Отправить / сохранить") }
                }
            }
            SectionCard("Субтитры") {
                Text("Файл .srt создан при сборке — загрузите его в YouTube как субтитры.", style = MaterialTheme.typography.bodySmall)
                v.subtitlesPath?.let { p -> TextButton(onClick = { shareFile(ctx, p, "application/x-subrip") }) { Icon(Icons.Default.Subtitles, null); Text(" Отправить .srt") } }
            }
            SectionCard("Загрузка") {
                Text("Сейчас: ручная загрузка через приложение YouTube. Ничего не публикуется автоматически.", color = BoomGreen)
                Text("1. Нажмите «Скопировать описание».\n2. «Открыть в YouTube» — выберите доступ «Ограниченный доступ» или «По ссылке» для проверки.\n3. Вставьте название и описание, отметьте «Для детей».\n4. Опубликуйте, когда проверите видео.", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString("$title\n\n$desc\n\n$tags")); vm.say("Скопировано") }) { Text("Скопировать описание") }
                    Button(onClick = { shareFile(ctx, v.path, "video/mp4", "com.google.android.youtube") }) { Icon(Icons.Default.SmartDisplay, null); Text(" Открыть в YouTube") }
                }
                HorizontalDivider()
                Text("Прямая загрузка через YouTube Data API (OAuth 2.0) — не реализована в этой версии.", color = BoomYellow)
                Text("Для неё нужен ваш OAuth-клиент в Google Cloud, включённый YouTube Data API v3 и проверка приложения Google (иначе видео из непроверенных приложений загружаются только как приватные). Метаданные, флаг «для детей» и приватность уже хранятся в проекте для этого шага.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
