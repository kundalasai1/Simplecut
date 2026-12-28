package com.simplecut.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EngineTest {
    private fun clip(id: String, ms: Long = 10_000) = Clip(id, "content://v/$id", "Clip $id", ms)
    private fun project(vararg c: Clip) = Project("p1", "Test", clips = c.toList())

    @Test fun speedChangesTimelineDuration() {
        assertEquals(5_000L, clip("a").copy(speed = 2f).durationMs)
        assertEquals(20_000L, clip("a").copy(speed = .5f).durationMs)
    }

    @Test fun clipAtFindsClipAndSourceTime() {
        val p = project(clip("a").copy(speed = 2f), clip("b"))
        val at = Timeline.clipAt(p, 6_000)!!
        assertEquals("b", at.clip.id)
        assertEquals(1_000L, at.localMs)
        assertEquals(4_000L, Timeline.clipAt(p, 2_000)!!.sourceMs)
        assertEquals("b", Timeline.clipAt(p, 999_999)!!.clip.id)
        assertNull(Timeline.clipAt(project(), 0))
    }

    @Test fun splitKeepsTotalDurationAndSource() {
        val p = project(clip("a").copy(fadeIn = FadeStyle.BLACK, fadeOut = FadeStyle.WHITE))
        val s = Timeline.split(p, 4_000, "n")
        assertEquals(listOf("a", "n"), s.clips.map { it.id })
        assertEquals(4_000L, s.clips[0].trimEndMs)
        assertEquals(4_000L, s.clips[1].trimStartMs)
        assertEquals(p.durationMs, s.durationMs)
        assertEquals(FadeStyle.NONE, s.clips[0].fadeOut)
        assertEquals(FadeStyle.NONE, s.clips[1].fadeIn)
        assertEquals(FadeStyle.WHITE, s.clips[1].fadeOut)
    }

    @Test fun splitTooCloseToEdgeDoesNothing() {
        val p = project(clip("a"))
        assertEquals(p, Timeline.split(p, 10, "n"))
        assertEquals(p, Timeline.split(p, 9_990, "n"))
    }

    @Test fun trimIsClampedToSource() {
        val c = Timeline.trim(project(clip("a")), "a", -500, 99_999).clips[0]
        assertEquals(0L, c.trimStartMs)
        assertEquals(10_000L, c.trimEndMs)
        val d = Timeline.trim(project(clip("a")), "a", 9_999, 100).clips[0]
        assertTrue(d.trimEndMs - d.trimStartMs >= Timeline.MIN_CLIP_MS)
    }

    @Test fun moveDuplicateDelete() {
        val p = project(clip("a"), clip("b"), clip("c"))
        assertEquals(listOf("b", "a", "c"), Timeline.move(p, "a", 1).clips.map { it.id })
        assertEquals(p, Timeline.move(p, "a", -1))
        assertEquals(listOf("a", "d", "b", "c"), Timeline.duplicate(p, "a", "d").clips.map { it.id })
        assertEquals(listOf("a", "c"), Timeline.delete(p, "b").clips.map { it.id })
    }

    @Test fun undoRedoAndSliderMerging() {
        val h = History(0)
        h.push(1); h.push(2, "vol"); h.push(3, "vol"); h.push(4, "vol")
        assertEquals(1, h.undo())
        assertEquals(4, h.redo())
        h.seal(); h.push(5, "vol")
        assertEquals(4, h.undo())
        h.push(9)
        assertTrue(!h.canRedo)
    }

    private fun apply(m: FloatArray, r: Float, g: Float, b: Float) =
        FloatArray(3) { row -> m[row] * r + m[4 + row] * g + m[8 + row] * b + m[12 + row] }

    @Test fun neutralColorIsIdentity() {
        val out = apply(Render.colorMatrix(Adjust(), Filter.NONE), .2f, .5f, .9f)
        assertEquals(.2f, out[0], 1e-4f); assertEquals(.5f, out[1], 1e-4f); assertEquals(.9f, out[2], 1e-4f)
    }

    @Test fun monoFilterGivesGrey() {
        val out = apply(Render.colorMatrix(Adjust(), Filter.MONO), .2f, .5f, .9f)
        assertEquals(out[0], out[1], 1e-4f); assertEquals(out[1], out[2], 1e-4f)
    }

    @Test fun brightnessAndContrast() {
        assertEquals(.75f, apply(Render.colorMatrix(Adjust(brightness = .5f), Filter.NONE), .5f, .5f, .5f)[0], 1e-4f)
        assertEquals(.5f, apply(Render.colorMatrix(Adjust(contrast = .8f), Filter.NONE), .5f, .5f, .5f)[0], 1e-4f)
    }

    @Test fun fadesCoverStartAndEnd() {
        val c = clip("a").copy(fadeIn = FadeStyle.BLACK, fadeOut = FadeStyle.WHITE, fadeMs = 1_000)
        assertEquals(1f, Render.fadeAt(c, 0).amount, 1e-4f)
        assertEquals(0f, Render.fadeAt(c, 5_000).amount, 1e-4f)
        assertEquals(1f, Render.look(c, null, 0).black, 1e-4f)
        assertEquals(1f, Render.look(c, null, 10_000).white, 1e-4f)
    }

    @Test fun transitionsCoverBothSidesOfTheCut() {
        val a = clip("a")
        val b = clip("b").copy(transition = Transition.ZOOM, transitionMs = 1_000)
        assertEquals(1f, Render.look(a, b, 9_000).zoom, 1e-4f)
        assertTrue(Render.look(a, b, 9_900).zoom > 1.3f)
        assertTrue(Render.look(b, null, 0).zoom > 1.3f)
        assertEquals(1f, Render.look(b, null, 600).zoom, 1e-4f)
        // The first clip has nothing to come from.
        assertEquals(1f, Render.look(b, null, 0, first = true).zoom, 1e-4f)
    }

    @Test fun dissolveOnlyAffectsTheIncomingClip() {
        val a = clip("a")
        val b = clip("b").copy(transition = Transition.DISSOLVE, transitionMs = 1_000)
        assertEquals(0f, Render.look(a, b, 9_999).previous, 1e-4f)
        assertEquals(1f, Render.look(b, null, 0).previous, 1e-4f)
        assertEquals(.5f, Render.look(b, null, 500).previous, 1e-4f)
        assertEquals(0f, Render.look(b, null, 1_000).previous, 1e-4f)
    }

    @Test fun everyEffectChangesThePicture() {
        for (fx in Fx.values().filter { it != Fx.NONE }) {
            val c = clip("a").copy(fx = fx, fxAmount = 1f)
            val changed = (0L..2_000L step 33).any { Render.look(c, null, it).copy(time = 0f) != Look() }
            if (!changed) throw AssertionError("$fx does nothing")
        }
    }

    @Test fun volumeEnvelopeInterpolatesAndSurvivesSplit() {
        val points = listOf(Point(8_000, 0f), Point(2_000, 1f))
        assertEquals(1f, Render.envelopeAt(points, 0), 1e-4f)
        assertEquals(.5f, Render.envelopeAt(points, 5_000), 1e-4f)
        assertEquals(0f, Render.envelopeAt(points, 9_000), 1e-4f)
        val c = clip("a").copy(envelope = points, speed = 2f)
        assertEquals(.5f, Render.clipGain(c, 2_500), 1e-4f)
        val halves = Timeline.split(project(c), 2_500, "n").clips
        assertEquals(.5f, Render.clipGain(halves[1], 0), 1e-4f)
    }

    @Test fun laterTrackIsLimitedByTheRemainingTime() {
        val t = AudioTrack("v", "u", "n", 60_000, startMs = 8_000)
        assertEquals(2_000L, t.playMs(10_000))
        assertEquals(0L, t.playMs(5_000))
    }

    @Test fun silenceFileHasTheRequestedLength() {
        val f = File.createTempFile("silence", ".wav")
        Silence.write(f, 1_500)
        val bytes = f.readBytes()
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals("WAVE", String(bytes, 8, 4))
        assertEquals(44L + 1_500 * 44_100 / 1000 * 2, f.length())
        f.delete()
    }

    @Test fun versionOneVoiceIsKept() {
        val old = """{"id":"p","name":"n","voice":{"uri":"file:///v.m4a","name":"Voice-over","source":900}}"""
        assertEquals(1, ProjectCodec.decode(old).voices.size)
    }

    @Test fun audioEnvelopeAndTextAlpha() {
        assertEquals(.5f, Render.gain(1f, 500, 10_000, 1_000, 0), 1e-4f)
        assertEquals(.25f, Render.gain(.5f, 9_500, 10_000, 0, 1_000), 1e-4f)
        val t = TextLayer("t", "hi", 1_000, 3_000)
        assertEquals(0f, Render.textAlpha(t, 999), 0f)
        assertEquals(1f, Render.textAlpha(t, 2_000), 0f)
        assertEquals(0f, Render.textAlpha(t, 3_000), 0f)
    }

    @Test fun audioTrackIsCutToProjectLength() {
        val a = AudioTrack("m", "u", "n", 60_000, trimStartMs = 55_000)
        assertEquals(5_000L, a.playMs(30_000))
        assertEquals(2_000L, a.playMs(2_000))
    }

    @Test fun outputSizesAreEven() {
        assertEquals(1080 to 1920, Aspect.PORTRAIT.size(1080))
        assertEquals(1280 to 720, Aspect.LANDSCAPE.size(720))
        Aspect.values().forEach { a -> a.size(721).let { assertTrue(it.first % 2 == 0 && it.second % 2 == 0) } }
    }

    @Test fun projectRoundTrips() {
        val p = Project(
            "p1", "My \"trip\" \\ 旅行\n2", 42, Aspect.SQUARE,
            listOf(clip("a").copy(
                speed = 1.5f, flip = true, adjust = Adjust(.1f, -.2f, .3f, -.4f), filter = Filter.CINEMA, fadeIn = FadeStyle.WHITE,
                transition = Transition.WHIP, fx = Fx.VHS, fxAmount = .3f, audioFadeInMs = 250, envelope = listOf(Point(5, .5f)),
            )),
            listOf(TextLayer("t", "Hello", 0, 1000, color = -65536, background = true, fade = false)),
            AudioTrack("music", "content://m", "song", 1000, 5, 10, .5f, 100, 200, listOf(Point(1, 2f))),
            listOf(AudioTrack("v1", "file:///v", "Take 1", 900, startMs = 300)),
        )
        assertEquals(p, ProjectCodec.decode(ProjectCodec.encode(p)))
    }

    @Test fun damagedProjectFallsBackToBackup() {
        val root = Files.createTempDirectory("store").toFile()
        val store = ProjectStore(root)
        store.save(project(clip("a")).copy(name = "first"))
        store.save(project(clip("a")).copy(name = "second"))
        File(store.dir("p1"), "project.json").writeText("{\"id\":\"p1\",\"na")
        val loaded = store.load("p1")
        assertNotNull(loaded)
        assertEquals("first", loaded!!.name)
        root.deleteRecursively()
    }

    @Test fun duplicateAndDeleteProjects() {
        val root = Files.createTempDirectory("store").toFile()
        val store = ProjectStore(root)
        store.save(project(clip("a")))
        File(store.dir("p1"), "voice.m4a").writeText("x")
        val copy = store.duplicate("p1", "p2", 99)!!
        assertEquals("Test copy", copy.name)
        assertTrue(File(store.dir("p2"), "voice.m4a").exists())
        assertEquals(listOf("p2", "p1"), store.list().map { it.id })
        store.delete("p1")
        assertEquals(listOf("p2"), store.list().map { it.id })
        root.deleteRecursively()
    }
}
