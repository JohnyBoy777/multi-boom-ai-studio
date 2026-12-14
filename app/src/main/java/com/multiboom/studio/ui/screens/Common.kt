package com.multiboom.studio.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun <T> ChoiceRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (v, label) -> FilterChip(selected = v == selected, onClick = { onSelect(v) }, label = { Text(label) }) }
    }
}

@Composable
fun ConfirmDelete(what: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Удалить $what?") },
        text = { Text("Это действие нельзя отменить.") },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text("Удалить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

fun formatDate(ms: Long): String = SimpleDateFormat("d MMMM yyyy", Locale("ru")).format(Date(ms))
fun formatDateTime(ms: Long): String = SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date(ms))
fun formatDuration(sec: Float): String { val s = sec.toInt(); return "%d:%02d".format(s / 60, s % 60) }

fun statusLabel(s: String) = when (s) { "IDEA" -> "Идея"; "SCRIPT" -> "Сценарий"; "STORYBOARD" -> "Раскадровка"; "RENDERED" -> "Собрано"; else -> s }
