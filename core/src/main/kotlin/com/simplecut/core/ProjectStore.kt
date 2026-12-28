package com.simplecut.core

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object ProjectCodec {
    fun encode(p: Project): String = Json.write(
        mapOf(
            "version" to 2, "id" to p.id, "name" to p.name, "updatedAt" to p.updatedAt, "aspect" to p.aspect.name,
            "clips" to p.clips.map(::clip), "texts" to p.texts.map(::text),
            "music" to p.music?.let(::audio), "voices" to p.voices.map(::audio),
        )
    )

    private fun clip(c: Clip) = mapOf(
        "id" to c.id, "uri" to c.uri, "name" to c.name, "source" to c.sourceDurationMs,
        "start" to c.trimStartMs, "end" to c.trimEndMs, "speed" to c.speed, "volume" to c.volume,
        "rotation" to c.rotation, "flip" to c.flip, "zoom" to c.zoom, "fill" to c.fill,
        "brightness" to c.adjust.brightness, "contrast" to c.adjust.contrast,
        "saturation" to c.adjust.saturation, "temperature" to c.adjust.temperature,
        "filter" to c.filter.name, "fadeIn" to c.fadeIn.name, "fadeOut" to c.fadeOut.name, "fadeMs" to c.fadeMs,
        "transition" to c.transition.name, "transitionMs" to c.transitionMs, "fx" to c.fx.name, "fxAmount" to c.fxAmount,
        "audioFadeIn" to c.audioFadeInMs, "audioFadeOut" to c.audioFadeOutMs, "envelope" to c.envelope.map(::point),
    )

    private fun text(t: TextLayer) = mapOf(
        "id" to t.id, "text" to t.text, "start" to t.startMs, "end" to t.endMs, "x" to t.x, "y" to t.y,
        "size" to t.size, "color" to t.color, "background" to t.background, "fade" to t.fade,
    )

    private fun point(p: Point) = mapOf("ms" to p.ms, "gain" to p.gain)

    private fun audio(a: AudioTrack) = mapOf(
        "id" to a.id, "uri" to a.uri, "name" to a.name, "source" to a.sourceDurationMs, "at" to a.startMs,
        "start" to a.trimStartMs, "volume" to a.volume, "fadeIn" to a.fadeInMs, "fadeOut" to a.fadeOutMs,
        "envelope" to a.envelope.map(::point),
    )

    private class Obj(val m: Map<*, *>) {
        fun s(k: String) = m[k] as? String ?: throw IllegalArgumentException("Missing $k")
        fun l(k: String, d: Long = 0) = (m[k] as? Number)?.toLong() ?: d
        fun f(k: String, d: Float = 0f) = (m[k] as? Number)?.toFloat() ?: d
        fun b(k: String) = m[k] == true
        inline fun <reified E : Enum<E>> e(k: String, d: E): E = enumValues<E>().firstOrNull { it.name == m[k] } ?: d
        fun list(k: String) = (m[k] as? List<*>).orEmpty().map { Obj(it as Map<*, *>) }
        fun obj(k: String) = (m[k] as? Map<*, *>)?.let { Obj(it) }
    }

    fun decode(json: String): Project {
        val o = Obj(Json.read(json) as? Map<*, *> ?: throw IllegalArgumentException("Not a project"))
        return Project(
            id = o.s("id"), name = o.s("name"), updatedAt = o.l("updatedAt"), aspect = o.e("aspect", Aspect.PORTRAIT),
            clips = o.list("clips").map { c ->
                Clip(
                    c.s("id"), c.s("uri"), c.s("name"), c.l("source"), c.l("start"), c.l("end"),
                    c.f("speed", 1f), c.f("volume", 1f), c.l("rotation").toInt(), c.b("flip"), c.f("zoom", 1f), c.b("fill"),
                    Adjust(c.f("brightness"), c.f("contrast"), c.f("saturation"), c.f("temperature")),
                    c.e("filter", Filter.NONE), c.e("fadeIn", FadeStyle.NONE), c.e("fadeOut", FadeStyle.NONE), c.l("fadeMs", 500),
                    c.e("transition", Transition.NONE), c.l("transitionMs", 600), c.e("fx", Fx.NONE), c.f("fxAmount", .6f),
                    c.l("audioFadeIn"), c.l("audioFadeOut"), points(c),
                )
            },
            texts = o.list("texts").map { t ->
                TextLayer(
                    t.s("id"), t.s("text"), t.l("start"), t.l("end"), t.f("x", .5f), t.f("y", .8f),
                    t.f("size", .05f), t.l("color", -1).toInt(), t.b("background"), t.b("fade"),
                )
            },
            music = o.obj("music")?.let { audioFrom(it, "music") },
            // Version 1 stored a single "voice".
            voices = o.list("voices").map { audioFrom(it, "voice") } + listOfNotNull(o.obj("voice")?.let { audioFrom(it, "voice") }),
        )
    }

    private fun points(o: Obj) = o.list("envelope").map { Point(it.l("ms"), it.f("gain", 1f)) }

    private fun audioFrom(a: Obj, fallbackId: String) = AudioTrack(
        a.m["id"] as? String ?: fallbackId, a.s("uri"), a.s("name"), a.l("source"), a.l("at"), a.l("start"),
        a.f("volume", 1f), a.l("fadeIn"), a.l("fadeOut"), points(a),
    )
}

/** One folder per project. Saves are atomic and keep the previous version as a backup. */
class ProjectStore(private val root: File) {
    fun dir(id: String) = File(root, id).apply { mkdirs() }
    private fun main(id: String) = File(dir(id), "project.json")
    private fun backup(id: String) = File(dir(id), "project.bak")

    @Synchronized
    fun save(p: Project) {
        val target = main(p.id)
        val tmp = File(dir(p.id), "project.tmp")
        tmp.outputStream().use { it.write(ProjectCodec.encode(p).toByteArray()); it.fd.sync() }
        if (target.exists() && runCatching { ProjectCodec.decode(target.readText()) }.isSuccess) {
            Files.copy(target.toPath(), backup(p.id).toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    /** Falls back to the backup if the main file is missing or damaged. */
    fun load(id: String): Project? = listOf(main(id), backup(id)).firstNotNullOfOrNull { f ->
        if (f.exists()) runCatching { ProjectCodec.decode(f.readText()) }.getOrNull() else null
    }

    fun list(): List<Project> = root.listFiles().orEmpty().filter { it.isDirectory }
        .mapNotNull { load(it.name) }.sortedByDescending { it.updatedAt }

    fun delete(id: String) { File(root, id).deleteRecursively() }

    fun duplicate(id: String, newId: String, now: Long): Project? {
        val src = load(id) ?: return null
        // Recordings live inside the project folder, so the copy needs its own.
        val from = dir(id)
        val to = dir(newId)
        from.listFiles().orEmpty().filter { it.extension == "m4a" }.forEach { it.copyTo(File(to, it.name), true) }
        val voices = src.voices.map { it.copy(uri = it.uri.replace("/$id/", "/$newId/")) }
        return src.copy(id = newId, name = "${src.name} copy", updatedAt = now, voices = voices).also(::save)
    }
}
