package dev.co508.soundboard.session

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.co508.soundboard.MainActivity
import dev.co508.soundboard.SoundboardApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(AndroidJUnit4::class)
class AndroidSessionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** Nonmusical test signal generated in the test process, never shipped as audio content. */
    private fun fixture(): File {
        val file = File(context.cacheDir, "instrumented-fixture.wav")
        val track = MixTrack(id = "fixture", name = "Test signal", uri = "test", sourceDurationMs = 2000)
        val timeline = Timeline.compile(MixSession(durationMs = 2000, tracks = listOf(track)))
        val source =
            object : PcmSource {
                override fun sample(
                    sourceMs: Double,
                    channel: Int,
                ): Double = if ((sourceMs / 2).toInt() % 2 == 0) .1 else -.1
            }
        file.outputStream().use { WavExport.render(PcmRenderer(timeline, mapOf(track.id to source)), it) }
        return file
    }

    @Test fun realCodecDecodingAtomicPersistenceAndAudioBackupRoundTrip() {
        val fixture = fixture()
        val store = SessionStore(context)
        var restored: MixSession? = null
        val original =
            MixSession(
                name = "Instrumentation",
                durationMs = 2000,
                tracks =
                    listOf(
                        MixTrack(
                            name = "Fixture",
                            uri = Uri.fromFile(fixture).toString(),
                            sourceDurationMs = 2000,
                            fadeInMs = 500,
                            fadeOutMs = 600,
                            bookmarks = listOf(Bookmark(sourceMs = 123, name = "Marker", note = "Precise note")),
                        ),
                    ),
            )
        try {
            AndroidAudio.decode(context, Uri.fromFile(fixture)).use { decoded ->
                assertEquals(2000, decoded.durationMs)
                assertTrue(decoded.peaks.any { it > .09f })
                assertEquals(.1, decoded.source.sample(100.0, 0), .002)
            }
            store.save(original)
            assertEquals(original, store.list().first { it.id == original.id })
            val archive = ByteArrayOutputStream()
            SessionBackup(context, store).write(original, true, archive) { false }
            restored =
                SessionBackup(
                    context,
                    store,
                ).read(ByteArrayInputStream(archive.toByteArray()), setOf(original.name)) { false }
            assertTrue(restored.name.contains("restored"))
            assertEquals(original.tracks[0].bookmarks, restored.tracks[0].bookmarks)
            assertTrue(restored.tracks[0].uri != original.tracks[0].uri)
            AndroidAudio.decode(context, Uri.parse(restored.tracks[0].uri)).use { decoded ->
                assertEquals(2000, decoded.durationMs)
            }
        } finally {
            store.delete(original.id)
            restored?.let { s ->
                store.delete(s.id)
                File(Uri.parse(s.tracks[0].uri).path!!).parentFile?.deleteRecursively()
            }
            fixture.delete()
        }
    }

    @Test fun audioTrackClockPauseResumeAndScreenOffService() =
        runBlocking {
            instrumentation.uiAutomation.executeShellCommand("input keyevent 224").close()
            instrumentation.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
            val activity =
                instrumentation.startActivitySync(
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            val controller = (context.applicationContext as SoundboardApp).sessions
            val original = withContext(Dispatchers.Main) { controller.session.value }
            val fixture = fixture()
            waitFor { controller.busy.value == null }
            try {
                withContext(Dispatchers.Main) {
                    controller.edit {
                        MixSession(
                            name = "Transport test",
                            durationMs = 30_000,
                            tracks =
                                listOf(
                                    MixTrack(
                                        name = "Test signal",
                                        uri = Uri.fromFile(fixture).toString(),
                                        sourceDurationMs = 2000,
                                        repeat = RepeatMode.SESSION,
                                    ),
                                ),
                        )
                    }
                    controller.play()
                }
                waitFor { controller.transport.state.value.positionMs > 300 }
                withContext(Dispatchers.Main) { controller.transport.pause() }
                delay(150)
                val pausedAt = controller.transport.state.value.positionMs
                delay(300)
                assertEquals(pausedAt, controller.transport.state.value.positionMs)
                withContext(Dispatchers.Main) { controller.transport.resume() }
                waitFor { controller.transport.state.value.positionMs > pausedAt + 200 }
                instrumentation.uiAutomation.executeShellCommand("input keyevent 3").close()
                instrumentation.uiAutomation.executeShellCommand("input keyevent 223").close()
                val screenOffAt = controller.transport.state.value.positionMs
                waitFor { controller.transport.state.value.positionMs > screenOffAt + 300 }
                assertTrue(controller.transport.state.value.error == null)
            } finally {
                withContext(Dispatchers.Main) {
                    controller.stop()
                    controller.edit { original }
                    controller.save()
                    activity.finish()
                }
                delay(500)
                fixture.delete()
                instrumentation.uiAutomation.executeShellCommand("input keyevent 224").close()
            }
        }

    private suspend fun waitFor(condition: () -> Boolean) {
        repeat(300) {
            if (condition()) return
            delay(100)
        }
        error("Timed out waiting for Android audio clock; ${System.currentTimeMillis()}")
    }
}
