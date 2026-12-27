@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.simplecut.app.export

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
import com.simplecut.app.media.TextOverlayEffect
import com.simplecut.app.media.audioChain
import com.simplecut.app.media.fadeEffect
import com.simplecut.app.media.pictureEffects
import com.simplecut.core.AudioTrack
import com.simplecut.core.Clip
import com.simplecut.core.FadeStyle
import com.simplecut.core.Project
import com.simplecut.core.Timeline

data class ExportSettings(
    val shortSide: Int = 1080,
    val fps: Int = 30,
    val hevc: Boolean = false,
    val bitrateMbps: Int = 10,
    val audioOnly: Boolean = false,
)

/** Builds the Media3 composition from the same Project the preview plays. */
fun buildComposition(p: Project, s: ExportSettings): Composition {
    require(p.clips.isNotEmpty()) { "Add a video first" }
    val sequences = mutableListOf(EditedMediaItemSequence(p.clips.map { videoItem(p, it, s) }))
    listOfNotNull(p.music, p.voice).forEach { track ->
        if (track.playMs(p.durationMs) > 0) sequences += EditedMediaItemSequence(listOf(audioItem(track, p.durationMs)))
    }
    return Composition.Builder(sequences).experimentalSetForceAudioTrack(true).build()
}

private fun clipped(uri: String, startMs: Long, endMs: Long) =
    MediaItem.Builder().setUri(Uri.parse(uri)).setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()
    ).build()

private fun videoItem(p: Project, c: Clip, s: ExportSettings): EditedMediaItem {
    val d = minOf(c.fadeMs, c.durationMs / 2)
    val gain = GainProcessor(
        c.volume, c.durationMs,
        if (c.fadeIn != FadeStyle.NONE) d else 0, if (c.fadeOut != FadeStyle.NONE) d else 0,
    )
    val video = mutableListOf<Effect>()
    if (!s.audioOnly) {
        val (w, h) = p.aspect.size(s.shortSide)
        video += pictureEffects(c, w, h)
        if (c.fadeIn != FadeStyle.NONE || c.fadeOut != FadeStyle.NONE) video += fadeEffect(c)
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
    val gain = GainProcessor(t.volume, length, t.fadeInMs, t.fadeOutMs)
    return EditedMediaItem.Builder(clipped(t.uri, t.trimStartMs, t.trimStartMs + length))
        .setRemoveVideo(true)
        .setEffects(Effects(audioChain(1f, gain), emptyList()))
        .build()
}
