package com.multiboom.studio.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.multiboom.studio.data.Scene
import com.multiboom.studio.ui.StudioViewModel
import com.multiboom.studio.ui.components.FileImage
import java.io.File

fun fileUri(ctx: Context, path: String) = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(path))

fun shareFile(ctx: Context, path: String, mime: String, pkg: String? = null) {
    val i = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, fileUri(ctx, path))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (pkg != null) setPackage(pkg)
    }
    try {
        ctx.startActivity(if (pkg != null) i else Intent.createChooser(i, "Отправить"))
    } catch (e: Exception) {
        if (pkg != null) ctx.startActivity(Intent.createChooser(i.setPackage(null), "Отправить"))
    }
}

/** Встроенный проигрыватель (системный VideoView). */
@Composable
fun VideoPlayerDialog(path: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoPath(path)
                        val mc = MediaController(ctx); mc.setAnchorView(this); setMediaController(mc)
                        setOnPreparedListener { start() }
                    }
                },
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )
}

/** Превью сцены: ИИ-кадр/фото или кадр простой анимации, отрисованный приложением. */
@Composable
fun ScenePreview(vm: StudioViewModel, scene: Scene, modifier: Modifier, fraction: Float = 0.5f) {
    if (scene.keyframePath != null && File(scene.keyframePath).exists()) {
        FileImage(scene.keyframePath, modifier)
        return
    }
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(scene, fraction) { bmp = runCatching { vm.previewFrame(scene.id, fraction) }.getOrNull() }
    Box(modifier.background(Color(0xFF1C1626)), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else CircularProgressIndicator()
    }
}
