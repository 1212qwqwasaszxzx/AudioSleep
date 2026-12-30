package dev.co508.soundboard.session

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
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
fun SessionScreen(
    onOpenDrawer: () -> Unit,
    onOpenLibrary: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as SoundboardApp
    val c = app.sessions
    val session by c.session.collectAsStateWithLifecycle()
    val saved by c.saved.collectAsStateWithLifecycle()
    val transport by c.transport.state.collectAsStateWithLifecycle()
    val preview by c.previewTransport.state.collectAsStateWithLifecycle()
    val missing by c.missing.collectAsStateWithLifecycle()
    val busy by c.busy.collectAsStateWithLifecycle()
    val progress by c.progress.collectAsStateWithLifecycle()
    val message by c.message.collectAsStateWithLifecycle()
    val preferences = remember { context.getSharedPreferences("mix-guide", 0) }
    var tutorial by rememberSaveable { mutableStateOf(!preferences.getBoolean("seen-v2", false)) }
    var editor by remember { mutableStateOf<Pair<String, TrackPage>?>(null) }
    var manager by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var timer by remember { mutableStateOf(false) }
    var speech by remember { mutableStateOf(false) }
    var tools by remember { mutableStateOf(false) }
    var transfers by remember { mutableStateOf(false) }
    var mainMenu by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf(false) }
    var includeAudio by remember { mutableStateOf(false) }
    var replacement by remember { mutableStateOf<String?>(null) }
    var deleteMix by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var muted by remember { mutableStateOf(setOf<String>()) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        while (isActive) {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it, duration = SnackbarDuration.Long)
            c.report(null)
        }
    }
    LaunchedEffect(transport.mode) { if (transport.mode == SessionTransport.Mode.STOPPED) muted = emptySet() }
    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
            if (it.isNotEmpty()) c.importFiles(it)
        }
    val replace =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            if (it != null) c.importFiles(listOf(it), replacement)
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
    val upcoming =
        remember(session, transport.positionMs / 1000) {
            val ends = timeline?.tracks?.associate { it.track.id to it.endMs }.orEmpty()
            session.tracks.associate { t ->
                t.id to
                    t.changes
                        .map { change ->
                            change to (change.trigger.timeMs + (change.trigger.afterTrackId?.let { ends[it] } ?: 0L))
                        }.filter { (change, at) ->
                            at >= transport.positionMs ||
                                (change.transitionMs > 0 && at + change.transitionMs > transport.positionMs)
                        }.minByOrNull { it.second }
                        ?.first
            }
        }

    DrawerScaffold(onOpenDrawer = onOpenDrawer, title = { Text("My mix") }, actions = {
        IconButton(onClick = { tutorial = true }) { Icon(Icons.Default.HelpOutline, "First-time tutorial") }
        Box {
            IconButton(onClick = { mainMenu = true }) { Icon(Icons.Default.MoreVert, "Mix menu") }
            DropdownMenu(mainMenu, { mainMenu = false }) {
                DropdownMenuItem(text = { Text("Mix settings") }, onClick = {
                    mainMenu = false
                    settings = true
                })
                DropdownMenuItem(text = { Text("Saved mixes") }, onClick = {
                    mainMenu = false
                    manager = true
                })
                DropdownMenuItem(text = { Text("Undo") }, enabled = c.canUndo && busy == null, onClick = {
                    mainMenu =
                        false
                    ; c.undo()
                })
                DropdownMenuItem(text = { Text("Redo") }, enabled = c.canRedo && busy == null, onClick = {
                    mainMenu =
                        false
                    ; c.redo()
                })
                DropdownMenuItem(text = { Text("Export & backup") }, onClick = {
                    mainMenu = false
                    transfers = true
                })
                DropdownMenuItem(text = { Text("More tools") }, onClick = {
                    mainMenu = false
                    tools = true
                })
            }
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                session.name,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { settings = true },
                            ) { Icon(Icons.Default.Edit, "Edit mix name and duration") }
                        }
                        Text(
                            "${editTime(transport.positionMs)} / ${editTime(session.durationMs)}",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        LinearProgressIndicator(progress = {
                            (
                                transport.positionMs.toFloat() /
                                    session.durationMs.coerceAtLeast(1)
                            ).coerceIn(0f, 1f)
                        }, modifier = Modifier.fillMaxWidth())
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                onClick = {
                                    if (transport.mode ==
                                        SessionTransport.Mode.PLAYING
                                    ) {
                                        c.transport.pause()
                                    } else {
                                        c.play()
                                    }
                                },
                                enabled = busy == null && session.tracks.isNotEmpty() && problems.isEmpty(),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    if (transport.mode ==
                                        SessionTransport.Mode.PLAYING
                                    ) {
                                        Icons.Default.Pause
                                    } else {
                                        Icons.Default.PlayArrow
                                    },
                                    null,
                                )
                                Text(
                                    when (transport.mode) {
                                        SessionTransport.Mode.PLAYING -> "Pause mix"
                                        SessionTransport.Mode.PAUSED -> "Resume mix"
                                        else -> "Play mix"
                                    },
                                )
                            }
                            OutlinedButton(onClick = c::stop) {
                                Icon(Icons.Default.Stop, null)
                                Text("Stop")
                            }
                        }
                        if (preview.mode !=
                            SessionTransport.Mode.STOPPED
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Listening to a preview",
                                    modifier = Modifier.weight(1f),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                TextButton(onClick = { c.previewTransport.stop() }) { Text("Stop preview") }
                            }
                        }
                        val error = transport.error ?: preview.error
                        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                        sleepDeadline(c.transport.timer, transport.positionMs, now)?.let { deadline ->
                            TextButton(
                                onClick = { timer = true },
                            ) { Text("Sleep timer · ${editTime(deadline.remainingMs)} remaining") }
                        }
                    }
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { pick.launch(arrayOf("audio/*")) }, enabled = busy == null) {
                                Icon(Icons.Default.Add, null)
                                Text("Add audio")
                            }
                            TextButton(onClick = onOpenLibrary, enabled = busy == null) { Text("Audio library") }
                        }
                    }
                    if (busy != null) {
                        item {
                            Card {
                                Column(Modifier.padding(12.dp)) {
                                    Text(busy.orEmpty())
                                    LinearProgressIndicator(
                                        progress = { progress.toFloat() },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    TextButton(onClick = c::cancelWork) { Text("Cancel") }
                                }
                            }
                        }
                    }
                    if (problems.isNotEmpty()) {
                        item {
                            OutlinedButton(onClick = {
                                review = true
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "${problems.size} setting(s) need attention · Review",
                                )
                            }
                        }
                    }
                    if (session.tracks.isEmpty()) {
                        item {
                            Card {
                                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TutorialPicture(0)
                                    Text("Build your first mix", style = MaterialTheme.typography.titleLarge)
                                    Text(
                                        "Add your recordings, then use Trim, Loop, Fades or Volume changes on each audio card.",
                                    )
                                    TextButton(onClick = { tutorial = true }) { Text("Show me how") }
                                }
                            }
                        }
                    }
                    itemsIndexed(session.tracks, key = { _, t -> t.id }) { index, track ->
                        var menu by remember(track.id) { mutableStateOf(false) }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            track.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "${shortDuration(track.bMs - track.aMs)} · ${repeatLabel(track.repeat)}",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    Box {
                                        IconButton(
                                            onClick = { menu = true },
                                        ) { Icon(Icons.Default.MoreVert, "Options for ${track.name}") }
                                        DropdownMenu(menu, { menu = false }) {
                                            DropdownMenuItem(text = { Text("Listen to this audio only") }, onClick = {
                                                menu =
                                                    false
                                                ; c.audition(track.id)
                                            }, enabled = busy == null)
                                            DropdownMenuItem(text = {
                                                Text(
                                                    "Name, start time & bookmarks",
                                                )
                                            }, onClick = {
                                                menu =
                                                    false
                                                ; editor = track.id to TrackPage.MORE
                                            })
                                            DropdownMenuItem(text = { Text("Replace file") }, onClick = {
                                                menu = false
                                                replacement =
                                                    track.id
                                                replace.launch(arrayOf("audio/*"))
                                            }, enabled = busy == null)
                                            if (index >
                                                0
                                            ) {
                                                DropdownMenuItem(text = { Text("Move up") }, onClick = {
                                                    menu = false
                                                    c.edit { s ->
                                                        val tracks = s.tracks.toMutableList()
                                                        tracks[index] = tracks[index - 1]
                                                        tracks[
                                                            index -
                                                                1,
                                                        ] =
                                                            track
                                                        s.copy(tracks = tracks)
                                                    }
                                                })
                                            }
                                            DropdownMenuItem(text = { Text("Remove from mix") }, onClick = {
                                                menu =
                                                    false
                                                ; c.edit {
                                                    it.copy(
                                                        tracks =
                                                            it.tracks.filterNot { t ->
                                                                t.id ==
                                                                    track.id
                                                            },
                                                    )
                                                }
                                            })
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Volume ${"%.2f".format(track.volume * 100)}%",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                    TextButton(onClick = {
                                        val mute =
                                            track.id !in muted
                                        muted = if (mute) muted + track.id else muted - track.id
                                        c.toggleTrack(track.id, mute)
                                    }, enabled = transport.mode != SessionTransport.Mode.STOPPED) {
                                        Text(
                                            if (track.id in
                                                muted
                                            ) {
                                                "Unmute"
                                            } else {
                                                "Mute"
                                            },
                                        )
                                    }
                                }
                                Slider(
                                    value = track.volume.toFloat().coerceIn(0f, 1f),
                                    onValueChange = {
                                        c.liveVolume(
                                            track.id,
                                            (it * 100).roundToInt() / 100.0,
                                        )
                                    },
                                    onValueChangeFinished = c::finishVolumeEdit,
                                    enabled =
                                        busy == null,
                                )
                                FlowRow {
                                    listOf(
                                        TrackPage.TRIM,
                                        TrackPage.LOOP,
                                        TrackPage.FADES,
                                        TrackPage.CHANGES,
                                    ).forEach { page ->
                                        TextButton(onClick = { editor = track.id to page }) {
                                            Text(
                                                if (page ==
                                                    TrackPage.CHANGES &&
                                                    track.changes.isNotEmpty()
                                                ) {
                                                    "${page.title} (${track.changes.size})"
                                                } else {
                                                    page.title
                                                },
                                            )
                                        }
                                    }
                                }
                                upcoming[track.id]?.let {
                                    Text(
                                        volumeChangeSummary(track, it, session.tracks),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                if (missing[track.id] !=
                                    null
                                ) {
                                    Text(
                                        "File unavailable · use ⋮ → Replace file",
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                    item {
                        ExpandableSection(
                            "Master volume",
                            "${"%.0f".format(session.masterVolume * 100)}% for the whole mix",
                        ) {
                            Slider(
                                value = session.masterVolume.toFloat().coerceIn(0f, 1f),
                                onValueChange = {
                                    c.liveVolume(
                                        null,
                                        (it * 100).roundToInt() / 100.0,
                                    )
                                },
                                onValueChangeFinished = c::finishVolumeEdit,
                                enabled =
                                    busy == null,
                            )
                        }
                    }
                    item { TextButton(onClick = { manager = true }) { Text("Saved mixes") } }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
    editor?.let { (id, page) ->
        session.tracks.find { it.id == id }?.let { TrackEditor(it, session, c, { editor = null }, page) }
    }
    if (tutorial) {
        MixTutorial {
            tutorial = false
            preferences.edit().putBoolean("seen-v2", true).apply()
        }
    }
    if (settings) {
        SessionSettings(session, { settings = false }) { next ->
            c.edit { next }
            settings = false
        }
    }
    if (timer) TimerEditor(c) { timer = false }
    if (speech) {
        SpeechEditor(session, { speech = false }) { next ->
            c.edit { it.copy(ducking = next) }
            speech = false
        }
    }
    if (tools) {
        EditorWindow("More tools", { tools = false }) {
            OutlinedButton(onClick = {
                tools = false
                timer = true
            }, modifier = Modifier.fillMaxWidth()) { Text("Sleep timer") }
            OutlinedButton(onClick = {
                tools = false
                speech = true
            }, modifier = Modifier.fillMaxWidth()) { Text("Speech reduction") }
            TextButton(onClick = c::restart) { Text("Restart mix from beginning") }
            TextButton(onClick = c::save) { Text("Save now") }
        }
    }
    if (transfers) {
        EditorWindow("Export & backup", { transfers = false }) {
            Text("Export a WAV to listen in Musicolet. Temporary sleep timers and preview mutes are excluded.")
            Button(
                onClick = {
                    export.launch("${session.name}.wav")
                    transfers = false
                },
                enabled =
                    busy == null && problems.isEmpty() && session.tracks.isNotEmpty(),
            ) { Text("Export mix as WAV") }
            ExpandableSection("Session backups", "Save settings, optionally including the source audio") {
                TextButton(onClick = {
                    includeAudio = false
                    backup.launch("${session.name}-settings.zip")
                    transfers =
                        false
                }) { Text("Back up settings only") }
                TextButton(onClick = {
                    includeAudio = true
                    backup.launch("${session.name}-with-audio.zip")
                    transfers =
                        false
                }) { Text("Back up with audio") }
                TextButton(onClick = {
                    restore.launch(arrayOf("application/zip", "application/octet-stream"))
                    transfers =
                        false
                }) { Text("Restore backup") }
            }
        }
    }
    if (manager) {
        EditorWindow("Saved mixes", { manager = false }) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    c.create()
                    manager = false
                }) { Text("New mix") }
                TextButton(onClick = {
                    c.duplicate()
                    manager = false
                }) { Text("Duplicate current") }
            }
            saved.forEach { s ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(s.name, style = MaterialTheme.typography.titleMedium)
                        Text("${shortDuration(s.durationMs)} · ${s.tracks.size} recordings")
                        Row {
                            TextButton(onClick = {
                                c.open(s)
                                manager = false
                            }) { Text("Open") }
                            TextButton(onClick = { deleteMix = s.id }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }
    if (deleteMix !=
        null
    ) {
        AlertDialog(
            onDismissRequest = { deleteMix = null },
            title = { Text("Delete this saved mix?") },
            text = { Text("Original audio files will stay on your phone.") },
            confirmButton = {
                TextButton(onClick = {
                    c.delete(deleteMix!!)
                    deleteMix =
                        null
                }) { Text("Delete mix") }
            },
            dismissButton = { TextButton(onClick = { deleteMix = null }) { Text("Keep mix") } },
        )
    }
    if (review) {
        AlertDialog(onDismissRequest = { review = false }, title = { Text("Before you play") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                problems.forEach { Text(it) }
            }
        }, confirmButton = { TextButton(onClick = { review = false }) { Text("Got it") } })
    }
}

@Composable
internal fun EditorWindow(
    title: String,
    onClose: () -> Unit,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                    )
                    IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") }
                }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
                footer?.invoke()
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
    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(value.toString()) }
    LaunchedEffect(value) { if (!focused) text = value.toString() }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(it.toLongOrNull() ?: -1)
        },
        label = { Text(label) },
        singleLine = true,
        isError = text.toLongOrNull() == null || value < 0,
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
    )
}

@Composable
internal fun PercentField(
    label: String,
    value: Double,
    onChange: (Double) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("%.2f".format(java.util.Locale.ROOT, value * 100).trimEnd('0').trimEnd('.')) }
    LaunchedEffect(value) {
        if (!focused) {
            text =
                "%.2f".format(java.util.Locale.ROOT, value * 100).trimEnd('0').trimEnd('.')
        }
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
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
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
    EditorWindow("Mix settings", onClose) {
        OutlinedTextField(draft.name, {
            draft = draft.copy(name = it)
        }, label = { Text("Session name") }, modifier = Modifier.fillMaxWidth())
        NumberField("Total duration — hours", hours) { hours = it }
        NumberField("Minutes (0–59)", minutes) { minutes = it }
        NumberField("Seconds (0–59)", seconds) { seconds = it }
        TimeField(
            "Whole-mix fade out · 0 turns it off",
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
            TimeField("Countdown duration", duration) { duration = it }
            Text("Countdown freezes while playback is paused.")
        }
        TimeField("Final fade out · 0 stops immediately", fade) { fade = it }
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
                                .withSecond(time.second)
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
