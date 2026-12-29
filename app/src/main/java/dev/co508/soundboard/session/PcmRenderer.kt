package dev.co508.soundboard.session

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/** Stereo samples in [-1,1], addressed by source milliseconds; outside source returns silence. */
interface PcmSource : AutoCloseable {
    fun sample(
        sourceMs: Double,
        channel: Int,
    ): Double

    override fun close() {}
}

/**
 * A single deterministic renderer backs AudioTrack, isolated previews and WAV exports.
 * No wall clock, Android classes, original-file writes or temporary sleep timer lives here.
 */
class PcmRenderer(
    timeline: Timeline,
    private val sources: Map<String, PcmSource>,
    val sampleRate: Int = 48_000,
) {
    @Volatile var timeline: Timeline = timeline
        private set

    fun updateTimeline(value: Timeline) {
        timeline = value
    }

    var frame: Long = 0
        private set
    val totalFrames: Long = timeline.session.durationMs * sampleRate / 1000
    private var duck = 1.0
    private var duckTarget = 1.0
    private var nextDetectionFrame = 0L
    private val ducking = timeline.session.ducking
    private val voice get() = timeline.tracks.find { it.track.id == ducking.voiceTrackId }
    private val muted =
        java.util.concurrent.ConcurrentHashMap
            .newKeySet<String>()

    fun mute(
        id: String,
        value: Boolean,
    ) {
        if (value) muted += id else muted -= id
    }

    /** Reconstruct the detector history without advancing or modifying the main transport. */
    fun seek(
        targetFrame: Long,
        cancelled: () -> Boolean = { false },
    ) {
        frame = 0
        duck = 1.0
        nextDetectionFrame = 0
        val target = targetFrame.coerceIn(0, totalFrames)
        if (ducking.enabled) {
            val quantum = maxOf(1, sampleRate / 100)
            while (frame < target) {
                if (cancelled()) throw InterruptedException("Cancelled")
                val count = minOf(quantum.toLong(), target - frame).toInt()
                updateDuck(count)
                frame += count
            }
        }
        frame = target
    }

    /** Returns number of interleaved stereo frames written, never beyond the session. */
    fun render(
        output: FloatArray,
        requestedFrames: Int = output.size / 2,
    ): Int {
        require(requestedFrames >= 0 && requestedFrames * 2 <= output.size)
        val count = minOf(requestedFrames.toLong(), totalFrames - frame).toInt()
        for (i in 0 until count) {
            updateDuck(1)
            val ms = frame * 1000.0 / sampleRate
            var left = 0.0
            var right = 0.0
            timeline.tracks.forEach { scheduled ->
                if (scheduled.track.id !in muted) {
                    val source = sources[scheduled.track.id] ?: error("Missing decoded audio: ${scheduled.track.name}")
                    val reduction = if (ducking.enabled && scheduled.track.id in ducking.targetTrackIds) duck else 1.0
                    scheduled.voicesAt(ms) { at, gain ->
                        left += source.sample(at, 0) * gain * reduction
                        right += source.sample(at, 1) * gain * reduction
                    }
                }
            }
            val master = timeline.finalGainAt(ms)
            left *= master
            right *= master
            // Linked-channel instantaneous peak limiter, preserving stereo balance.
            // Only attenuates peaks above full scale; it does not boost quiet audio.
            val peak = maxOf(1.0, abs(left), abs(right))
            output[i * 2] = (left / peak).toFloat()
            output[i * 2 + 1] = (right / peak).toFloat()
            frame++
        }
        return count
    }

    private fun updateDuck(frames: Int) {
        val voice = voice
        if (!ducking.enabled || voice == null) return
        if (frame >= nextDetectionFrame) {
            val source = sources[voice.track.id] ?: error("Missing voice source")
            val ms = frame * 1000.0 / sampleRate
            var energy = 0.0
            var crossings = 0
            var previous = 0.0
            // 20 ms energy + zero-crossing detector on the designated voice stem.
            // It is deliberately local/offline; this is not language recognition.
            repeat(160) { i ->
                var value = 0.0
                voice.voicesAt(ms + i / 8.0) { at, gain -> value += source.sample(at, 0) * gain }
                energy += value * value
                if ((value >= 0) != (previous >= 0)) crossings++
                previous = value
            }
            val rms = sqrt(energy / 160)
            val active = voice.track.id !in muted && rms >= 10.0.pow(ducking.thresholdDb / 20) && crossings in 1..100
            duckTarget = if (active) ducking.remainingVolume else 1.0
            nextDetectionFrame = frame + sampleRate / 100
        }
        val duration = if (duckTarget < duck) ducking.attackMs else ducking.releaseMs
        val amount = if (duration == 0L) 1.0 else frames * 1000.0 / sampleRate / duration
        val step = (1.0 - ducking.remainingVolume) * amount
        duck = if (duck < duckTarget) minOf(duckTarget, duck + step) else maxOf(duckTarget, duck - step)
    }
}

/** Streaming standard PCM16 stereo WAV. Reject RIFF overflow instead of writing a corrupt file. */
object WavExport {
    fun render(
        renderer: PcmRenderer,
        output: OutputStream,
        cancelled: () -> Boolean = { false },
        progress: (Double) -> Unit = {},
    ) {
        val bytes = renderer.totalFrames * 4
        require(bytes <= 0xffff_ffffL - 36) { "WAV export exceeds the 4 GiB RIFF limit; choose a shorter session" }
        require(renderer.frame == 0L) { "Export must begin at session time zero" }
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header
            .put("RIFF".toByteArray())
            .putInt((bytes + 36).toInt())
            .put("WAVEfmt ".toByteArray())
            .putInt(16)
            .putShort(1)
            .putShort(2)
            .putInt(renderer.sampleRate)
            .putInt(renderer.sampleRate * 4)
            .putShort(4)
            .putShort(16)
            .put("data".toByteArray())
            .putInt(bytes.toInt())
        output.write(header.array())
        val samples = FloatArray(2048)
        val encoded = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        while (renderer.frame < renderer.totalFrames) {
            if (cancelled()) throw InterruptedException("Export cancelled")
            val frames = renderer.render(samples)
            encoded.clear()
            repeat(frames * 2) { encoded.putShort((samples[it].coerceIn(-1f, 1f) * 32767).toInt().toShort()) }
            output.write(encoded.array(), 0, frames * 4)
            progress(renderer.frame.toDouble() / renderer.totalFrames)
        }
        output.flush()
    }
}
