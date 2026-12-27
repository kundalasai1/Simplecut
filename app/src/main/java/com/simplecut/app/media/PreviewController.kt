@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.simplecut.app.media

import android.content.Context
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

/** Plays the project one clip at a time, with music and voice-over on their own players. */
class PreviewController(context: Context) {
    val player: ExoPlayer = ExoPlayer.Builder(context).build()
    private val music = ExoPlayer.Builder(context).build()
    private val voice = ExoPlayer.Builder(context).build()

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

    fun setProject(p: Project) {
        val old = project
        project = p
        if (old?.music?.uri != p.music?.uri) load(music, p.music)
        if (old?.voice?.uri != p.voice?.uri) load(voice, p.voice)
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
        val key = listOf(c.id, c.uri, c.trimStartMs, c.trimEndMs, c.rotation, c.flip, c.zoom, c.fill, c.adjust, c.filter, w, h)
        if (key != loaded) {
            error = null
            player.stop()
            player.setVideoEffects(pictureEffects(c, w, h))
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
        player.seekTo((at.localMs * c.speed.toDouble()).toLong())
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
        player.pause(); music.pause(); voice.pause()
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
            val local = positionMs - Timeline.startOf(p, c.id)
            val d = minOf(c.fadeMs, c.durationMs / 2)
            val g = Render.gain(
                c.volume, local, c.durationMs,
                if (c.fadeIn.name != "NONE") d else 0, if (c.fadeOut.name != "NONE") d else 0,
            )
            player.volume = if (silent) 0f else g.coerceIn(0f, 1f) // boost above 100% is heard after export
        }
        syncTrack(music, p.music, p.durationMs, force)
        syncTrack(voice, p.voice, p.durationMs, force)
    }

    private fun syncTrack(target: ExoPlayer, track: AudioTrack?, projectMs: Long, force: Boolean) {
        if (track == null) return
        val length = track.playMs(projectMs)
        if (positionMs >= length) { target.pause(); return }
        val wanted = track.trimStartMs + positionMs
        if (force || abs(target.currentPosition - wanted) > 250) target.seekTo(wanted)
        target.volume = if (silent) 0f else
            Render.gain(track.volume, positionMs, length, track.fadeInMs, track.fadeOutMs).coerceIn(0f, 1f)
        target.playWhenReady = playing
    }

    fun release() {
        player.release(); music.release(); voice.release()
    }

    companion object { const val PREVIEW_SHORT_SIDE = 720 }
}
