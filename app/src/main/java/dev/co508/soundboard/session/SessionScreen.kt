package dev.co508.soundboard.session

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.co508.soundboard.SoundboardApp
import dev.co508.soundboard.ui.components.DrawerScaffold
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.roundToInt

fun timeLabel(ms: Long): String {
    val value = ms.coerceAtLeast(0)
    return "%d:%02d:%02d.%03d".format(value / 3_600_000, value / 60_000 % 60, value / 1000 % 60, value % 1000)
}

@Composable
fun SessionScreen(onOpenDrawer: () -> Unit) {
    val context = LocalContext.current
    val c = remember { (context.applicationContext as SoundboardApp).sessions }
    val session by c.session.collectAsStateWithLifecycle()
    val saved by c.saved.collectAsStateWithLifecycle()
    val transport by c.transport.state.collectAsStateWithLifecycle()
    val preview by c.previewTransport.state.collectAsStateWithLifecycle()
    val missing by c.missing.collectAsStateWithLifecycle()
    val busy by c.busy.collectAsStateWithLifecycle()
    val progress by c.progress.collectAsStateWithLifecycle()
    val message by c.message.collectAsStateWithLifecycle()
    var editor by remember { mutableStateOf<String?>(null) }
    var manager by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var timer by remember { mutableStateOf(false) }
    var speech by remember { mutableStateOf(false) }
    var includeAudio by remember { mutableStateOf(false) }
    var replacement by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var muted by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    LaunchedEffect(transport.mode) { if (transport.mode == SessionTransport.Mode.STOPPED) muted = emptySet() }
    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
            if (it.isNotEmpty()) c.importFiles(it)
        }
    val replace =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) c.importFiles(listOf(uri), replacement)
            replacement = null
        }
    val export =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) {
            if (it !=
                null
            ) {
                c.export(it)
            }
        }
    val backup =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
            if (it !=
                null
            ) {
                c.backup(it, includeAudio)
            }
        }
    val restore =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            if (it !=
                null
            ) {
                c.restore(it)
            }
        }
    val problems = remember(session) { c.validationProblems() }
    val timeline = remember(session) { runCatching { Timeline.compile(session) }.getOrNull() }
    DrawerScaffold(onOpenDrawer = onOpenDrawer, title = { Text("Sessions") }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(session.name, style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${timeLabel(transport.positionMs)} / ${timeLabel(session.durationMs)}",
                    style = MaterialTheme.typography.titleMedium,
                )
                LinearProgressIndicator(progress = {
                    (
                        transport.positionMs.toFloat() /
                            session.durationMs.coerceAtLeast(1)
                    ).coerceIn(0f, 1f)
                }, modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        if (transport.mode ==
                            SessionTransport.Mode.PLAYING
                        ) {
                            c.transport.pause()
                        } else {
                            c.play()
                        }
                    }, enabled = busy == null) {
                        Text(
                            when (transport.mode) {
                                SessionTransport.Mode.PLAYING -> "Pause"
                                SessionTransport.Mode.PAUSED -> "Resume"
                                else -> "Play session"
                            },
                        )
                    }
                    OutlinedButton(onClick = c::stop) { Text("Stop / rewind") }
                    TextButton(onClick = c::restart, enabled = busy == null) { Text("Restart") }
                }
                if (transport.error != null) Text(transport.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                if (preview.mode != SessionTransport.Mode.STOPPED) {
                    Text("Transition preview • ${timeLabel(preview.positionMs)} (separate clock)")
                    TextButton(onClick = { c.previewTransport.stop() }) { Text("Stop preview") }
                }
                if (preview.error != null) Text(preview.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                val deadline = sleepDeadline(c.transport.timer, transport.positionMs, now)
                if (deadline != null) {
                    Text("Temporary sleep timer: ${timeLabel(deadline.remainingMs)} remaining")
                    Text(
                        if (c.transport.timer is SleepTimer.Countdown) {
                            "Countdown pauses with playback"
                        } else {
                            "Clock-time deadline continues while paused"
                        },
                    )
                }
                FlowRow {
                    TextButton(onClick = { manager = true }) { Text("Saved sessions") }
                    TextButton(onClick = { settings = true }) { Text("Session settings") }
                    TextButton(onClick = { timer = true }) { Text("Sleep timer") }
                    TextButton(onClick = { speech = true }) { Text("Speech reduction") }
                }
                Text("Master volume: ${"%.2f".format(session.masterVolume * 100)}%")
                Slider(
                    value = session.masterVolume.toFloat().coerceIn(0f, 1f),
                    onValueChange = { c.liveVolume(null, (it * 100).roundToInt() / 100.0) },
                    onValueChangeFinished = c::finishVolumeEdit,
                )
                FlowRow {
                    TextButton(onClick = c::undo, enabled = c.canUndo && busy == null) { Text("Undo") }
                    TextButton(onClick = c::redo, enabled = c.canRedo && busy == null) { Text("Redo") }
                    TextButton(onClick = c::save, enabled = busy == null) { Text("Save now") }
                    Button(
                        onClick = { pick.launch(arrayOf("audio/*")) },
                        enabled = busy == null,
                    ) { Text("Add audio files") }
                }
                if (problems.isNotEmpty()) {
                    Card {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                "Adjust these settings before playback/export",
                                color = MaterialTheme.colorScheme.error,
                            )
                            problems.forEach { Text("• $it") }
                        }
                    }
                }
                if (busy != null) {
                    Text(busy.orEmpty())
                    LinearProgressIndicator(progress = { progress.toFloat() }, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = c::cancelWork) { Text("Cancel operation") }
                }
                if (message != null) {
                    Text(message.orEmpty())
                    TextButton(onClick = { c.report(null) }) { Text("Dismiss message") }
                }
            }
            itemsIndexed(session.tracks, key = { _, t -> t.id }) { index, t ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${index + 1}. ${t.name}", style = MaterialTheme.typography.titleMedium)
                        Text("A ${timeLabel(t.aMs)} → B ${timeLabel(t.bMs)} • ${repeatLabel(t.repeat)}")
                        val scheduled = timeline?.tracks?.find { it.track.id == t.id }
                        if (scheduled != null) {
                            Text("Session ${timeLabel(scheduled.startMs)} → ${timeLabel(scheduled.endMs)}")
                            scheduled.changes.filter { it.atMs >= transport.positionMs }.take(2).forEach {
                                Text(
                                    "Volume change at ${timeLabel(
                                        it.atMs,
                                    )} → ${(it.target * 100).toInt()}% over ${it.transitionMs} ms",
                                )
                            }
                        }
                        Text("Volume: ${"%.2f".format(t.volume * 100)}%")
                        Slider(
                            value = t.volume.toFloat().coerceIn(0f, 1f),
                            onValueChange = { c.liveVolume(t.id, (it * 100).roundToInt() / 100.0) },
                            onValueChangeFinished = c::finishVolumeEdit,
                        )
                        if (missing[t.id] !=
                            null
                        ) {
                            Text(missing[t.id].orEmpty(), color = MaterialTheme.colorScheme.error)
                        }
                        FlowRow {
                            TextButton(onClick = { editor = t.id }) { Text("Edit audio") }
                            TextButton(
                                onClick = { c.audition(t.id) },
                                enabled = busy == null,
                            ) { Text("Play audio only") }
                            TextButton(onClick = {
                                val mute = t.id !in muted
                                muted = if (mute) muted + t.id else muted - t.id
                                c.toggleTrack(t.id, mute)
                            }, enabled = transport.mode != SessionTransport.Mode.STOPPED) {
                                Text(
                                    if (t.id in
                                        muted
                                    ) {
                                        "Unmute"
                                    } else {
                                        "Mute"
                                    },
                                )
                            }
                            TextButton(
                                onClick = {
                                    replacement = t.id
                                    replace.launch(arrayOf("audio/*"))
                                },
                                enabled =
                                    busy == null,
                            ) { Text("Replace file") }
                            TextButton(onClick = {
                                c.edit {
                                    it.copy(
                                        tracks =
                                            it.tracks.filterNot { track ->
                                                track.id ==
                                                    t.id
                                            },
                                    )
                                }
                            }, enabled = busy == null) { Text("Remove") }
                            if (index > 0) {
                                TextButton(onClick = {
                                    c.edit { s ->
                                        val tracks = s.tracks.toMutableList()
                                        tracks[index] = tracks[index - 1]
                                        tracks[
                                            index -
                                                1,
                                        ] =
                                            t
                                        s.copy(tracks = tracks)
                                    }
                                }) { Text("Move up") }
                            }
                        }
                    }
                }
            }
            item {
                if (session.tracks.isEmpty()) {
                    Text(
                        "Add local audio to build a session. Original files remain unchanged.",
                    )
                }
                Text("Export and backup", style = MaterialTheme.typography.titleMedium)
                Text(
                    "WAV includes saved session timing, not the temporary sleep timer. Settings-only backups may need file replacement on another device.",
                )
                FlowRow {
                    Button(
                        onClick = { export.launch("${session.name}.wav") },
                        enabled =
                            busy == null && problems.isEmpty() && session.tracks.isNotEmpty(),
                    ) { Text("Export WAV") }
                    TextButton(
                        onClick = {
                            includeAudio = false
                            backup.launch("${session.name}-settings.zip")
                        },
                        enabled =
                            busy == null,
                    ) { Text("Back up settings") }
                    TextButton(
                        onClick = {
                            includeAudio = true
                            backup.launch("${session.name}-with-audio.zip")
                        },
                        enabled =
                            busy == null,
                    ) { Text("Back up with audio") }
                    TextButton(
                        onClick = { restore.launch(arrayOf("application/zip", "application/octet-stream")) },
                        enabled =
                            busy == null,
                    ) { Text("Restore backup") }
                }
                Text(
                    "Session edits stop and rewind playback; volume sliders apply live. Stop rewinds; pause freezes the session clock. Device audio behavior is under validation.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    session.tracks.find { it.id == editor }?.let { track ->
        TrackEditor(track, session, c, onClose = { editor = null })
    }
    if (settings) {
        SessionSettings(session, onClose = { settings = false }) { next ->
            c.edit { next }
            settings = false
        }
    }
    if (timer) TimerEditor(c, onClose = { timer = false })
    if (speech) {
        SpeechEditor(session, onClose = { speech = false }) { next ->
            c.edit { it.copy(ducking = next) }
            speech =
                false
        }
    }
    if (manager) {
        EditorWindow("Saved sessions", { manager = false }) {
            FlowRow {
                Button(onClick = {
                    c.create()
                    manager = false
                }) { Text("Create") }
                TextButton(onClick = {
                    c.duplicate()
                    manager = false
                }) { Text("Duplicate current") }
            }
            saved.forEach { s ->
                Text(s.name, style = MaterialTheme.typography.titleMedium)
                Text("${timeLabel(s.durationMs)} • ${s.tracks.size} audio files")
                FlowRow {
                    TextButton(onClick = {
                        c.open(s)
                        manager = false
                    }) { Text("Open") }
                    TextButton(onClick = { c.delete(s.id) }) { Text("Delete session") }
                }
            }
            Text("Rename in Session settings. Deletion affects the saved session only; audio originals are retained.")
        }
    }
}

@Composable
internal fun EditorWindow(
    title: String,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onClose) { Text("Close") }
                content()
            }
        }
    }
}

@Composable
internal fun NumberField(
    label: String,
    value: Long,
    onChange: (Long) -> Unit,
) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(it.toLongOrNull() ?: -1)
        },
        label = { Text(label) },
        singleLine = true,
        isError = text.toLongOrNull() == null || value < 0,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun PercentField(
    label: String,
    value: Double,
    onChange: (Double) -> Unit,
) {
    var text by remember(value) {
        mutableStateOf("%.2f".format(java.util.Locale.ROOT, value * 100).trimEnd('0').trimEnd('.'))
    }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange((it.toDoubleOrNull() ?: -100.0) / 100)
        },
        label = { Text("$label (%)") },
        singleLine = true,
        isError = value !in 0.0..1.0,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SessionSettings(
    s: MixSession,
    onClose: () -> Unit,
    apply: (MixSession) -> Unit,
) {
    var draft by remember { mutableStateOf(s) }
    var hours by remember { mutableLongStateOf(s.durationMs / 3_600_000) }
    var minutes by remember { mutableLongStateOf(s.durationMs / 60_000 % 60) }
    var seconds by remember { mutableLongStateOf(s.durationMs / 1000 % 60) }
    var error by remember { mutableStateOf<String?>(null) }
    EditorWindow("Session settings", onClose) {
        OutlinedTextField(draft.name, {
            draft = draft.copy(name = it)
        }, label = { Text("Session name") }, modifier = Modifier.fillMaxWidth())
        NumberField("Total duration — hours", hours) { hours = it }
        NumberField("Minutes (0–59)", minutes) { minutes = it }
        NumberField("Seconds (0–59)", seconds) { seconds = it }
        NumberField(
            "Session final fade-out (ms; 0 disables)",
            draft.finalFadeMs,
        ) { draft = draft.copy(finalFadeMs = it) }
        PercentField("Master volume", draft.masterVolume) { draft = draft.copy(masterVolume = it) }
        if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
        Button(onClick = {
            if (hours !in 0..168 ||
                minutes !in 0..59 ||
                seconds !in 0..59
            ) {
                error = "Enter valid hours, minutes and seconds (up to 7 days)."
            } else {
                val next = draft.copy(durationMs = hours * 3_600_000 + minutes * 60_000 + seconds * 1000)
                if (next.durationMs <= 0 ||
                    next.finalFadeMs !in 0..next.durationMs
                ) {
                    error = "Duration must be positive; final fade must fit."
                } else {
                    apply(next)
                }
            }
        }) { Text("Apply settings") }
    }
}

@Composable
private fun TimerEditor(
    c: SessionController,
    onClose: () -> Unit,
) {
    var duration by remember { mutableLongStateOf(900_000) }
    var fade by remember { mutableLongStateOf(0) }
    var wall by remember { mutableStateOf("") }
    var clockTime by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    EditorWindow("Temporary sleep timer", onClose) {
        Text("This does not change the saved session duration or export. The earlier deadline stops playback.")
        FlowRow {
            listOf(15L, 30L, 60L).forEach { minutes ->
                TextButton(onClick = {
                    duration = minutes * 60_000
                    clockTime =
                        false
                }) { Text(if (minutes == 60L) "1 hour" else "$minutes minutes") }
            }
        }
        FilterChip(selected = clockTime, onClick = {
            clockTime = !clockTime
        }, label = { Text(if (clockTime) "Specific clock time" else "Custom countdown") })
        if (clockTime) {
            OutlinedTextField(
                wall,
                { wall = it },
                label = { Text("Local clock time HH:MM or HH:MM:SS (next occurrence)") },
            )
            Text("Clock deadline stays fixed while paused.")
        } else {
            NumberField("Countdown duration (ms)", duration) { duration = it }
            Text("Countdown freezes while playback is paused.")
        }
        NumberField("Final fade-out (ms; 0 stops immediately)", fade) { fade = it }
        if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
        Button(onClick = {
            try {
                var deadline: Long? = null
                val remaining =
                    if (clockTime) {
                        val time = LocalTime.parse(wall)
                        val now = ZonedDateTime.now()
                        var end =
                            now
                                .withHour(time.hour)
                                .withMinute(time.minute)
                                .withSecond(0)
                                .withNano(0)
                        if (!end.isAfter(now)) end = end.plusDays(1)
                        deadline = end.toInstant().toEpochMilli()
                        deadline - System.currentTimeMillis()
                    } else {
                        duration
                    }
                validateTimer(remaining, fade)
                c.setTimer(remaining, fade, deadline)
                onClose()
            } catch (e: Exception) {
                error = e.message ?: "Enter a valid clock time"
            }
        }) { Text("Set / change timer") }
        TextButton(onClick = {
            c.cancelTimer()
            onClose()
        }) { Text("Cancel active timer") }
    }
}
