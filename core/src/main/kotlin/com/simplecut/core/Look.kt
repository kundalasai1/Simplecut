package com.simplecut.core

import kotlin.math.floor
import kotlin.math.sin

/** Everything the frame shader needs for one instant. The defaults leave the picture unchanged. */
data class Look(
    val zoom: Float = 1f,
    val shiftX: Float = 0f, // fraction of frame width
    val shiftY: Float = 0f,
    val angle: Float = 0f, // radians
    val mirrorEdges: Boolean = true,
    val blurX: Float = 0f,
    val blurY: Float = 0f,
    val rgb: Float = 0f,
    val glitch: Float = 0f,
    val grain: Float = 0f,
    val vignette: Float = 0f,
    val scanlines: Float = 0f,
    val pixel: Float = 0f, // block size as a fraction of frame width
    val mirror: Boolean = false,
    val black: Float = 0f,
    val white: Float = 0f,
    val previous: Float = 0f, // how much of the previous clip's last frame shows
    val time: Float = 0f, // seconds, for noise
)

/**
 * The picture at [localMs] of [clip] on the output timeline: fades, the effect, the transition into
 * this clip and the transition into [next].
 */
fun Render.look(clip: Clip, next: Clip?, localMs: Long, first: Boolean = false): Look {
    val t = localMs / 1000f
    var look = effectLook(clip.fx, clip.fxAmount.coerceIn(0f, 1f), t)
    val fade = fadeAt(clip, localMs)
    if (fade.style == FadeStyle.BLACK) look = look.copy(black = fade.amount)
    if (fade.style == FadeStyle.WHITE) look = look.copy(white = maxOf(look.white, fade.amount))

    if (!first && clip.transition == Transition.DISSOLVE) {
        val d = minOf(clip.transitionMs, clip.durationMs).coerceAtLeast(1)
        if (localMs < d) look = look.copy(previous = (1f - localMs.toFloat() / d).coerceIn(0f, 1f))
    } else if (!first && clip.transition != Transition.NONE) {
        val half = minOf(clip.transitionMs / 2, clip.durationMs / 2).coerceAtLeast(1)
        if (localMs < half) look = look.move(clip.transition, 1f - localMs.toFloat() / half, incoming = true)
    }
    if (next != null && next.transition != Transition.NONE && next.transition != Transition.DISSOLVE) {
        val half = minOf(next.transitionMs / 2, clip.durationMs / 2).coerceAtLeast(1)
        val into = localMs - (clip.durationMs - half)
        if (into > 0) look = look.move(next.transition, (into.toFloat() / half).coerceAtMost(1f), incoming = false)
    }
    return look
}

/** [amount] is 0 away from the cut and 1 on it. */
private fun Look.move(t: Transition, amount: Float, incoming: Boolean): Look {
    val p = amount * amount // ease towards the cut
    val side = if (incoming) 1f else -1f
    return when (t) {
        Transition.NONE, Transition.DISSOLVE -> this
        Transition.FADE_BLACK -> copy(black = maxOf(black, amount))
        Transition.FADE_WHITE -> copy(white = maxOf(white, amount))
        Transition.ZOOM -> copy(zoom = zoom * (1f + 0.6f * p), blurX = 0.01f * p, blurY = 0.01f * p)
        Transition.SLIDE_LEFT -> copy(shiftX = shiftX + side * p, mirrorEdges = false)
        Transition.SLIDE_UP -> copy(shiftY = shiftY - side * p, mirrorEdges = false)
        Transition.SPIN -> copy(angle = angle - side * 1.6f * p, zoom = zoom * (1f + 0.3f * p))
        Transition.WHIP -> copy(shiftX = shiftX + side * 0.7f * p, blurX = 0.09f * p)
        Transition.FLASH -> copy(white = maxOf(white, p), zoom = zoom * (1f + 0.1f * p))
        Transition.GLITCH -> copy(glitch = maxOf(glitch, amount), rgb = maxOf(rgb, 0.04f * amount))
        Transition.BLUR -> copy(blurX = 0.05f * amount, blurY = 0.05f * amount)
    }
}

/** Repeatable pseudo-random number in -1..1. */
private fun noise(step: Float, seed: Float): Float {
    val v = sin(floor(step) * 12.9898f + seed) * 43758.547f
    return (v - floor(v)) * 2f - 1f
}

private fun effectLook(fx: Fx, k: Float, t: Float): Look {
    val base = Look(time = t)
    val beat = (t * 2f) % 1f // twice a second, 120 beats per minute
    val hit = (1f - beat * 4f).coerceAtLeast(0f)
    return when (fx) {
        Fx.NONE -> base
        Fx.SHAKE -> base.copy(
            zoom = 1f + 0.08f * k,
            shiftX = 0.03f * k * noise(t * 24, 1f), shiftY = 0.03f * k * noise(t * 24, 7f),
        )
        Fx.PULSE -> base.copy(zoom = 1f + 0.18f * k * hit)
        Fx.FLASH -> base.copy(white = 0.8f * k * hit)
        Fx.GLITCH -> base.copy(
            glitch = if (noise(t * 8, 3f) > 0f) k else 0.15f * k,
            rgb = 0.02f * k * noise(t * 8, 5f),
        )
        Fx.RGB -> base.copy(rgb = 0.025f * k)
        Fx.VHS -> base.copy(rgb = 0.008f * k, grain = 0.18f * k, scanlines = k, vignette = 0.4f * k)
        Fx.GRAIN -> base.copy(grain = 0.3f * k)
        Fx.VIGNETTE -> base.copy(vignette = k)
        Fx.PIXELATE -> base.copy(pixel = 0.004f + 0.035f * k)
        Fx.MIRROR -> base.copy(mirror = true)
    }
}
