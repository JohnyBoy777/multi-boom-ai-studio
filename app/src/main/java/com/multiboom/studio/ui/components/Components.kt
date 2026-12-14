package com.multiboom.studio.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.multiboom.studio.data.GenerationJob
import com.multiboom.studio.ui.theme.BoomGradient
import com.multiboom.studio.ui.theme.BoomGreen
import com.multiboom.studio.ui.theme.BoomRed
import com.multiboom.studio.ui.theme.BoomYellow
import com.multiboom.studio.work.JobTypes
import java.io.File

@Composable
fun SectionCard(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, minLines: Int = 1, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        minLines = minLines, modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
    )
}

@Composable
fun Chip(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.18f), shape = RoundedCornerShape(50)) {
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

@Composable
fun FileImage(path: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val f = path?.let { File(it) }?.takeIf { it.exists() }
    if (f != null) {
        AsyncImage(model = f, contentDescription = null, contentScale = contentScale, modifier = modifier)
    } else {
        Box(modifier.background(BoomGradient), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Image, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(32.dp))
        }
    }
}

@Composable
fun EmptyState(title: String, text: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(BoomGradient))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action()
    }
}

@Composable
fun JobRow(job: GenerationJob, actions: @Composable () -> Unit = {}) {
    val color = when (job.status) { "DONE" -> BoomGreen; "FAILED" -> BoomRed; "RUNNING" -> BoomYellow; else -> MaterialTheme.colorScheme.onSurfaceVariant }
    val statusText = when (job.status) { "DONE" -> "Готово"; "FAILED" -> "Ошибка"; "RUNNING" -> "Идёт"; "QUEUED" -> "В очереди"; "CANCELLED" -> "Отменено"; else -> job.status }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(JobTypes.label(job.type), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Chip(statusText, color)
        }
        if (job.status == "RUNNING" || job.status == "QUEUED") {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { job.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)))
        }
        Text(job.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        job.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = BoomRed) }
        actions()
    }
}

/** Подтверждение платной операции с ориентировочной стоимостью. */
@Composable
fun CostConfirmDialog(title: String, details: String, usd: Double, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(details)
                Text("Ориентировочная стоимость: ≈ $${"%.3f".format(usd)}", fontWeight = FontWeight.Bold, color = BoomYellow)
                Text("Оплата списывается с вашей учётной записи у сервиса. Точная сумма — в кабинете сервиса.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Запустить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
fun InfoDialog(title: String, text: String, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Понятно") } })
}

@Composable
fun GradientHeader(title: String, subtitle: String) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(BoomGradient).padding(20.dp)) {
        Column {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Spacer(Modifier.width(4.dp))
            Text(subtitle, color = Color.White.copy(alpha = 0.9f))
        }
    }
}

@Composable
fun FullCenter(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}
