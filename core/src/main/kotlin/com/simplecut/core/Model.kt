package com.simplecut.core

/** Non-destructive project description. Preview and export are both built from this. */
data class Project(
    val id: String,
    val name: String,
    val updatedAt: Long = 0,
    val aspect: Aspect = Aspect.PORTRAIT,
    val clips: List<Clip> = emptyList(),
    val texts: List<TextLayer> = emptyList(),
    val music: AudioTrack? = null,
    val voice: AudioTrack? = null,
) {
    val durationMs: Long get() = clips.sumOf { it.durationMs }
}

enum class Aspect(val label: String, val w: Int, val h: Int) {
    PORTRAIT("9:16", 9, 16), LANDSCAPE("16:9", 16, 9), SQUARE("1:1", 1, 1), SOCIAL("4:5", 4, 5);

    /** Output size for a given short side (720, 1080 ...). Both sides are even, as encoders require. */
    fun size(shortSide: Int): Pair<Int, Int> {
        fun even(v: Int) = v - v % 2
        return if (w <= h) even(shortSide) to even(shortSide * h / w)
        else even(shortSide * w / h) to even(shortSide)
    }
}

enum class FadeStyle(val label: String) { NONE("None"), BLACK("Black"), WHITE("White") }

enum class Filter(val label: String) {
    NONE("Original"), MONO("Mono"), WARM("Warm"), COOL("Cool"), VIVID("Vivid"), FADED("Faded"), CINEMA("Cinema")
}

data class Adjust(
    val brightness: Float = 0f, // all values are -1..1, 0 = unchanged
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val temperature: Float = 0f,
)

data class Clip(
    val id: String,
    val uri: String,
    val name: String,
    val sourceDurationMs: Long,
    val trimStartMs: Long = 0,
    val trimEndMs: Long = sourceDurationMs,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val rotation: Int = 0, // clockwise degrees: 0, 90, 180, 270
    val flip: Boolean = false,
    val zoom: Float = 1f, // centre crop, 1..3
    val fill: Boolean = false, // true = crop to fill the canvas, false = fit inside it
    val adjust: Adjust = Adjust(),
    val filter: Filter = Filter.NONE,
    val fadeIn: FadeStyle = FadeStyle.NONE,
    val fadeOut: FadeStyle = FadeStyle.NONE,
    val fadeMs: Long = 500,
) {
    /** Length on the timeline, after speed is applied. */
    val durationMs: Long get() = ((trimEndMs - trimStartMs) / speed.toDouble()).toLong()
}

data class TextLayer(
    val id: String,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val x: Float = 0.5f, // centre, fraction of canvas from left
    val y: Float = 0.8f, // centre, fraction of canvas from top
    val size: Float = 0.05f, // fraction of canvas height
    val color: Int = -1, // ARGB, -1 = white
    val background: Boolean = false,
    val fade: Boolean = true,
)

/** Music or voice-over. Starts at timeline position 0. */
data class AudioTrack(
    val uri: String,
    val name: String,
    val sourceDurationMs: Long,
    val trimStartMs: Long = 0,
    val volume: Float = 1f,
    val fadeInMs: Long = 0,
    val fadeOutMs: Long = 0,
) {
    fun playMs(projectMs: Long): Long = (sourceDurationMs - trimStartMs).coerceIn(0, maxOf(0, projectMs))
}
