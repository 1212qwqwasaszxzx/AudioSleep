package dev.co508.soundboard.session

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TimelineTest {
    private fun track(
        id: String = "voice",
        duration: Long = 1000,
    ) = MixTrack(id = id, name = id, uri = "content://test/$id", sourceDurationMs = duration)

    private fun session(
        vararg tracks: MixTrack,
        duration: Long = 10_000,
    ) = MixSession(durationMs = duration, tracks = tracks.toList())

    private fun voices(
        t: ScheduledTrack,
        at: Double,
    ): List<Pair<Double, Double>> = buildList { t.voicesAt(at) { source, gain -> add(source to gain) } }

    private fun rejects(
        s: MixSession,
        text: String,
    ) {
        try {
            Timeline.compile(s)
            fail("Expected invalid session")
        } catch (
            e: InvalidSession,
        ) {
            assertTrue(e.message, e.message!!.contains(text))
        }
    }

    @Test fun meditationScenarioAndDynamicEffectiveEnd() {
        val voice = track(duration = 600_000)
        val background =
            track("background", 10_000).copy(
                repeat = RepeatMode.SESSION,
                volume = .4,
                changes =
                    listOf(
                        VolumeChange(trigger = Trigger(afterTrackId = voice.id), target = 1.0, transitionMs = 15_000),
                    ),
            )
        val noise =
            track("noise", 10_000).copy(
                repeat = RepeatMode.SESSION,
                volume = .3,
                changes = listOf(VolumeChange(trigger = Trigger(60_000, voice.id), target = .8, transitionMs = 2000)),
            )
        val s = session(voice, noise, background, duration = 1_700_000)
        val t = Timeline.compile(s)
        assertEquals(600_000, t.tracks[0].endMs)
        assertEquals(.7, t.tracks[2].volumeAt(607_500.0), 1e-9)
        assertEquals(.55, t.tracks[1].volumeAt(661_000.0), 1e-9)
        val changed = Timeline.compile(s.copy(tracks = listOf(voice.copy(bMs = 500_000), noise, background)))
        assertEquals(560_000, changed.tracks[1].changes[0].atMs)
    }

    @Test fun overlapCountsTotalPlaysIncludingFirst() {
        val t =
            Timeline
                .compile(
                    session(track().copy(repeat = RepeatMode.TOTAL_PLAYS, totalPlays = 3, crossfadeMs = 100)),
                ).tracks[0]
        assertEquals(2800, t.endMs)
        val pair = voices(t, 950.0)
        assertEquals(2, pair.size)
        assertEquals(1.0, pair.sumOf { it.second }, 1e-9)
        assertTrue(voices(t, 2800.0).isEmpty())
    }

    @Test fun durationTruncatesLastIterationAndAppliesFinalFade() {
        val t =
            Timeline
                .compile(
                    session(track().copy(repeat = RepeatMode.DURATION, repeatDurationMs = 1250, fadeOutMs = 100)),
                ).tracks[0]
        assertEquals(1250, t.endMs)
        assertEquals(200.0, voices(t, 1200.0).single().first, 0.0)
        assertEquals(.5, voices(t, 1200.0).single().second, 1e-9)
    }

    @Test fun independentlyDisabledAndDifferentFades() {
        val s = session(track(duration = 2000).copy(fadeInMs = 500, fadeOutMs = 600))
        val t = Timeline.compile(s).tracks[0]
        assertEquals(.5, voices(t, 250.0).single().second, 1e-9)
        assertEquals(.5, voices(t, 1700.0).single().second, 1e-9)
        val off = Timeline.compile(s.copy(tracks = listOf(s.tracks[0].copy(fadeInMs = 0)))).tracks[0]
        assertEquals(1.0, voices(off, 0.0).single().second, 0.0)
    }

    @Test fun crossfadeReplacesInternalFades() {
        val t =
            Timeline
                .compile(
                    session(
                        track().copy(
                            repeat = RepeatMode.TOTAL_PLAYS,
                            totalPlays = 2,
                            crossfadeMs = 200,
                            fadeInMs = 200,
                            fadeOutMs = 200,
                            fadeMode = FadeMode.EVERY_PLAY,
                        ),
                    ),
                ).tracks[0]
        assertEquals(1.0, voices(t, 900.0).sumOf { it.second }, 1e-9)
        assertEquals(.5, voices(t, 1700.0).single().second, 1e-9)
    }

    @Test fun startsCanDependOnOtherEndsWithDelay() {
        val t = Timeline.compile(session(track(), track("next").copy(start = Trigger(300, "voice"))))
        assertEquals(1300, t.tracks[1].startMs)
        assertEquals(2300, t.tracks[1].endMs)
    }

    @Test fun rejectsCircularStartsAndAutomation() {
        rejects(
            session(
                track().copy(start = Trigger(afterTrackId = "b")),
                track("b").copy(start = Trigger(afterTrackId = "voice")),
            ),
            "Circular",
        )
        rejects(
            session(track().copy(changes = listOf(VolumeChange(trigger = Trigger(afterTrackId = "voice"))))),
            "Circular",
        )
    }

    @Test fun rejectsOverlapAndInvalidFades() {
        rejects(session(track().copy(fadeInMs = 500, fadeOutMs = 600)), "fade-in plus")
        rejects(session(track().copy(repeat = RepeatMode.SESSION, crossfadeMs = 501)), "half")
        rejects(
            session(
                track().copy(
                    changes =
                        listOf(
                            VolumeChange(trigger = Trigger(100), transitionMs = 500),
                            VolumeChange(trigger = Trigger(200)),
                        ),
                ),
            ),
            "overlap",
        )
    }

    @Test fun sessionEndTruncatesTracksAndFinalEnvelope() {
        val t = Timeline.compile(session(track(duration = 10_000), duration = 1500).copy(finalFadeMs = 500))
        assertEquals(1500, t.tracks[0].endMs)
        assertEquals(.5, t.finalGainAt(1250.0), 0.0)
        assertEquals(0.0, t.finalGainAt(1500.0), 0.0)
    }

    @Test fun disabledTracksAreSilent() {
        val t = Timeline.compile(session(track().copy(enabled = false))).tracks[0]
        assertTrue(voices(t, 100.0).isEmpty())
    }

    @Test fun sessionRoundTripAndRemovedTrackUndoRedo() {
        val t =
            track().copy(
                fadeInMs = 100,
                fadeOutMs = 300,
                bookmarks = listOf(Bookmark(sourceMs = 123, name = "Start", note = "note")),
                changes = listOf(VolumeChange(trigger = Trigger(100), target = .3)),
            )
        val s = session(t).copy(ducking = SpeechReduction(voiceTrackId = t.id))
        assertEquals(s, Json.decodeFromString<MixSession>(Json.encodeToString(s)))
        val h = SessionHistory(s)
        h.edit(s.copy(tracks = emptyList()))
        assertEquals(s, h.undo())
        assertEquals(0, h.redo().tracks.size)
        assertNotEquals(s.id, s.duplicate().id)
        assertEquals(s.tracks, s.duplicate().tracks)
    }

    @Test fun sleepCountdownFreezesButWallDeadlineDoesNot() {
        val countdown = SleepTimer.Countdown(1000, 200)
        assertEquals(sleepDeadline(countdown, 900, 1000), sleepDeadline(countdown, 900, 5000))
        assertEquals(.5, sleepDeadline(countdown, 900, 5000)!!.gain, 1e-9)
        val wall = SleepTimer.WallClock(2000, 200)
        assertEquals(0, sleepDeadline(wall, 0, 3000)!!.remainingMs)
        try {
            validateTimer(100, 200)
            fail()
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun rendererAndWavUseExactlyTheSameSamplesAndLimiter() {
        val s = session(track(), track("b"), duration = 1000).copy(masterVolume = .8, finalFadeMs = 200)
        val sources =
            s.tracks.associate {
                it.id to
                    object : PcmSource {
                        override fun sample(
                            sourceMs: Double,
                            channel: Int,
                        ) = .9
                    }
            }
        val timeline = Timeline.compile(s)
        val renderer = PcmRenderer(timeline, sources, sampleRate = 1000)
        val samples = FloatArray(2000)
        assertEquals(1000, renderer.render(samples))
        assertEquals(1f, samples[0], 0f)
        assertEquals(.36f, samples[1900], 1e-6f)
        val stream = ByteArrayOutputStream()
        WavExport.render(PcmRenderer(timeline, sources, 1000), stream)
        val bytes = stream.toByteArray()
        assertEquals(4044, bytes.size)
        assertEquals("RIFF", String(bytes, 0, 4))
        val data = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { assertEquals((it * 32767).toInt().toShort(), data.short) }
    }

    @Test fun chunkingAndSeekAreConsistent() {
        val t = Timeline.compile(session(track().copy(repeat = RepeatMode.SESSION), duration = 2000))
        val sources =
            mapOf(
                "voice" to
                    object : PcmSource {
                        override fun sample(
                            sourceMs: Double,
                            channel: Int,
                        ) = sourceMs / 2000
                    },
            )
        val whole = FloatArray(4000)
        PcmRenderer(t, sources, 1000).render(whole)
        val preview = PcmRenderer(t, sources, 1000)
        preview.seek(950)
        val part = FloatArray(400)
        preview.render(part)
        assertArrayEquals(whole.copyOfRange(1900, 2300), part, 0f)
    }

    @Test fun exportCancellationPropagates() {
        val t = Timeline.compile(session(track()))
        try {
            WavExport.render(PcmRenderer(t, emptyMap()), ByteArrayOutputStream(), cancelled = { true })
            fail()
        } catch (
            _: InterruptedException,
        ) {
        }
    }
}
