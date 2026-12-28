@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.simplecut.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.ui.PlayerView
import com.simplecut.app.R
import com.simplecut.app.media.PreviewController
import com.simplecut.app.media.heldFrame
import com.simplecut.app.media.textBitmap
import com.simplecut.core.Project
import com.simplecut.core.Render
import com.simplecut.core.Transition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun EditorScreen(id: String, onBack: () -> Unit, vm: EditorViewModel = viewModel()) {
    val context = LocalContext.current
    val preview = remember { PreviewController(context) }
    var exporting by remember { mutableStateOf(false) }
    LaunchedEffect(id) { vm.open(id) }
    DisposableEffect(Unit) {
        onDispose { vm.stopRecording(); vm.close(); preview.release() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { preview.pause(); vm.stopRecording(); vm.flush() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.checkMedia() }
    BackHandler(onBack = onBack)

    val project = vm.project?.takeIf { it.id == id }
    if (project == null) {
        Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            val m = vm.message
            if (m == null) CircularProgressIndicator() else { Text(m); TextButton(onBack) { Text("Back") } }
        }
        return
    }

    // Dissolves need the previous clip's last frame, read in the background.
    val dissolves = (1 until project.clips.size)
        .filter { project.clips[it].transition == Transition.DISSOLVE }
        .map { project.clips[it].id to project.clips[it - 1] }
    val held by produceState(emptyMap<String, android.graphics.Bitmap>(), dissolves, project.aspect) {
        val (w, h) = project.aspect.size(PreviewController.PREVIEW_SHORT_SIDE)
        value = withContext(Dispatchers.IO) {
            buildMap { dissolves.forEach { (id, prev) -> heldFrame(context, prev, w, h)?.let { put(id, it) } } }
        }
    }
    LaunchedEffect(project, held) { preview.setProject(project, held) }
    LaunchedEffect(preview.playing) {
        preview.silent = vm.recording
        while (preview.playing) { preview.tick(); delay(33) }
        // Recording ends with the video.
        if (vm.recording) { preview.silent = false; vm.stopRecording() }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) vm.addVideos(it)
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.setMusic(it)
    }
    var relinkFrom by remember { mutableStateOf("") }
    val relinkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.relink(relinkFrom, it)
    }
    fun record() {
        preview.pause()
        val from = if (preview.positionMs >= project.durationMs - 200) 0L else preview.positionMs
        if (vm.startRecording(from)) {
            preview.seekTo(from); preview.silent = true; preview.play()
        }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) record() else vm.message = "Allow the microphone to record a voice-over"
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onBack) { Text("‹ Back") }
            Text(project.name, Modifier.weight(1f), maxLines = 1, fontWeight = FontWeight.SemiBold)
            TextButton({ preview.pause(); vm.undo() }, enabled = vm.canUndo) { Text("Undo") }
            TextButton({ preview.pause(); vm.redo() }, enabled = vm.canRedo) { Text("Redo") }
            Button(
                {
                    preview.pause()
                    if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    exporting = true
                },
                enabled = project.clips.isNotEmpty() && vm.missing.isEmpty(),
                modifier = Modifier.padding(end = 8.dp),
            ) { Text("Export") }
        }

        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black), Alignment.Center) {
            if (project.clips.isEmpty()) {
                Button({ videoPicker.launch(arrayOf("video/*")) }) { Text("+ Add videos") }
            } else {
                Preview(project, preview)
            }
            if (vm.busy) CircularProgressIndicator()
        }

        val brokenClip = project.clips.firstOrNull { it.uri in vm.missing }
        if (brokenClip != null) {
            TextButton({ relinkFrom = brokenClip.uri; relinkPicker.launch(arrayOf("video/*")) }) {
                Text("Missing file: ${brokenClip.name}. Tap to locate it.", color = MaterialTheme.colorScheme.error)
            }
        }
        (vm.message ?: preview.error)?.let { m ->
            TextButton({ vm.message = null }) { Text(m, color = MaterialTheme.colorScheme.error) }
        }

        Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
            TextButton({ preview.pause(); preview.seekTo(preview.positionMs - 33) }) { Text("‹ Frame") }
            Button({ if (preview.playing) preview.pause() else preview.play() }, enabled = !vm.recording) {
                Text(if (preview.playing) "Pause" else "Play")
            }
            TextButton({ preview.pause(); preview.seekTo(preview.positionMs + 33) }) { Text("Frame ›") }
            Text("${formatTime(preview.positionMs)} / ${formatTime(project.durationMs)}")
        }

        TimelineView(project, preview, vm)

        ToolArea(
            project, preview, vm,
            addVideo = { preview.pause(); videoPicker.launch(arrayOf("video/*")) },
            addMusic = { preview.pause(); audioPicker.launch(arrayOf("audio/*")) },
            toggleRecording = {
                when {
                    vm.recording -> { preview.silent = false; vm.stopRecording(); preview.pause() }
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED -> record()
                    else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
        )
    }

    if (exporting) ExportSheet(project, onDismiss = { exporting = false })
}

@Composable
private fun Preview(project: Project, preview: PreviewController) {
    val (cw, ch) = project.aspect.size(PreviewController.PREVIEW_SHORT_SIDE)
    BoxWithConstraints(Modifier.padding(4.dp).aspectRatio(cw.toFloat() / ch)) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val scale = h.toFloat() / ch
        AndroidView(
            factory = {
                (LayoutInflater.from(it).inflate(R.layout.player_view, null) as PlayerView)
                    .apply { player = preview.player }
            },
            modifier = Modifier.fillMaxSize(),
        )
        val t = preview.positionMs
        val density = LocalDensity.current
        project.texts.forEach { layer ->
            val alpha = Render.textAlpha(layer, t)
            if (alpha > 0f) {
                val bitmap = remember(layer, cw, ch) { textBitmap(layer, cw, ch) }
                val bw = bitmap.width * scale
                val bh = bitmap.height * scale
                Image(
                    bitmap.asImageBitmap(), layer.text, alpha = alpha, contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .offset { IntOffset((layer.x * w - bw / 2).roundToInt(), (layer.y * h - bh / 2).roundToInt()) }
                        .size(with(density) { bw.toDp() }, with(density) { bh.toDp() }),
                )
            }
        }
    }
}
