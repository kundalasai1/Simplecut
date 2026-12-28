@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.simplecut.app.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.simplecut.core.AudioTrack
import com.simplecut.core.Project
import com.simplecut.core.Render
import com.simplecut.core.Timeline
import kotlin.math.abs

/**
 * Clip time for the preview. The first frame drawn after a seek is taken to be at the seek target,
 * which keeps effects in step however the player numbers its frames.
 */
private class PreviewClock(private val speed: Float) {
    @Volatile private var baseMs = 0L
    @Volatile private var firstUs = Long.MIN_VALUE

    fun reset(sourceMs: Long) {
        baseMs = sourceMs
        firstUs = Long.MIN_VALUE
    }

    fun localMs(presentationTimeUs: Long): Long {
        if (firstUs == Long.MIN_VALUE) firstUs = presentationTimeUs
        return ((baseMs + (presentationTimeUs - firstUs) / 1000) / speed.toDouble()).toLong()
    }
}

/** Plays the project one clip at a time, with music and voice-over on their own players. */
class PreviewController(context: Context) {
    val player: ExoPlayer = ExoPlayer.Builder(context).build()
    private val music = ExoPlayer.Builder(context).build()
    private val voices = mutableMapOf<String, Pair<String, ExoPlayer>>() // id -> (uri, player)
    private val context = context.applicationContext
    private var clock = PreviewClock(1f)
    /** Held last frames for dissolves, keyed by the incoming clip's id. */
    private var held: Map<String, Bitmap> = emptyMap()

    var positionMs by mutableLongStateOf(0L)
        private set
    var playing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** Silences all output, used while recording a voice-over. */
    var silent = false

    private var project: Project? = null
    private var loaded: Any? = null
    private var loadedIndex = -1

    init {
        player.addListener(object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = "This clip cannot be previewed (${e.errorCodeName})"
                pause()
            }
        })
    }

    fun setProject(p: Project, frames: Map<String, Bitmap>) {
        val old = project
        project = p
        held = frames
        if (old?.music?.uri != p.music?.uri) load(music, p.music)
        val wanted = p.voices.associateBy { it.id }
        voices.keys.filter { voices[it]?.first != wanted[it]?.uri }.forEach { voices.remove(it)?.second?.release() }
        p.voices.forEach { track ->
            if (track.id !in voices) {
                voices[track.id] = track.uri to ExoPlayer.Builder(context).build().also { load(it, track) }
            }
        }
        seekTo(positionMs.coerceAtMost(p.durationMs))
    }

    private fun load(target: ExoPlayer, track: AudioTrack?) {
        target.clearMediaItems()
        if (track != null) {
            target.setMediaItem(MediaItem.fromUri(Uri.parse(track.uri)))
            target.prepare()
        }
    }

    fun seekTo(timeMs: Long) {
        val p = project ?: return
        val at = Timeline.clipAt(p, timeMs)
        if (at == null) {
            player.clearMediaItems(); loaded = null; positionMs = 0; pause()
            return
        }
        positionMs = at.startMs + at.localMs
        val c = at.clip
        val (w, h) = p.aspect.size(PREVIEW_SHORT_SIDE)
        // Only reload when something that changes the decoded picture has changed.
        val next = p.clips.getOrNull(at.index + 1)
        val key = listOf(
            c.id, c.uri, c.trimStartMs, c.trimEndMs, c.speed, c.rotation, c.flip, c.zoom, c.fill, c.adjust, c.filter,
            c.fadeIn, c.fadeOut, c.fadeMs, c.transition, c.transitionMs, c.fx, c.fxAmount,
            next?.transition, next?.transitionMs, held[c.id]?.generationId, at.index == 0, w, h,
        )
        val sourceMs = (at.localMs * c.speed.toDouble()).toLong()
        if (key != loaded) {
            error = null
            player.stop()
            val frameClock = PreviewClock(c.speed)
            clock = frameClock
            player.setVideoEffects(
                pictureEffects(c, w, h) + SceneEffect(c, next, at.index == 0, held[c.id]) { frameClock.localMs(it) }
            )
            player.setMediaItem(
                MediaItem.Builder().setUri(Uri.parse(c.uri)).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(c.trimStartMs).setEndPositionMs(c.trimEndMs).build()
                ).build()
            )
            player.prepare()
            loaded = key
        }
        loadedIndex = at.index
        player.setPlaybackSpeed(c.speed)
        clock.reset(sourceMs)
        player.seekTo(sourceMs)
        player.playWhenReady = playing
        sync(force = true)
    }

    fun play() {
        val p = project ?: return
        if (p.clips.isEmpty()) return
        playing = true
        seekTo(if (positionMs >= p.durationMs - 50) 0 else positionMs)
    }

    fun pause() {
        playing = false
        player.pause(); music.pause(); voices.values.forEach { it.second.pause() }
    }

    /** Called every few milliseconds while playing. */
    fun tick() {
        val p = project ?: return
        if (!playing) return
        val clip = p.clips.getOrNull(loadedIndex) ?: return pause()
        val start = Timeline.startOf(p, clip.id)
        val local = (player.currentPosition / clip.speed.toDouble()).toLong()
        if (player.playbackState == Player.STATE_ENDED || local >= clip.durationMs) {
            if (loadedIndex >= p.clips.lastIndex) {
                positionMs = p.durationMs
                pause()
            } else {
                seekTo(start + clip.durationMs)
            }
            return
        }
        positionMs = start + local
        sync(force = false)
    }

    private fun sync(force: Boolean) {
        val p = project ?: return
        p.clips.getOrNull(loadedIndex)?.let { c ->
            val g = Render.clipGain(c, positionMs - Timeline.startOf(p, c.id))
            player.volume = if (silent) 0f else g.coerceIn(0f, 1f) // boost above 100% is heard after export
        }
        p.music?.let { syncTrack(music, it, p.durationMs, force) }
        p.voices.forEach { t -> voices[t.id]?.let { syncTrack(it.second, t, p.durationMs, force) } }
    }

    private fun syncTrack(target: ExoPlayer, track: AudioTrack, projectMs: Long, force: Boolean) {
        val length = track.playMs(projectMs)
        val local = positionMs - track.startMs
        if (local < 0 || local >= length) { target.pause(); return }
        val wanted = track.trimStartMs + local
        if (force || abs(target.currentPosition - wanted) > 250) target.seekTo(wanted)
        target.volume = if (silent) 0f else Render.trackGain(track, local, length).coerceIn(0f, 1f)
        target.playWhenReady = playing
    }

    fun release() {
        player.release(); music.release(); voices.values.forEach { it.second.release() }
    }

    companion object { const val PREVIEW_SHORT_SIDE = 720 }
}
