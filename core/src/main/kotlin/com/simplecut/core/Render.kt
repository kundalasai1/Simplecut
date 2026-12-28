package com.simplecut.core

/** Math shared by the preview and the export renderer. */
object Render {
    /** out = m * rgb + off */
    private class Affine(val m: FloatArray, val off: FloatArray) {
        fun then(n: Affine): Affine {
            val r = FloatArray(9)
            val o = FloatArray(3)
            for (row in 0..2) {
                for (col in 0..2) for (k in 0..2) r[row * 3 + col] += n.m[row * 3 + k] * m[k * 3 + col]
                for (k in 0..2) o[row] += n.m[row * 3 + k] * off[k]
                o[row] += n.off[row]
            }
            return Affine(r, o)
        }
    }

    private fun diag(r: Float, g: Float, b: Float, offset: Float = 0f) =
        Affine(floatArrayOf(r, 0f, 0f, 0f, g, 0f, 0f, 0f, b), floatArrayOf(offset, offset, offset))

    private fun saturation(s: Float): Affine {
        val lum = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
        val m = FloatArray(9) { i -> lum[i % 3] * (1 - s) + if (i / 3 == i % 3) s else 0f }
        return Affine(m, FloatArray(3))
    }

    private fun preset(f: Filter): Adjust = when (f) {
        Filter.NONE -> Adjust()
        Filter.MONO -> Adjust(saturation = -1f)
        Filter.WARM -> Adjust(temperature = 0.5f, saturation = 0.1f)
        Filter.COOL -> Adjust(temperature = -0.5f)
        Filter.VIVID -> Adjust(saturation = 0.4f, contrast = 0.2f)
        Filter.FADED -> Adjust(brightness = 0.08f, contrast = -0.25f, saturation = -0.2f)
        Filter.CINEMA -> Adjust(contrast = 0.2f, saturation = -0.15f, temperature = -0.15f)
    }

    /** 4x4 column-major RGB matrix for the clip's filter plus manual adjustments. */
    fun colorMatrix(a: Adjust, filter: Filter): FloatArray {
        val p = preset(filter)
        val b = (a.brightness + p.brightness).coerceIn(-1f, 1f)
        val c = (a.contrast + p.contrast).coerceIn(-1f, 1f)
        val s = (a.saturation + p.saturation).coerceIn(-1f, 1f)
        val t = (a.temperature + p.temperature).coerceIn(-1f, 1f)
        val k = 1f + c
        val x = saturation(1f + s)
            .then(diag(1f + 0.2f * t, 1f, 1f - 0.2f * t))
            .then(diag(k, k, k, 0.5f * (1f - k)))
            .then(diag(1f, 1f, 1f, b * 0.5f))
        return toGl(x.m, x.off)
    }

    private fun toGl(m: FloatArray, off: FloatArray) = floatArrayOf(
        m[0], m[3], m[6], 0f,
        m[1], m[4], m[7], 0f,
        m[2], m[5], m[8], 0f,
        off[0], off[1], off[2], 1f,
    )

    /** 0 = picture fully visible, 1 = fully covered by [style] colour. Times are on the output timeline. */
    data class Fade(val amount: Float, val style: FadeStyle)

    fun fadeAt(clip: Clip, localMs: Long): Fade {
        val len = clip.durationMs
        val d = minOf(clip.fadeMs, len / 2).coerceAtLeast(1)
        if (clip.fadeIn != FadeStyle.NONE && localMs < d) {
            return Fade((1f - localMs.toFloat() / d).coerceIn(0f, 1f), clip.fadeIn)
        }
        if (clip.fadeOut != FadeStyle.NONE && localMs > len - d) {
            return Fade(((localMs - (len - d)).toFloat() / d).coerceIn(0f, 1f), clip.fadeOut)
        }
        return Fade(0f, FadeStyle.NONE)
    }

    /** Linear fade-in / fade-out volume envelope. */
    fun gain(volume: Float, timeMs: Long, lengthMs: Long, fadeInMs: Long, fadeOutMs: Long): Float {
        var g = volume
        if (fadeInMs > 0 && timeMs < fadeInMs) g *= (timeMs.toFloat() / fadeInMs).coerceIn(0f, 1f)
        if (fadeOutMs > 0 && timeMs > lengthMs - fadeOutMs) g *= ((lengthMs - timeMs).toFloat() / fadeOutMs).coerceIn(0f, 1f)
        return g
    }

    fun textAlpha(t: TextLayer, timeMs: Long): Float {
        if (timeMs < t.startMs || timeMs >= t.endMs) return 0f
        if (!t.fade) return 1f
        val d = minOf(300L, (t.endMs - t.startMs) / 2).coerceAtLeast(1)
        return (minOf(timeMs - t.startMs, t.endMs - timeMs).toFloat() / d).coerceIn(0f, 1f)
    }

    /** Volume at [ms], joined by straight lines and held flat beyond the first and last points. */
    fun envelopeAt(points: List<Point>, ms: Long): Float {
        if (points.isEmpty()) return 1f
        val sorted = points.sortedBy { it.ms }
        if (ms <= sorted.first().ms) return sorted.first().gain
        for (i in 1 until sorted.size) {
            val a = sorted[i - 1]
            val b = sorted[i]
            if (ms <= b.ms) return a.gain + (b.gain - a.gain) * (ms - a.ms) / maxOf(1L, b.ms - a.ms).toFloat()
        }
        return sorted.last().gain
    }

    fun clipGain(c: Clip, localMs: Long): Float =
        gain(c.volume, localMs, c.durationMs, c.audioFadeInMs, c.audioFadeOutMs) *
            envelopeAt(c.envelope, c.trimStartMs + (localMs * c.speed.toDouble()).toLong())

    fun trackGain(t: AudioTrack, localMs: Long, lengthMs: Long): Float =
        gain(t.volume, localMs, lengthMs, t.fadeInMs, t.fadeOutMs) * envelopeAt(t.envelope, localMs)
}
