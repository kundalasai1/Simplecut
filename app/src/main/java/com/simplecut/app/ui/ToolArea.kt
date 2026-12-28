package com.simplecut.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.simplecut.app.media.PreviewController
import com.simplecut.core.Clip
import com.simplecut.core.FadeStyle
import com.simplecut.core.Filter
import com.simplecut.core.Fx
import com.simplecut.core.Transition
import com.simplecut.core.Project
import com.simplecut.core.TextLayer
import com.simplecut.core.Timeline
import java.util.UUID

/** Bottom toolbar. It shows only the controls that apply to the current selection. */
@Composable
fun ToolArea(
    project: Project,
    preview: PreviewController,
    vm: EditorViewModel,
    addVideo: () -> Unit,
    addMusic: () -> Unit,
    toggleRecording: () -> Unit,
) {
    val clip = project.clips.firstOrNull { it.id == vm.selectedClip }
    val text = project.texts.firstOrNull { it.id == vm.selectedText }
    val track = (listOfNotNull(project.music) + project.voices).firstOrNull { it.id == vm.selectedTrack }
    val panel = vm.openPanel
    val haptic = LocalHapticFeedback.current

    fun toggle(name: String) { vm.openPanel = if (panel == name) null else name }

    Column(Modifier.fillMaxWidth()) {
        if (vm.recording) {
            Button(toggleRecording, Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 56.dp)) { Text("■  Stop recording") }
            return@Column
        }
        Box(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Column {
                when {
                    text != null -> TextPanel(text, project.durationMs, vm)
                    clip != null -> ClipPanel(panel, clip, project.clips.first().id == clip.id, vm)
                    track != null -> {
                        Text(track.name, color = MaterialTheme.colorScheme.outline, maxLines = 1)
                        Control("Volume", track.volume, 0f..2f, vm) { v -> vm.editTrack(track.id, "v") { it.copy(volume = v) } }
                        val length = track.playMs(project.durationMs)
                        Text("Volume envelope")
                        EnvelopeEditor(
                            track.envelope, 0, maxOf(1, length),
                            onChange = { points -> vm.editTrack(track.id, "env") { it.copy(envelope = points) } },
                            onDone = vm::seal,
                        )
                        Control("Fade in (s)", track.fadeInMs / 1000f, 0f..5f, vm) { v -> vm.editTrack(track.id, "i") { it.copy(fadeInMs = (v * 1000).toLong()) } }
                        Control("Fade out (s)", track.fadeOutMs / 1000f, 0f..5f, vm) { v -> vm.editTrack(track.id, "o") { it.copy(fadeOutMs = (v * 1000).toLong()) } }
                        Control("Starts at (s)", track.startMs / 1000f, 0f..maxOf(0.1f, project.durationMs / 1000f), vm) { v -> vm.editTrack(track.id, "at") { it.copy(startMs = (v * 1000).toLong()) } }
                        Control("Skip (s)", track.trimStartMs / 1000f, 0f..(track.sourceDurationMs / 1000f), vm) { v -> vm.editTrack(track.id, "s") { it.copy(trimStartMs = (v * 1000).toLong()) } }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(4.dp)) {
            if (clip != null) {
                Tool("Done") { vm.selectClip(null) }
                Tool("Trim") { toggle("Trim") }
                Tool("Split") {
                    preview.pause()
                    val before = project.clips.size
                    vm.edit { Timeline.split(it, preview.positionMs, UUID.randomUUID().toString()) }
                    if (vm.project?.clips?.size != before) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    else vm.message = "Move the playhead inside a clip to split it"
                }
                Tool("Transition") { toggle("Transition") }
                Tool("Effects") { toggle("Effects") }
                Tool("Fade") { toggle("Fade") }
                Tool("Volume") { toggle("Volume") }
                Tool("Speed") { toggle("Speed") }
                Tool("Filters") { toggle("Filters") }
                Tool("Adjust") { toggle("Adjust") }
                Tool("Crop") { toggle("Crop") }
                Tool("Rotate") { vm.editClip { it.copy(rotation = it.rotation + 90) } }
                Tool("Flip") { vm.editClip { it.copy(flip = !it.flip) } }
                Tool("Copy") { vm.edit { Timeline.duplicate(it, clip.id, UUID.randomUUID().toString()) } }
                Tool("Move left") { vm.edit { Timeline.move(it, clip.id, -1) } }
                Tool("Move right") { vm.edit { Timeline.move(it, clip.id, 1) } }
                Tool("Delete") { vm.edit { Timeline.delete(it, clip.id) }; vm.selectClip(null) }
            } else if (text != null) {
                Tool("Done") { vm.selectText(null) }
                Tool("Delete") {
                    vm.edit { p -> p.copy(texts = p.texts.filterNot { it.id == text.id }) }
                    vm.selectText(null)
                }
            } else if (track != null) {
                Tool("Done") { vm.selectTrack(null) }
                Tool("Delete") { vm.removeTrack(track.id) }
            } else {
                val current = Timeline.clipAt(project, preview.positionMs)?.clip?.id
                Tool("Add video", onClick = addVideo)
                Tool("Edit") { vm.selectClip(current) }
                Tool("Effects", enabled = current != null) { preview.pause(); vm.selectClip(current); vm.openPanel = "Effects" }
                Tool("Text", enabled = current != null) { preview.pause(); vm.addText(preview.positionMs) }
                Tool("Music") { if (project.music == null) addMusic() else { preview.pause(); vm.selectTrack("music") } }
                Tool("Voice over", enabled = current != null, onClick = toggleRecording)
            }
        }
    }
}

@Composable
private fun Tool(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick, enabled = enabled, modifier = Modifier.heightIn(min = 52.dp)) { Text(label) }
}

@Composable
private fun <T> Chips(items: List<T>, selected: T, label: (T) -> String, pick: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { FilterChip(it == selected, { pick(it) }, { Text(label(it)) }) }
    }
}

@Composable
private fun Control(label: String, value: Float, range: ClosedFloatingPointRange<Float>, vm: EditorViewModel, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label ${"%.2f".format(value)}", Modifier.weight(0.4f))
        Slider(value, onChange, valueRange = range, onValueChangeFinished = vm::seal, modifier = Modifier.weight(0.6f))
    }
}

@Composable
private fun ClipPanel(panel: String?, clip: Clip, isFirst: Boolean, vm: EditorViewModel) {
    when (panel) {
        "Trim" -> {
            // Applied when the finger lifts, so the preview is not reloaded on every movement.
            var range by remember(clip.id, clip.trimStartMs, clip.trimEndMs) {
                mutableStateOf(clip.trimStartMs.toFloat()..clip.trimEndMs.toFloat())
            }
            Text("Keep ${formatTime(range.start.toLong())} to ${formatTime(range.endInclusive.toLong())}")
            RangeSlider(
                range, { range = it }, valueRange = 0f..clip.sourceDurationMs.toFloat(),
                onValueChangeFinished = {
                    vm.editClip { it.copy(trimStartMs = range.start.toLong(), trimEndMs = range.endInclusive.toLong()) }
                },
            )
        }
        "Speed" -> Chips(listOf(0.25f, 0.5f, 1f, 1.5f, 2f, 3f, 4f), clip.speed, { "${it}x" }) { s ->
            vm.editClip { it.copy(speed = s) }
        }
        "Volume" -> {
            Control("Volume", clip.volume, 0f..2f, vm) { v -> vm.editClip("volume") { it.copy(volume = v) } }
            Text("Volume envelope")
            EnvelopeEditor(
                clip.envelope, clip.trimStartMs, clip.trimEndMs,
                onChange = { points -> vm.editClip("env") { it.copy(envelope = points) } },
                onDone = vm::seal,
            )
            TextButton({ vm.editClip { it.copy(volume = if (it.volume > 0f) 0f else 1f) } }) {
                Text(if (clip.volume > 0f) "Mute" else "Unmute")
            }
        }
        "Effects" -> {
            Chips(Fx.values().toList(), clip.fx, { it.label }) { f -> vm.editClip { it.copy(fx = f) } }
            if (clip.fx != Fx.NONE && clip.fx != Fx.MIRROR) {
                Control("Strength", clip.fxAmount, 0.1f..1f, vm) { v -> vm.editClip("fx") { it.copy(fxAmount = v) } }
            }
        }
        "Crop" -> {
            Control("Zoom", clip.zoom, 1f..3f, vm) { v -> vm.editClip("zoom") { it.copy(zoom = v) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Fill the canvas  ")
                Switch(clip.fill, { f -> vm.editClip { it.copy(fill = f) } })
            }
        }
        "Filters" -> Chips(Filter.values().toList(), clip.filter, { it.label }) { f -> vm.editClip { it.copy(filter = f) } }
        "Adjust" -> {
            val a = clip.adjust
            Control("Brightness", a.brightness, -1f..1f, vm) { v -> vm.editClip("b") { it.copy(adjust = it.adjust.copy(brightness = v)) } }
            Control("Contrast", a.contrast, -1f..1f, vm) { v -> vm.editClip("c") { it.copy(adjust = it.adjust.copy(contrast = v)) } }
            Control("Saturation", a.saturation, -1f..1f, vm) { v -> vm.editClip("s") { it.copy(adjust = it.adjust.copy(saturation = v)) } }
            Control("Warmth", a.temperature, -1f..1f, vm) { v -> vm.editClip("t") { it.copy(adjust = it.adjust.copy(temperature = v)) } }
        }
        "Fade" -> {
            Text("Picture fades in from")
            Chips(FadeStyle.values().toList(), clip.fadeIn, { it.label }) { f -> vm.editClip { it.copy(fadeIn = f) } }
            Text("Picture fades out to")
            Chips(FadeStyle.values().toList(), clip.fadeOut, { it.label }) { f -> vm.editClip { it.copy(fadeOut = f) } }
            Control("Seconds", clip.fadeMs / 1000f, 0.2f..2f, vm) { v -> vm.editClip("fade") { it.copy(fadeMs = (v * 1000).toLong()) } }
            Control("Sound in (s)", clip.audioFadeInMs / 1000f, 0f..5f, vm) { v -> vm.editClip("ain") { it.copy(audioFadeInMs = (v * 1000).toLong()) } }
            Control("Sound out (s)", clip.audioFadeOutMs / 1000f, 0f..5f, vm) { v -> vm.editClip("aout") { it.copy(audioFadeOutMs = (v * 1000).toLong()) } }
        }
        "Transition" -> if (isFirst) {
            Text("A transition needs a clip before this one.")
        } else {
            Text("From the previous clip")
            Chips(Transition.values().toList(), clip.transition, { it.label }) { t -> vm.editClip { it.copy(transition = t) } }
            if (clip.transition != Transition.NONE) {
                Control("Seconds", clip.transitionMs / 1000f, 0.2f..2f, vm) { v -> vm.editClip("tr") { it.copy(transitionMs = (v * 1000).toLong()) } }
            }
        }
    }
}

@Composable
private fun TextPanel(t: TextLayer, durationMs: Long, vm: EditorViewModel) {
    OutlinedTextField(t.text, { s -> vm.editText("text") { it.copy(text = s) } }, Modifier.fillMaxWidth(), label = { Text("Text") })
    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(0xFFFFFFFF, 0xFF000000, 0xFFFFD60A, 0xFFFF453A, 0xFF32D74B, 0xFF0A84FF).forEach { c ->
            Box(Modifier.size(32.dp).clip(CircleShape).background(Color(c)).clickable { vm.editText { it.copy(color = c.toInt()) } })
        }
    }
    Control("Size", t.size, 0.02f..0.15f, vm) { v -> vm.editText("size") { it.copy(size = v) } }
    Control("Across", t.x, 0f..1f, vm) { v -> vm.editText("x") { it.copy(x = v) } }
    Control("Down", t.y, 0f..1f, vm) { v -> vm.editText("y") { it.copy(y = v) } }
    val max = durationMs / 1000f
    if (max > 0.2f) {
        Control("Starts", t.startMs / 1000f, 0f..max, vm) { v ->
            vm.editText("start") { val s = (v * 1000).toLong(); it.copy(startMs = s, endMs = maxOf(it.endMs, s + 200)) }
        }
        Control("Ends", t.endMs / 1000f, 0f..max, vm) { v ->
            vm.editText("end") { val e = (v * 1000).toLong(); it.copy(endMs = e, startMs = minOf(it.startMs, maxOf(0, e - 200))) }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Background  ")
        Switch(t.background, { b -> vm.editText { it.copy(background = b) } })
        Text("   Fade  ")
        Switch(t.fade, { f -> vm.editText { it.copy(fade = f) } })
    }
}
