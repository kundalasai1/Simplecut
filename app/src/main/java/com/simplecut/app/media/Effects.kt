@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.simplecut.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Crop
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import com.simplecut.core.Clip
import com.simplecut.core.Render
import com.simplecut.core.TextLayer
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Rotation, flip, crop, colour and canvas fit. Used unchanged by preview and export. */
fun pictureEffects(clip: Clip, width: Int, height: Int): List<Effect> = buildList {
    if (clip.rotation != 0 || clip.flip) {
        add(
            ScaleAndRotateTransformation.Builder()
                .setScale(if (clip.flip) -1f else 1f, 1f)
                .setRotationDegrees((360 - clip.rotation) % 360f) // Media3 turns anticlockwise
                .build()
        )
    }
    if (clip.zoom > 1.001f) {
        val e = 1f / clip.zoom
        add(Crop(-e, e, -e, e))
    }
    val matrix = Render.colorMatrix(clip.adjust, clip.filter)
    add(object : RgbMatrix {
        override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean) = matrix
    })
    add(
        Presentation.createForWidthAndHeight(
            width, height,
            if (clip.fill) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT,
        )
    )
}

/**
 * Turns effect timestamps into time since the start of this clip. The first frame an effect sees is
 * the clip's first frame, whatever offset the pipeline applies.
 */
class ClipClock(private val speed: Float) {
    private var first = C.TIME_UNSET
    fun localMs(presentationTimeUs: Long): Long {
        if (first == C.TIME_UNSET) first = presentationTimeUs
        return ((presentationTimeUs - first) / 1000 / speed.toDouble()).toLong()
    }
}

fun fadeEffect(clip: Clip): Effect {
    val clock = ClipClock(clip.speed)
    return object : RgbMatrix {
        override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean) =
            Render.fadeMatrix(Render.fadeAt(clip, clock.localMs(presentationTimeUs)))
    }
}

/** Draws a text layer for a canvas of the given size. Preview and export show this same bitmap. */
fun textBitmap(layer: TextLayer, width: Int, height: Int): Bitmap {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = layer.color
        textSize = layer.size * height
        isFakeBoldText = true
        if (!layer.background) setShadowLayer(textSize * 0.12f, 0f, textSize * 0.05f, Color.BLACK)
    }
    val text = layer.text.ifEmpty { " " }
    val max = (width * 0.9f).toInt()
    val wanted = text.split('\n').maxOf { Layout.getDesiredWidth(it, paint) }.toInt() + 1
    val w = wanted.coerceIn(1, max)
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
        .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
    val pad = (paint.textSize * 0.3f).roundToInt()
    val bitmap = Bitmap.createBitmap(w + pad * 2, layout.height + pad * 2, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    if (layer.background) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB0000000.toInt() }
        canvas.drawRoundRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), pad.toFloat(), pad.toFloat(), bg)
    }
    canvas.translate(pad.toFloat(), pad.toFloat())
    layout.draw(canvas)
    return bitmap
}

class TextOverlayEffect(
    private val layer: TextLayer,
    private val clipStartMs: Long,
    private val clock: ClipClock,
    width: Int,
    height: Int,
) : BitmapOverlay() {
    private val bitmap = textBitmap(layer, width, height)

    override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
        OverlaySettings.Builder()
            .setAlphaScale(Render.textAlpha(layer, clipStartMs + clock.localMs(presentationTimeUs)))
            .setBackgroundFrameAnchor(layer.x * 2 - 1, 1 - layer.y * 2)
            .build()
}

/** Volume with fade in/out, applied to 16-bit PCM after any speed change. */
class GainProcessor(
    private val volume: Float,
    private val lengthMs: Long,
    private val fadeInMs: Long,
    private val fadeOutMs: Long,
) : BaseAudioProcessor() {
    private var frames = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val out = replaceOutputBuffer(inputBuffer.remaining())
        while (inputBuffer.remaining() >= inputAudioFormat.bytesPerFrame) {
            val ms = frames * 1000 / inputAudioFormat.sampleRate
            val g = Render.gain(volume, ms, lengthMs, fadeInMs, fadeOutMs)
            repeat(inputAudioFormat.channelCount) {
                val v = (inputBuffer.short * g).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out.putShort(v.toShort())
            }
            frames++
        }
        out.flip()
    }

    override fun onFlush() { frames = 0 }
}

/** Everything is brought to 44.1 kHz stereo so that tracks can be mixed. */
fun audioChain(speed: Float, gain: GainProcessor): List<AudioProcessor> = listOf(
    ChannelMixingAudioProcessor().apply {
        putChannelMixingMatrix(ChannelMixingMatrix.create(1, 2))
        putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2))
    },
    SonicAudioProcessor().apply {
        setSpeed(speed)
        setOutputSampleRateHz(44_100)
    },
    gain,
)
