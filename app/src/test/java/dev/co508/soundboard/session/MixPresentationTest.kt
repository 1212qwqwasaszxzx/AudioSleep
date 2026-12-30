package dev.co508.soundboard.session

import dev.co508.soundboard.data.Sound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MixPresentationTest {
    @Test fun friendlyTimesRetainMillisecondsExactly() {
        assertEquals(500L, parseMixTime("0:00.500"))
        assertEquals(600L, parseMixTime("0:00.600"))
        assertEquals(15_250L, parseMixTime("0:15.250"))
        assertEquals(3_723_004L, parseMixTime("1:02:03.004"))
        assertEquals(60_000L, parseMixTime("1:00"))
        assertEquals(15_000L, parseMixTime("15"))
    }

    @Test fun malformedOrOutOfBoundsTimesDoNotBecomeSilentZeroes() {
        listOf("", "-1", "0:60", "1:60:00", "0:00.0001", "abc", "999999999999999999999", "169:00:00", "1::2").forEach {
            assertNull(it, parseMixTime(it))
        }
    }

    @Test fun displayedTimesCanBeEditedWithoutLosingPrecision() {
        listOf(0L, 1, 500, 600, 15_250, 3_723_004, 604_800_000).forEach { assertEquals(it, parseMixTime(editTime(it))) }
    }

    @Test fun originalLibraryNameVolumeAndFileReferenceSurviveMigration() {
        val sound = Sound(id = "old", uri = "content://audio/noise", name = "White noise", volumePercent = 30)
        val track = libraryTrack(sound, 10_000)
        assertEquals(sound.name, track.name)
        assertEquals(sound.uri, track.uri)
        assertEquals(.3, track.volume, 0.0)
        assertEquals(0L, track.aMs)
        assertEquals(10_000L, track.bMs)
    }

    @Test fun plainLanguageEndTriggerMatchesTheActualTimeline() {
        val voice = MixTrack(id = "voice", name = "Meditation", uri = "test:voice", sourceDurationMs = 600_000)
        val change = VolumeChange(trigger = Trigger(60_000, voice.id), target = .8, transitionMs = 15_000)
        val background =
            MixTrack(
                id = "noise",
                name = "White noise",
                uri = "test:noise",
                sourceDurationMs = 10_000,
                volume = .3,
                repeat = RepeatMode.SESSION,
                changes = listOf(change),
            )
        val session = MixSession(tracks = listOf(voice, background))
        val timeline = Timeline.compile(session)
        assertEquals(
            660_000L,
            timeline.tracks[1]
                .changes
                .single()
                .atMs,
        )
        val summary = volumeChangeSummary(background, change, session.tracks)
        assertTrue(summary.contains("1 min after Meditation ends"))
        assertTrue(summary.contains("80% over 15 s"))
    }

    @Test fun immediateChangeSummaryDoesNotImplyAnUnrequestedFade() {
        val track = MixTrack(name = "Background", uri = "test", sourceDurationMs = 10_000)
        assertTrue(volumeChangeSummary(track, VolumeChange(), listOf(track)).endsWith("100% immediately"))
    }
}
