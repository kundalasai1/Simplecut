package com.simplecut.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplecut.app.media.PreviewController
import com.simplecut.core.Project
import com.simplecut.core.Timeline
import com.simplecut.core.Transition
import kotlin.math.roundToInt

@Composable
fun TimelineView(project: Project, preview: PreviewController, vm: EditorViewModel) {
    var dpPerSecond by remember { mutableFloatStateOf(48f) }
    val density = LocalDensity.current
    val pxPerMs = with(density) { dpPerSecond.dp.toPx() } / 1000f
    val scroll = rememberScrollState()
    val dragged by scroll.interactionSource.collectIsDraggedAsState()
    var byUser by remember { mutableStateOf(false) }

    // The playhead stays in the middle: scrolling seeks, and playing scrolls.
    LaunchedEffect(dragged) { if (dragged) { byUser = true; preview.pause() } }
    LaunchedEffect(scroll.value) { if (byUser) preview.seekTo((scroll.value / pxPerMs).toLong()) }
    LaunchedEffect(dragged, scroll.isScrollInProgress) { if (!dragged && !scroll.isScrollInProgress) byUser = false }
    LaunchedEffect(preview.positionMs, pxPerMs, scroll.maxValue) {
        if (!byUser) scroll.scrollTo((preview.positionMs * pxPerMs).roundToInt())
    }

    fun width(ms: Long): Dp = (ms / 1000f * dpPerSecond).dp

    BoxWithConstraints(
        Modifier.fillMaxWidth().height(150.dp).pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed } >= 2) {
                        dpPerSecond = (dpPerSecond * event.calculateZoom()).coerceIn(8f, 240f)
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }
    ) {
        val half = maxWidth / 2
        Row(Modifier.fillMaxSize().horizontalScroll(scroll).padding(horizontal = half)) {
            Column(Modifier.width(width(project.durationMs))) {
                Box(Modifier.height(64.dp)) {
                Row(Modifier.fillMaxSize()) {
                    project.clips.forEach { c ->
                        key(c.id) {
                            val selected = vm.selectedClip == c.id
                            Box(
                                Modifier.width(width(c.durationMs)).fillMaxHeight().padding(horizontal = 1.dp)
                                    .clip(RoundedCornerShape(8.dp)).background(Color(0xFF34344A))
                                    .border(if (selected) 3.dp else 0.dp, if (selected) Color.White else Color.Transparent, RoundedCornerShape(8.dp))
                                    .clickable { vm.selectClip(if (selected) null else c.id) }
                            ) {
                                rememberThumbnail(c.uri, c.trimStartMs)?.let {
                                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.8f)
                                }
                                Text(c.name, Modifier.align(Alignment.BottomStart).padding(4.dp), fontSize = 10.sp, maxLines = 1)
                            }
                        }
                    }
                }
                // A button on every cut opens its transition.
                project.clips.drop(1).forEach { c ->
                    val set = c.transition != Transition.NONE
                    Box(
                        Modifier.align(Alignment.CenterStart)
                            .offset(x = width(Timeline.startOf(project, c.id)) - 13.dp)
                            .width(26.dp).height(26.dp).clip(RoundedCornerShape(6.dp))
                            .background(if (set) MaterialTheme.colorScheme.primary else Color.White)
                            .clickable { preview.pause(); vm.selectClip(c.id); vm.openPanel = "Transition" },
                        Alignment.Center,
                    ) { Text(if (set) "◆" else "+", color = if (set) Color.White else Color.Black) }
                }
                }
                Box(Modifier.fillMaxWidth().height(34.dp).padding(top = 4.dp)) {
                    project.texts.forEach { t ->
                        Bar(t.text, width(t.startMs), width(t.endMs - t.startMs), Color(0xFF8B6CFF), vm.selectedText == t.id) {
                            vm.selectText(t.id); preview.pause(); preview.seekTo(t.startMs)
                        }
                    }
                }
                listOf(listOfNotNull(project.music) to Color(0xFF1F8A70), project.voices to Color(0xFFB5652B))
                    .forEach { (tracks, color) ->
                        Box(Modifier.fillMaxWidth().height(24.dp).padding(top = 3.dp)) {
                            tracks.forEach { t ->
                                Bar(t.name, width(t.startMs), width(t.playMs(project.durationMs)), color, vm.selectedTrack == t.id) {
                                    preview.pause(); vm.selectTrack(t.id)
                                }
                            }
                        }
                    }
            }
        }
        Box(Modifier.align(Alignment.Center).width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
    }
}

@Composable
private fun Bar(label: String, x: Dp, width: Dp, color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.offset(x = x).width(width).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(color)
            .border(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick),
        Alignment.CenterStart,
    ) { Text(label, Modifier.padding(horizontal = 6.dp), fontSize = 10.sp, maxLines = 1) }
}
