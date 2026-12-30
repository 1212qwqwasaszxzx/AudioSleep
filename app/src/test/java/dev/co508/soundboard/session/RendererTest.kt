package dev.co508.soundboard.session

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RendererTest {
    private fun stem(id: String) = MixTrack(id = id, name = id, uri = "test:$id", sourceDurationMs = 2000)

    @Test fun speechReductionIsRelativeToScheduledGainAndRestoresSmoothly() {
        val voice = stem("voice")
        val background =
            stem("background").copy(
                volume = .4,
                changes =
                    listOf(
                        VolumeChange(trigger = Trigger(500), target = .8, transitionMs = 100),
                    ),
            )
        val session =
            MixSession(
                durationMs = 2000,
                tracks = listOf(voice, background),
                ducking = SpeechReduction(true, "voice", setOf("background"), .25, 100, 200, -40.0),
            )
        val sources =
            mapOf(
                "voice" to
                    object : PcmSource {
                        override fun sample(
                            sourceMs: Double,
                            channel: Int,
                        ): Double =
                            if (sourceMs in 200.0..999.9) {
                                if ((sourceMs / 2).toInt() % 2 == 0) .02 else -.02
                            } else {
                                0.0
                            }
                    },
                "background" to
                    object : PcmSource {
                        override fun sample(
                            sourceMs: Double,
                            channel: Int,
                        ) = .5
                    },
            )
        val timeline = Timeline.compile(session)
        val output = FloatArray(4000)
        PcmRenderer(timeline, sources, 1000).render(output)
        assertEquals(.2f, output[100 * 2], .001f)
        // Voice has +.02 at 400/800; background goes .4→.8, both reduced to 25%.
        assertEquals(.07f, output[400 * 2], .002f)
        assertEquals(.12f, output[800 * 2], .002f)
        assertTrue(output[1050 * 2] in 0.1f..0.4f)
        assertEquals(.4f, output[1300 * 2], .002f)
        val preview = PcmRenderer(timeline, sources, 1000)
        preview.seek(750)
        val part = FloatArray(800)
        preview.render(part)
        assertArrayEquals(output.copyOfRange(1500, 2300), part, 1e-6f)
    }

    @Test fun loopCrossfadeDoesNotDipForConstantSource() {
        val track =
            stem("loop").copy(
                aMs = 200,
                bMs = 1200,
                crossfadeMs = 200,
                repeat = RepeatMode.TOTAL_PLAYS,
                totalPlays = 3,
                fadeMode = FadeMode.EVERY_PLAY,
                fadeInMs = 100,
                fadeOutMs = 100,
            )
        val timeline = Timeline.compile(MixSession(durationMs = 3000, tracks = listOf(track)))
        val source =
            object : PcmSource {
                override fun sample(
                    sourceMs: Double,
                    channel: Int,
                ) = .4
            }
        val output = FloatArray(6000)
        PcmRenderer(timeline, mapOf(track.id to source), 1000).render(output)
        for (frame in 100..2499) assertEquals("frame $frame", .4f, output[frame * 2], 1e-6f)
        assertEquals(.2f, output[2550 * 2], 1e-6f)
        assertEquals(0f, output[2600 * 2], 0f)
    }

    @Test fun liveVolumeDoesNotResetRendererProgressOrAutomation() {
        val t = stem("one").copy(volume = .4, changes = listOf(VolumeChange(trigger = Trigger(500), target = .8)))
        val s = MixSession(durationMs = 1000, tracks = listOf(t))
        val renderer =
            PcmRenderer(
                Timeline.compile(s),
                mapOf(
                    t.id to
                        object : PcmSource {
                            override fun sample(
                                sourceMs: Double,
                                channel: Int,
                            ) = .5
                        },
                ),
                1000,
            )
        val first = FloatArray(500)
        renderer.render(first)
        renderer.updateTimeline(Timeline.compile(s.copy(tracks = listOf(t.copy(volume = .6)))))
        val second = FloatArray(1000)
        renderer.render(second)
        assertEquals(.3f, second[0], 1e-6f)
        assertEquals(.4f, second[500], 1e-6f)
        assertEquals(750, renderer.frame)
    }

    @Test fun bookmarksAreSourceTimesAndAreRevalidatedOnReplacement() {
        val t = stem("one").copy(bookmarks = listOf(Bookmark(sourceMs = 1500, name = "note")))
        val s = MixSession(tracks = listOf(t.copy(sourceDurationMs = 1000)))
        try {
            Timeline.compile(s)
            fail()
        } catch (e: InvalidSession) {
            assertTrue(e.problems.any { it.contains("bookmark") })
            assertTrue(e.problems.any { it.contains("A must precede") })
        }
    }

    @Test fun aSliderGestureIsOneUndoStep() {
        val original = MixSession()
        val history = SessionHistory(original)
        repeat(200) { history.edit(original.copy(masterVolume = it / 200.0), group = "master") }
        history.endGroup()
        assertEquals(original, history.undo())
        assertEquals(.995, history.redo().masterVolume, 1e-9)
    }

    @Test fun riffOverflowIsRejectedBeforeWriting() {
        val s = MixSession(durationMs = 7 * 24 * 60 * 60 * 1000L)
        val bytes = java.io.ByteArrayOutputStream()
        try {
            WavExport.render(PcmRenderer(Timeline.compile(s), emptyMap()), bytes)
            org.junit.Assert.fail()
        } catch (
            e: IllegalArgumentException,
        ) {
            assertTrue(e.message!!.contains("4 GiB"))
        }
        assertEquals(0, bytes.size())
    }

    @Test fun truncatedCrossfadeFadesEveryVoiceAtTheFinalBoundary() {
        val track =
            stem("loop").copy(
                bMs = 1000,
                repeat = RepeatMode.DURATION,
                repeatDurationMs = 850,
                crossfadeMs = 200,
                fadeOutMs = 100,
                fadeMode = FadeMode.EVERY_PLAY,
            )
        val scheduled = Timeline.compile(MixSession(durationMs = 2000, tracks = listOf(track))).tracks.single()
        var gain = 0.0
        scheduled.voicesAt(840.0) { _, value -> gain += value }
        assertEquals(.1, gain, 1e-9)
    }
}
