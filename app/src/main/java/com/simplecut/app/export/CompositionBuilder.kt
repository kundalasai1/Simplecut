@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.simplecut.app.export

import android.graphics.Bitmap
import android.net.Uri
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.google.common.collect.ImmutableList
import com.simplecut.app.media.ClipClock
import com.simplecut.app.media.GainProcessor
import com.simplecut.app.media.SceneEffect
import com.simplecut.app.media.TextOverlayEffect
import com.simplecut.app.media.audioChain
import com.simplecut.app.media.pictureEffects
import com.simplecut.core.AudioTrack
import com.simplecut.core.Clip
import com.simplecut.core.Project
import com.simplecut.core.Render
import com.simplecut.core.Silence
import com.simplecut.core.Timeline
import java.io.File

data class ExportSettings(
    val shortSide: Int = 1080,
    val fps: Int = 30,
    val hevc: Boolean = false,
    val bitrateMbps: Int = 10,
    val audioOnly: Boolean = false,
)

/**
 * Builds the Media3 composition from the same Project the preview plays. [held] has the frame for
 * each dissolve, and [workDir] receives the silent files that delay later audio tracks.
 */
fun buildComposition(p: Project, s: ExportSettings, held: Map<String, Bitmap>, workDir: File): Composition {
    require(p.clips.isNotEmpty()) { "Add a video first" }
    val sequences = mutableListOf(
        EditedMediaItemSequence(p.clips.indices.map { videoItem(p, it, s, held[p.clips[it].id]) })
    )
    (listOfNotNull(p.music) + p.voices).forEachIndexed { i, track ->
        if (track.playMs(p.durationMs) > 0) {
            val items = mutableListOf<EditedMediaItem>()
            if (track.startMs > 0) {
                val gap = File(workDir, "silence-$i.wav")
                Silence.write(gap, track.startMs)
                items += EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(gap)))
                    .setEffects(Effects(audioChain(1f, GainProcessor { 1f }), emptyList()))
                    .build()
            }
            items += audioItem(track, p.durationMs)
            sequences += EditedMediaItemSequence(items)
        }
    }
    return Composition.Builder(sequences).experimentalSetForceAudioTrack(true).build()
}

private fun clipped(uri: String, startMs: Long, endMs: Long) =
    MediaItem.Builder().setUri(Uri.parse(uri)).setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()
    ).build()

private fun videoItem(p: Project, index: Int, s: ExportSettings, held: Bitmap?): EditedMediaItem {
    val c = p.clips[index]
    val gain = GainProcessor { Render.clipGain(c, it) }
    val video = mutableListOf<Effect>()
    if (!s.audioOnly) {
        val (w, h) = p.aspect.size(s.shortSide)
        video += pictureEffects(c, w, h)
        val clock = ClipClock(c.speed)
        video += SceneEffect(c, p.clips.getOrNull(index + 1), index == 0, held) { clock.localMs(it) }
        val start = Timeline.startOf(p, c.id)
        val overlays: List<TextureOverlay> = p.texts
            .filter { it.startMs < start + c.durationMs && it.endMs > start }
            .map { TextOverlayEffect(it, start, ClipClock(c.speed), w, h) }
        if (overlays.isNotEmpty()) video += OverlayEffect(ImmutableList.copyOf(overlays))
        // Time-based effects above work in source time, so speed comes after them.
        if (c.speed != 1f) video += SpeedChangeEffect(c.speed)
        video += FrameDropEffect.createDefaultFrameDropEffect(s.fps.toFloat())
    }
    return EditedMediaItem.Builder(clipped(c.uri, c.trimStartMs, c.trimEndMs))
        .setRemoveVideo(s.audioOnly)
        .setEffects(Effects(audioChain(c.speed, gain), video))
        .build()
}

private fun audioItem(t: AudioTrack, projectMs: Long): EditedMediaItem {
    val length = t.playMs(projectMs)
    val gain = GainProcessor { Render.trackGain(t, it, length) }
    return EditedMediaItem.Builder(clipped(t.uri, t.trimStartMs, t.trimStartMs + length))
        .setRemoveVideo(true)
        .setEffects(Effects(audioChain(1f, gain), emptyList()))
        .build()
}
