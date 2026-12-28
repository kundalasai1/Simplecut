package com.simplecut.app.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.simplecut.app.data.Media
import com.simplecut.app.data.projectStore
import com.simplecut.app.media.VoiceRecorder
import com.simplecut.core.AudioTrack
import com.simplecut.core.Clip
import com.simplecut.core.History
import com.simplecut.core.Project
import com.simplecut.core.TextLayer
import com.simplecut.core.Timeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private companion object { const val MAX_TAKES = 6 }

    private val store = projectStore(app)
    private val recorder = VoiceRecorder(app)
    private var history: History<Project>? = null
    private var saveJob: Job? = null

    var project by mutableStateOf<Project?>(null)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var selectedClip by mutableStateOf<String?>(null)
    var selectedText by mutableStateOf<String?>(null)
    var selectedTrack by mutableStateOf<String?>(null) // "music" or a voice take id
    var openPanel by mutableStateOf<String?>(null)
    private var recordStartMs = 0L
    var missing by mutableStateOf<Set<String>>(emptySet())
        private set
    var message by mutableStateOf<String?>(null)
    var recording by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set

    fun open(id: String) {
        if (project?.id == id) return
        project = null; history = null; selectedClip = null; selectedText = null; selectedTrack = null; message = null
        viewModelScope.launch {
            val p = withContext(Dispatchers.IO) { store.load(id) }
            if (p == null) { message = "This project could not be opened"; return@launch }
            history = History(p)
            publish()
            checkMedia()
        }
    }

    private fun publish() {
        val h = history ?: return
        project = h.present; canUndo = h.canUndo; canRedo = h.canRedo
    }

    /** All edits go through here: undo history, then auto-save. */
    fun edit(key: String? = null, change: (Project) -> Project) {
        val h = history ?: return
        h.push(change(h.present), key)
        publish()
        autoSave()
    }

    fun editClip(key: String? = null, change: (Clip) -> Clip) {
        val id = selectedClip ?: return
        edit(key?.let { "$it:$id" }) { Timeline.update(it, id, change) }
    }

    fun seal() { history?.seal() }
    fun undo() { history?.undo(); publish(); autoSave(); checkMedia() }
    fun redo() { history?.redo(); publish(); autoSave(); checkMedia() }

    private fun autoSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(500)
            val p = project?.copy(updatedAt = System.currentTimeMillis()) ?: return@launch
            withContext(Dispatchers.IO) { runCatching { store.save(p) } }
                .onFailure { message = "Could not save: ${it.message}" }
        }
    }

    /** Saves immediately, for when the screen is leaving. */
    fun flush() {
        saveJob?.cancel()
        project?.let { p ->
            runCatching { store.save(p.copy(updatedAt = System.currentTimeMillis())) }
                .onFailure { message = "Could not save: ${it.message}" }
        }
    }

    /** Forgets the loaded copy, so reopening reads changes made on the home screen. */
    fun close() {
        flush()
        project = null
        history = null
    }

    fun checkMedia() {
        val p = project ?: return
        viewModelScope.launch {
            missing = withContext(Dispatchers.IO) {
                (p.clips.map { it.uri } + listOfNotNull(p.music?.uri) + p.voices.map { it.uri })
                    .distinct().filterNot { Media.canOpen(getApplication(), it) }.toSet()
            }
        }
    }

    fun addVideos(uris: List<Uri>) = viewModelScope.launch {
        busy = true
        val found = withContext(Dispatchers.IO) { uris.map { Media.read(getApplication(), it, needVideo = true) } }
        busy = false
        val clips = found.filterNotNull().map { Clip(UUID.randomUUID().toString(), it.uri, it.name, it.durationMs) }
        if (clips.isNotEmpty()) edit { it.copy(clips = it.clips + clips) }
        val failed = found.count { it == null }
        if (failed > 0) message = "$failed file(s) could not be imported"
    }

    fun relink(oldUri: String, uri: Uri) = viewModelScope.launch {
        val info = withContext(Dispatchers.IO) { Media.read(getApplication(), uri, needVideo = true) }
        if (info == null) { message = "That file cannot be used"; return@launch }
        edit { p ->
            p.copy(clips = p.clips.map {
                if (it.uri != oldUri) it
                else Timeline.sanitize(it.copy(uri = info.uri, name = info.name, sourceDurationMs = info.durationMs))
            })
        }
        checkMedia()
    }

    fun setMusic(uri: Uri) = viewModelScope.launch {
        val info = withContext(Dispatchers.IO) { Media.read(getApplication(), uri, needVideo = false) }
        if (info == null) { message = "That audio file cannot be used"; return@launch }
        edit { it.copy(music = AudioTrack("music", info.uri, info.name, info.durationMs)) }
        checkMedia()
    }

    fun addText(atMs: Long) {
        val p = project ?: return
        val start = atMs.coerceIn(0, maxOf(0, p.durationMs - 500))
        val layer = TextLayer(UUID.randomUUID().toString(), "Your text", start, minOf(start + 3000, p.durationMs))
        edit { it.copy(texts = it.texts + layer) }
        selectedText = layer.id
        selectedClip = null
        selectedTrack = null
    }

    fun editText(key: String? = null, change: (TextLayer) -> TextLayer) {
        val id = selectedText ?: return
        edit(key?.let { "$it:$id" }) { p -> p.copy(texts = p.texts.map { if (it.id == id) change(it) else it }) }
    }

    fun selectClip(id: String?) { selectedClip = id; selectedText = null; selectedTrack = null; openPanel = null }
    fun selectText(id: String?) { selectedText = id; selectedClip = null; selectedTrack = null; openPanel = null }
    fun selectTrack(id: String?) { selectedTrack = id; selectedClip = null; selectedText = null; openPanel = null }

    fun editTrack(id: String, key: String? = null, change: (AudioTrack) -> AudioTrack) =
        edit(key?.let { "$it:$id" }) { p ->
            if (id == "music") p.copy(music = p.music?.let(change))
            else p.copy(voices = p.voices.map { if (it.id == id) change(it) else it })
        }

    fun removeTrack(id: String) {
        edit { p ->
            if (id == "music") p.copy(music = null) else p.copy(voices = p.voices.filterNot { it.id == id })
        }
        selectedTrack = null
    }

    fun startRecording(atMs: Long): Boolean {
        val p = project ?: return false
        if (p.voices.size >= MAX_TAKES) {
            message = "Delete a voice take first (limit $MAX_TAKES)"
            return false
        }
        val file = File(store.dir(p.id), "voice-${System.currentTimeMillis()}.m4a")
        return runCatching { recorder.start(file) }
            .onSuccess { recording = true; recordStartMs = atMs; selectTrack(null) }
            .onFailure { message = "Microphone is not available" }
            .isSuccess
    }

    fun stopRecording() {
        if (!recorder.recording) return
        val file = recorder.stop()
        recording = false
        if (file == null) { message = "Recording was too short"; return }
        val info = Media.read(getApplication(), Uri.fromFile(file), needVideo = false)
        if (info == null) message = "Recording could not be read"
        else edit { p ->
            val take = AudioTrack(
                UUID.randomUUID().toString(), info.uri, "Voice ${p.voices.size + 1}", info.durationMs,
                startMs = recordStartMs,
            )
            p.copy(voices = p.voices + take)
        }
    }

    override fun onCleared() {
        stopRecording()
        flush()
    }
}
