package dev.co508.soundboard.session

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The renderer advances by sample frames; AudioTrack's consumed frames drive the visible clock. */
class SessionTransport(
    private val context: Context,
    private val scope: CoroutineScope,
    private val focus: SessionAudioFocus,
) {
    enum class Mode { STOPPED, PLAYING, PAUSED, PREVIEW }

    data class State(
        val mode: Mode = Mode.STOPPED,
        val positionMs: Long = 0,
        val error: String? = null,
    )

    private val mutable = MutableStateFlow(State())
    val state = mutable.asStateFlow()

    @Volatile private var audio: AudioTrack? = null

    @Volatile private var mode = Mode.STOPPED

    @Volatile var timer: SleepTimer? = null

    @Volatile private var focusGain = 1f
    private var resumeOnFocus = false
    private var job: Job? = null
    private var endMs: Long = 0

    @Volatile private var generation = 0L
    private val wake =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AudioSleep:Session")
    private val onFocusChanged: (Int) -> Unit = { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocus = false
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocus = mode == Mode.PLAYING
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                focusGain = .2f
                audio?.setVolume(.2f)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                focusGain = 1f
                audio?.setVolume(1f)
                if (resumeOnFocus) resume()
                resumeOnFocus =
                    false
            }
        }
    }
    private val noisyReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    resumeOnFocus = false
                    pause()
                }
            }
        }

    init {
        context.registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    fun start(
        renderer: PcmRenderer,
        fromMs: Long = 0,
        untilMs: Long = renderer.timeline.session.durationMs,
        preview: Boolean = false,
    ) {
        stop()
        if (!focus.request(this, onFocusChanged)) {
            mutable.value = State(error = "Another app has audio focus. Try playback again.")
            return
        }
        endMs = untilMs
        val run = generation
        mode = if (preview) Mode.PREVIEW else Mode.PLAYING
        mutable.value = State(mode, fromMs)
        wake.acquire((untilMs - fromMs + 60_000).coerceAtLeast(60_000))
        job =
            scope.launch(Dispatchers.IO) {
                var track: AudioTrack? = null
                try {
                    renderer.seek(fromMs * renderer.sampleRate / 1000) { !isActive }
                    ensureActive()
                    if (run != generation) return@launch
                    val format =
                        AudioFormat
                            .Builder()
                            .setSampleRate(renderer.sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .build()
                    track =
                        AudioTrack
                            .Builder()
                            .setAudioAttributes(
                                AudioAttributes
                                    .Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                    .build(),
                            ).setAudioFormat(format)
                            .setTransferMode(AudioTrack.MODE_STREAM)
                            .setBufferSizeInBytes(
                                maxOf(
                                    8192,
                                    AudioTrack.getMinBufferSize(
                                        renderer.sampleRate,
                                        AudioFormat.CHANNEL_OUT_STEREO,
                                        AudioFormat.ENCODING_PCM_FLOAT,
                                    ),
                                ),
                            ).build()
                    require(track.state == AudioTrack.STATE_INITIALIZED) { "Audio output could not initialize" }
                    audio = track
                    track.setVolume(focusGain)
                    if (mode != Mode.PAUSED) track.play()
                    val samples = FloatArray(960)
                    val endFrame = minOf(renderer.totalFrames, untilMs * renderer.sampleRate / 1000)
                    var submitted = 0L
                    var previousHead = 0L
                    var consumed = 0L
                    while (isActive && mode != Mode.STOPPED && run == generation) {
                        if (mode == Mode.PAUSED) {
                            if (sleepDeadline(
                                    timer,
                                    mutable.value.positionMs,
                                    System.currentTimeMillis(),
                                )?.remainingMs ==
                                0L
                            ) {
                                break
                            }
                            delay(30)
                            continue
                        }
                        val head = track.playbackHeadPosition.toLong() and 0xffff_ffffL
                        consumed += (head - previousHead) and 0xffff_ffffL
                        previousHead = head
                        val position = fromMs + consumed * 1000 / renderer.sampleRate
                        val deadline = if (preview) null else sleepDeadline(timer, position, System.currentTimeMillis())
                        if (deadline?.remainingMs == 0L) {
                            timer = null
                            break
                        }
                        mutable.value = State(mode, position)
                        if (renderer.frame >= endFrame) {
                            if (consumed >= submitted) break
                            delay(5)
                            continue
                        }
                        val frames = renderer.render(samples, minOf(480, endFrame - renderer.frame).toInt())
                        // Timer gain is evaluated at each output frame; timer never enters renderer/export.
                        repeat(frames) { i ->
                            val renderMs = (renderer.frame - frames + i) * 1000 / renderer.sampleRate
                            val epoch =
                                System.currentTimeMillis() + ((submitted - consumed + i) * 1000 / renderer.sampleRate)
                            val gain = if (preview) 1.0 else sleepDeadline(timer, renderMs, epoch)?.gain ?: 1.0
                            samples[i * 2] = (samples[i * 2] * gain).toFloat()
                            samples[i * 2 + 1] = (samples[i * 2 + 1] * gain).toFloat()
                        }
                        var offset = 0
                        while (offset < frames * 2 && isActive) {
                            if (mode == Mode.PAUSED) {
                                delay(10)
                                continue
                            }
                            val written =
                                track.write(
                                    samples,
                                    offset,
                                    frames * 2 - offset,
                                    AudioTrack.WRITE_NON_BLOCKING,
                                )
                            check(written >= 0) { "Audio output error $written" }
                            if (written == 0) delay(2)
                            offset += written
                        }
                        submitted += frames
                    }
                } catch (e: Exception) {
                    if (isActive) mutable.value = State(error = e.message ?: "Playback failed")
                } finally {
                    track?.let {
                        runCatching {
                            it.pause()
                            it.flush()
                        }
                        it.release()
                    }
                    if (audio === track) audio = null
                    withContext(Dispatchers.Main) {
                        if (run != generation) return@withContext
                        mode = Mode.STOPPED
                        focus.abandon(this@SessionTransport)
                        if (wake.isHeld) wake.release()
                        if (mutable.value.error == null) mutable.value = State()
                    }
                }
            }
    }

    fun pause() {
        if (mode != Mode.PLAYING && mode != Mode.PREVIEW) return
        audio?.pause()
        mode = Mode.PAUSED
        if (wake.isHeld) wake.release()
        mutable.value = mutable.value.copy(mode = mode)
    }

    fun resume() {
        if (mode != Mode.PAUSED) return
        if (sleepDeadline(timer, mutable.value.positionMs, System.currentTimeMillis())?.remainingMs ==
            0L
        ) {
            stop()
            timer = null
            return
        }
        if (!focus.request(this, onFocusChanged)) return
        mode = Mode.PLAYING
        if (!wake.isHeld) wake.acquire((endMs - mutable.value.positionMs + 60_000).coerceAtLeast(60_000))
        audio?.play()
        mutable.value = mutable.value.copy(mode = mode)
    }

    fun stop() {
        generation++
        mode = Mode.STOPPED
        job?.cancel()
        audio?.pause()
        focus.abandon(this)
        if (wake.isHeld) wake.release()
        // Resources are released in the worker's finally block. Never release under a blocking write.
        mutable.value = State()
        resumeOnFocus = false
    }

    suspend fun stopAndJoin() {
        val previous = job
        stop()
        previous?.join()
    }

    fun mute(
        renderer: PcmRenderer,
        id: String,
        value: Boolean,
    ) {
        renderer.mute(id, value)
    }
}
