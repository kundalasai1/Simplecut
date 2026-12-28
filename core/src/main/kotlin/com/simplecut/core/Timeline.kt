package com.simplecut.core

data class ClipAt(val index: Int, val clip: Clip, val startMs: Long, val localMs: Long) {
    val sourceMs: Long get() = clip.trimStartMs + (localMs * clip.speed.toDouble()).toLong()
}

/** Pure editing operations. Every function returns a new Project and leaves the input alone. */
object Timeline {
    const val MIN_CLIP_MS = 100L

    fun startOf(p: Project, clipId: String): Long = p.clips.takeWhile { it.id != clipId }.sumOf { it.durationMs }

    fun clipAt(p: Project, timeMs: Long): ClipAt? {
        if (p.clips.isEmpty()) return null
        val t = timeMs.coerceIn(0, maxOf(0, p.durationMs))
        var start = 0L
        p.clips.forEachIndexed { i, c ->
            if (t < start + c.durationMs || i == p.clips.lastIndex) {
                return ClipAt(i, c, start, (t - start).coerceIn(0, c.durationMs))
            }
            start += c.durationMs
        }
        return null
    }

    /** Splits the clip under [timeMs]. Returns [p] unchanged when either half would be too short. */
    fun split(p: Project, timeMs: Long, newId: String): Project {
        val at = clipAt(p, timeMs) ?: return p
        val c = at.clip
        val cut = at.sourceMs
        if (cut - c.trimStartMs < MIN_CLIP_MS || c.trimEndMs - cut < MIN_CLIP_MS) return p
        val first = c.copy(trimEndMs = cut, fadeOut = FadeStyle.NONE, audioFadeOutMs = 0)
        val second = c.copy(id = newId, trimStartMs = cut, fadeIn = FadeStyle.NONE, transition = Transition.NONE, audioFadeInMs = 0)
        return p.copy(clips = p.clips.toMutableList().apply { set(at.index, first); add(at.index + 1, second) })
    }

    fun update(p: Project, clipId: String, change: (Clip) -> Clip): Project =
        p.copy(clips = p.clips.map { if (it.id == clipId) sanitize(change(it)) else it })

    fun trim(p: Project, clipId: String, startMs: Long, endMs: Long): Project =
        update(p, clipId) { it.copy(trimStartMs = startMs, trimEndMs = endMs) }

    fun sanitize(c: Clip): Clip {
        val start = c.trimStartMs.coerceIn(0, maxOf(0, c.sourceDurationMs - MIN_CLIP_MS))
        val end = c.trimEndMs.coerceIn(minOf(start + MIN_CLIP_MS, c.sourceDurationMs), c.sourceDurationMs)
        return c.copy(
            trimStartMs = start, trimEndMs = end,
            speed = c.speed.coerceIn(0.25f, 4f), volume = c.volume.coerceIn(0f, 2f),
            rotation = ((c.rotation % 360) + 360) % 360, zoom = c.zoom.coerceIn(1f, 3f),
        )
    }

    fun delete(p: Project, clipId: String): Project = p.copy(clips = p.clips.filterNot { it.id == clipId })

    fun duplicate(p: Project, clipId: String, newId: String): Project {
        val i = p.clips.indexOfFirst { it.id == clipId }
        if (i < 0) return p
        return p.copy(clips = p.clips.toMutableList().apply { add(i + 1, p.clips[i].copy(id = newId, transition = Transition.NONE)) })
    }

    /** Moves a clip [by] positions (negative = earlier). */
    fun move(p: Project, clipId: String, by: Int): Project {
        val i = p.clips.indexOfFirst { it.id == clipId }
        if (i < 0) return p
        val j = (i + by).coerceIn(0, p.clips.lastIndex)
        if (i == j) return p
        return p.copy(clips = p.clips.toMutableList().apply { add(j, removeAt(i)) })
    }
}

/** Undo/redo over immutable snapshots. Consecutive edits with the same [key] (one slider drag) merge. */
class History<T>(initial: T, private val limit: Int = 100) {
    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()
    private var lastKey: String? = null
    var present: T = initial
        private set
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun push(next: T, key: String? = null) {
        if (next == present) return
        if (key == null || key != lastKey) {
            past.addLast(present)
            if (past.size > limit) past.removeFirst()
        }
        lastKey = key
        present = next
        future.clear()
    }

    /** Ends a merge group, so the next edit gets its own undo step. */
    fun seal() { lastKey = null }

    fun undo(): T {
        if (canUndo) { future.addLast(present); present = past.removeLast(); lastKey = null }
        return present
    }

    fun redo(): T {
        if (canRedo) { past.addLast(present); present = future.removeLast(); lastKey = null }
        return present
    }
}
