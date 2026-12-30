package dev.co508.soundboard.session

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import dev.co508.soundboard.data.Sound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Application-scoped session state. Edits are snapshots; playback/export capture immutable settings. */
class SessionController(
    private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = SessionStore(context)
    private var history = SessionHistory(MixSession())
    private val mutable = MutableStateFlow(history.current)
    val session = mutable.asStateFlow()
    private val savedMutable = MutableStateFlow<List<MixSession>>(emptyList())
    val saved = savedMutable.asStateFlow()
    private val messageMutable = MutableStateFlow<String?>(null)
    val message = messageMutable.asStateFlow()
    private val busyMutable = MutableStateFlow<String?>("Loading sessions")
    val busy = busyMutable.asStateFlow()
    private val progressMutable = MutableStateFlow(0.0)
    val progress = progressMutable.asStateFlow()
    private val peaksMutable = MutableStateFlow<Map<String, FloatArray>>(emptyMap())
    val peaks = peaksMutable.asStateFlow()
    private val missingMutable = MutableStateFlow<Map<String, String>>(emptyMap())
    val missing = missingMutable.asStateFlow()
    private val focus = SessionAudioFocus(context)
    val transport = SessionTransport(context, scope, focus)
    val previewTransport = SessionTransport(context, scope, focus)
    private val decoded = mutableMapOf<String, DecodedAudio>()
    private val cachedUris = mutableMapOf<String, String>()
    private var task: Job? = null
    private var autosave: Job? = null
    private var liveRenderer: PcmRenderer? = null
    val canUndo: Boolean get() = history.canUndo
    val canRedo: Boolean get() = history.canRedo

    init {
        scope.launch {
            try {
                val sessions =
                    withContext(Dispatchers.IO) {
                        File(context.cacheDir, "session-pcm").listFiles()?.forEach { it.delete() }
                        store.list()
                    }
                savedMutable.value = sessions
                if (sessions.isNotEmpty()) {
                    setCurrent(sessions.first())
                } else {
                    persist()
                }
                checkFiles()
                if (store.loadErrors.isNotEmpty()) {
                    report(
                        "Some sessions could not be read and were retained:\n${store.loadErrors.joinToString("\n")}",
                    )
                }
            } catch (e: Exception) {
                report("Could not load sessions: ${e.message}")
            } finally {
                busyMutable.value = null
            }
        }
    }

    fun report(text: String?) {
        messageMutable.value = text
    }

    fun edit(update: (MixSession) -> MixSession) {
        if (busyMutable.value != null) return
        transport.stop()
        previewTransport.stop()
        history.edit(update(session.value))
        mutable.value = history.current
        scheduleSave()
    }

    fun liveVolume(
        id: String?,
        volume: Double,
    ) {
        if (busyMutable.value != null) return
        val next =
            if (id == null) {
                session.value.copy(masterVolume = volume)
            } else {
                session.value.copy(
                    tracks =
                        session.value.tracks.map {
                            if (it.id ==
                                id
                            ) {
                                it.copy(volume = volume)
                            } else {
                                it
                            }
                        },
                )
            }
        history.edit(next, group = "volume-${id ?: "master"}")
        mutable.value = next
        runCatching { liveRenderer?.updateTimeline(Timeline.compile(next)) }.onFailure { report(it.message) }
        scheduleSave()
    }

    fun finishVolumeEdit() {
        history.endGroup()
    }

    fun prepareWaveform(id: String) =
        work("Preparing waveform") {
            val t = session.value.tracks.firstOrNull { it.id == id } ?: return@work
            if (cachedUris[id] != t.uri) {
                transport.stopAndJoin()
                previewTransport.stopAndJoin()
                decoded.remove(id)?.close()
                val audio =
                    withContext(Dispatchers.IO) {
                        AndroidAudio.decode(context, Uri.parse(t.uri)) {
                            task?.isActive ==
                                false
                        }
                    }
                decoded[id] = audio
                cachedUris[id] = t.uri
                peaksMutable.value = peaksMutable.value + (id to audio.peaks)
            }
        }

    fun updateTrack(
        id: String,
        update: (MixTrack) -> MixTrack,
    ) = edit { s ->
        s.copy(tracks = s.tracks.map { if (it.id == id) update(it) else it })
    }

    fun undo() {
        if (busyMutable.value != null) return
        transport.stop()
        previewTransport.stop()
        mutable.value = history.undo()
        scheduleSave()
    }

    fun redo() {
        if (busyMutable.value != null) return
        transport.stop()
        previewTransport.stop()
        mutable.value = history.redo()
        scheduleSave()
    }

    private fun scheduleSave() {
        autosave?.cancel()
        autosave =
            scope.launch {
                delay(350)
                persist()
            }
    }

    private suspend fun persist(): Boolean {
        val snapshot = session.value
        try {
            withContext(Dispatchers.IO) { store.save(snapshot) }
            savedMutable.value =
                (savedMutable.value.filterNot { it.id == snapshot.id } + snapshot).sortedBy { it.name.lowercase() }
            return true
        } catch (e: Exception) {
            report("Session was not saved: ${e.message}")
            return false
        }
    }

    fun save() {
        scope.launch { if (persist()) report("Session saved") }
    }

    private fun setCurrent(s: MixSession) {
        history = SessionHistory(s)
        mutable.value = s
    }

    fun open(s: MixSession) =
        work("Opening session") {
            autosave?.join()
            transport.stopAndJoin()
            previewTransport.stopAndJoin()
            decoded.values.forEach { it.close() }
            decoded.clear()
            cachedUris.clear()
            peaksMutable.value = emptyMap()
            transport.timer = null
            setCurrent(s)
            checkFiles()
        }

    fun create() =
        work("Creating session") {
            autosave?.join()
            transport.stopAndJoin()
            previewTransport.stopAndJoin()
            transport.timer = null
            decoded.values.forEach { it.close() }
            decoded.clear()
            cachedUris.clear()
            peaksMutable.value = emptyMap()
            setCurrent(MixSession())
            persist()
            missingMutable.value = emptyMap()
        }

    fun duplicate() =
        work("Duplicating session") {
            setCurrent(session.value.duplicate())
            transport.stopAndJoin()
            previewTransport.stopAndJoin()
            persist()
        }

    fun delete(id: String) =
        work("Deleting session") {
            autosave?.join()
            withContext(Dispatchers.IO) { store.delete(id) }
            savedMutable.value = savedMutable.value.filterNot { it.id == id }
            if (session.value.id == id) {
                transport.stopAndJoin()
                previewTransport.stopAndJoin()
                setCurrent(savedMutable.value.firstOrNull() ?: MixSession())
                if (savedMutable.value.isEmpty()) persist()
                checkFiles()
            }
        }

    fun importFiles(
        uris: List<Uri>,
        replacementId: String? = null,
        library: Map<String, Sound> = emptyMap(),
    ) = work("Importing audio") {
        transport.stopAndJoin()
        previewTransport.stopAndJoin()
        for (uri in uris) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val audio = withContext(Dispatchers.IO) { AndroidAudio.decode(context, uri) { task?.isActive == false } }
            val name =
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: uri.lastPathSegment ?: "Audio"
            val old = session.value.tracks.find { it.id == replacementId }
            val t =
                old?.copy(uri = uri.toString(), sourceDurationMs = audio.durationMs)
                    ?: library[uri.toString()]?.let { libraryTrack(it, audio.durationMs) }
                    ?: MixTrack(name = name, uri = uri.toString(), sourceDurationMs = audio.durationMs)
            decoded.remove(t.id)?.close()
            decoded[t.id] = audio
            cachedUris[t.id] = t.uri
            peaksMutable.value = peaksMutable.value + (t.id to audio.peaks)
            history.edit(
                session.value.copy(
                    tracks =
                        if (old ==
                            null
                        ) {
                            session.value.tracks + t
                        } else {
                            session.value.tracks.map { if (it.id == t.id) t else it }
                        },
                ),
            )
            mutable.value = history.current
            missingMutable.value = missingMutable.value - t.id
            persist()
            if (replacementId != null) break
        }
        persist()
        val problems = validationProblems()
        report(
            if (problems.isEmpty()) {
                "Audio imported; originals are unchanged"
            } else {
                "Settings preserved. Please adjust:\n${problems.joinToString(
                    "\n",
                )}"
            },
        )
    }

    fun importLibrary(sounds: List<Sound>) {
        val additions = sounds.filterNot { sound -> session.value.tracks.any { it.uri == sound.uri } }
        if (additions.isEmpty()) {
            report("These sounds are already in My mix")
            return
        }
        importFiles(additions.map { Uri.parse(it.uri) }, library = additions.associateBy { it.uri })
    }

    fun saveTrack(
        track: MixTrack,
        playAfter: Boolean,
    ) {
        updateTrack(track.id) { track }
        if (playAfter) play() else report("Changes saved. Tap Play mix to hear them from the start.")
    }

    fun validationProblems(): List<String> =
        try {
            Timeline.compile(session.value)
            emptyList()
        } catch (e: InvalidSession) {
            e.problems
        }

    private suspend fun checkFiles(snapshot: MixSession = session.value) {
        val errors =
            withContext(Dispatchers.IO) {
                snapshot.tracks
                    .mapNotNull { t ->
                        try {
                            context.contentResolver.openFileDescriptor(Uri.parse(t.uri), "r").use { requireNotNull(it) }
                            null
                        } catch (
                            e: Exception,
                        ) {
                            t.id to
                                "File unavailable or access lost. Choose Replace file. ${e.message.orEmpty()}"
                        }
                    }.toMap()
            }
        missingMutable.value = errors
    }

    private suspend fun renderer(snapshot: MixSession = session.value): PcmRenderer {
        val timeline = Timeline.compile(snapshot)
        checkFiles(snapshot)
        require(missingMutable.value.isEmpty()) { "Some files are unavailable. Replace them before playback/export." }
        snapshot.tracks.forEach { t ->
            if (cachedUris[t.id] != t.uri) {
                decoded.remove(t.id)?.close()
                busyMutable.value = "Preparing ${t.name}"
                val audio =
                    withContext(Dispatchers.IO) {
                        AndroidAudio.decode(context, Uri.parse(t.uri)) {
                            task?.isActive ==
                                false
                        }
                    }
                if (kotlin.math.abs(audio.durationMs - t.sourceDurationMs) > 5) {
                    audio.close()
                    error("${t.name}: file duration changed. Choose Replace file to revalidate its settings.")
                }
                decoded[t.id] = audio
                cachedUris[t.id] = t.uri
                peaksMutable.value = peaksMutable.value + (t.id to audio.peaks)
            }
        }
        return PcmRenderer(timeline, decoded.mapValues { it.value.source })
    }

    fun play() {
        if (transport.state.value.mode ==
            SessionTransport.Mode.PAUSED
        ) {
            previewTransport.stop()
            transport.resume()
            return
        }
        work("Preparing playback") {
            previewTransport.stopAndJoin()
            transport.stopAndJoin()
            (context.applicationContext as dev.co508.soundboard.SoundboardApp).engine.pauseAll()
            liveRenderer = renderer()
            transport.start(requireNotNull(liveRenderer))
            SessionPlaybackService.start(context)
        }
    }

    fun restart() {
        stop()
        play()
    }

    fun stop() {
        transport.timer = null
        transport.stop()
        previewTransport.stop()
    }

    fun toggleTrack(
        id: String,
        mute: Boolean,
    ) {
        liveRenderer?.let { transport.mute(it, id, mute) }
    }

    fun preview(
        fromMs: Long,
        durationMs: Long = 6000,
        snapshot: MixSession = session.value,
    ) = work("Preparing transition preview") {
        transport.pause()
        previewTransport.stopAndJoin()
        (context.applicationContext as dev.co508.soundboard.SoundboardApp).engine.pauseAll()
        val renderer = renderer(snapshot)
        val from = fromMs.coerceIn(0, snapshot.durationMs - 1)
        previewTransport.start(renderer, from, minOf(snapshot.durationMs, from + durationMs), preview = true)
        SessionPlaybackService.start(context)
        report("Preview has an independent clock. Main session remains paused at its original position.")
    }

    fun audition(id: String) {
        val track = session.value.tracks.firstOrNull { it.id == id } ?: return
        auditionDraft(track)
    }

    fun auditionDraft(track: MixTrack) {
        val duration = track.bMs - track.aMs
        if (duration <= 0) {
            report("Start must be before End")
            return
        }
        val solo =
            session.value.copy(
                durationMs = duration,
                finalFadeMs = 0,
                ducking = SpeechReduction(),
                tracks =
                    listOf(
                        track.copy(
                            start = Trigger(),
                            repeat = RepeatMode.ONCE,
                            crossfadeMs = 0,
                            changes = emptyList(),
                            enabled = true,
                        ),
                    ),
            )
        preview(0, duration, solo)
    }

    fun setTimer(
        remainingMs: Long,
        fadeMs: Long,
        wallDeadline: Long? = null,
    ) {
        try {
            validateTimer(remainingMs, fadeMs)
            transport.timer =
                if (wallDeadline == null) {
                    SleepTimer.Countdown(transport.state.value.positionMs + remainingMs, fadeMs)
                } else {
                    SleepTimer.WallClock(wallDeadline, fadeMs)
                }
            report("Timer updated. Countdown pauses with playback; clock-time deadlines do not.")
        } catch (e: Exception) {
            report(e.message)
        }
    }

    fun cancelTimer() {
        transport.timer = null
        report("Sleep timer cancelled")
    }

    private fun requireSafeOutput(uri: Uri) {
        val matches =
            session.value.tracks.any { t ->
                val source = Uri.parse(t.uri)
                source.normalizeScheme() == uri.normalizeScheme() ||
                    (
                        source.authority == uri.authority &&
                            source.scheme == "content" &&
                            uri.scheme == "content" &&
                            runCatching {
                                DocumentsContract.getDocumentId(
                                    source,
                                ) == DocumentsContract.getDocumentId(uri)
                            }.getOrDefault(false)
                    )
            }
        require(!matches) { "Choose a new output file. Original audio files cannot be overwritten." }
    }

    fun export(uri: Uri) =
        work("Rendering WAV") {
            requireSafeOutput(uri)
            transport.stopAndJoin()
            previewTransport.stopAndJoin()
            val renderer = renderer()
            val temporary = File.createTempFile("mix-", ".wav", context.cacheDir)
            try {
                withContext(Dispatchers.IO) {
                    temporary.outputStream().buffered().use { output ->
                        WavExport.render(renderer, output, { task?.isActive == false }) {
                            progressMutable.value =
                                it * .95
                        }
                    }
                    context.contentResolver.openOutputStream(uri, "wt").use { output ->
                        requireNotNull(output) { "Output destination is unavailable" }
                        temporary.inputStream().use { input ->
                            val bytes = ByteArray(64 * 1024)
                            while (true) {
                                if (task?.isActive == false) throw InterruptedException("Export cancelled")
                                val n = input.read(bytes)
                                if (n < 0) break
                                output.write(bytes, 0, n)
                            }
                        }
                    }
                }
                progressMutable.value = 1.0
                report("WAV exported. Temporary sleep timer was excluded.")
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                throw e
            } finally {
                temporary.delete()
            }
        }

    fun backup(
        uri: Uri,
        includeAudio: Boolean,
    ) = work("Writing backup") {
        requireSafeOutput(uri)
        try {
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri, "wt").use { output ->
                    SessionBackup(context, store).write(session.value, includeAudio, requireNotNull(output)) {
                        task?.isActive ==
                            false
                    }
                }
            }
            report("Backup exported${if (includeAudio) " with audio" else " (settings only)"}")
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            throw e
        }
    }

    fun restore(uri: Uri) =
        work("Restoring backup") {
            transport.stopAndJoin()
            previewTransport.stopAndJoin()
            autosave?.join()
            val restored =
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri).use {
                        SessionBackup(context, store).read(
                            requireNotNull(it),
                            savedMutable.value
                                .map { s ->
                                    s.name
                                }.toSet(),
                        ) {
                            task?.isActive ==
                                false
                        }
                    }
                }
            decoded.values.forEach { it.close() }
            decoded.clear()
            cachedUris.clear()
            peaksMutable.value = emptyMap()
            setCurrent(restored)
            persist()
            checkFiles()
            report(
                "Restored '${restored.name}' as a new session. ${missingMutable.value.size} unavailable file(s); use Replace file to reconnect.",
            )
        }

    fun cancelWork() {
        task?.cancel()
        report("Operation cancelled")
    }

    private fun work(
        label: String,
        action: suspend () -> Unit,
    ) {
        if (busyMutable.value != null) return
        task =
            scope.launch {
                busyMutable.value = label
                progressMutable.value = 0.0
                try {
                    action()
                } catch (
                    e: Exception,
                ) {
                    report(e.message ?: "$label failed")
                } finally {
                    busyMutable.value = null
                }
            }
    }
}
