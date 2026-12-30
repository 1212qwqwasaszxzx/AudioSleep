package dev.co508.soundboard.session

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs

enum class TrackPage(
    val title: String,
) {
    TRIM("Trim"),
    LOOP("Loop"),
    FADES("Fades"),
    CHANGES("Volume changes"),
    MORE("More"),
}

fun repeatLabel(mode: RepeatMode): String =
    when (mode) {
        RepeatMode.ONCE -> "Play once"
        RepeatMode.TOTAL_PLAYS -> "Total plays"
        RepeatMode.DURATION -> "Repeat for a duration"
        RepeatMode.SESSION -> "Until mix ends"
    }

@Composable
internal fun TrackEditor(
    original: MixTrack,
    session: MixSession,
    c: SessionController,
    onClose: () -> Unit,
    initialPage: TrackPage = TrackPage.TRIM,
) {
    var draft by remember(original.id) { mutableStateOf(original) }
    var page by remember(original.id) { mutableStateOf(initialPage) }
    var error by remember { mutableStateOf<String?>(null) }
    var changing by remember { mutableStateOf<VolumeChange?>(null) }
    var addingChange by remember { mutableStateOf(false) }
    val peaks by c.peaks.collectAsStateWithLifecycle()
    val busy by c.busy.collectAsStateWithLifecycle()
    val preview by c.previewTransport.state.collectAsStateWithLifecycle()
    LaunchedEffect(original.id) { c.prepareWaveform(original.id) }

    fun snapshot(track: MixTrack = draft) =
        session.copy(
            tracks =
                session.tracks.map {
                    if (it.id ==
                        track.id
                    ) {
                        track
                    } else {
                        it
                    }
                },
        )

    fun scheduled(): ScheduledTrack? =
        try {
            Timeline.compile(snapshot()).tracks.find { it.track.id == draft.id }
        } catch (e: InvalidSession) {
            error = e.message
            null
        }

    fun previewMix(
        at: Long,
        duration: Long = 6000,
    ) {
        c.preview(at.coerceAtLeast(0), duration, snapshot())
    }

    fun save(play: Boolean) {
        if (play) {
            try {
                Timeline.compile(snapshot())
            } catch (e: InvalidSession) {
                error = e.message
                return
            }
        }
        c.saveTrack(draft, play)
        onClose()
    }
    EditorWindow(draft.name, {
        c.previewTransport.stop()
        onClose()
    }, footer = {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (error !=
                null
            ) {
                Text(
                    error.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("Save & play restarts the mix with these changes.", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { save(false) },
                    enabled = busy == null,
                    modifier = Modifier.weight(1f),
                ) { Text("Save only") }
                Button(
                    onClick = { save(true) },
                    enabled = busy == null,
                    modifier = Modifier.weight(1f),
                ) { Text("Save & play mix") }
            }
        }
    }) {
        ScrollableTabRow(selectedTabIndex = page.ordinal, edgePadding = 0.dp) {
            TrackPage.entries.forEach { p ->
                Tab(selected = page == p, onClick = {
                    page = p
                    error = null
                }, text = { Text(p.title) })
            }
        }
        if (busy != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(busy.orEmpty(), modifier = Modifier.weight(1f))
                TextButton(onClick = c::cancelWork) { Text("Cancel") }
            }
        }
        if (preview.mode != SessionTransport.Mode.STOPPED) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Preview playing · main mix is paused",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { c.previewTransport.stop() }) { Text("Stop preview") }
            }
        }
        if (preview.error != null) Text(preview.error.orEmpty(), color = MaterialTheme.colorScheme.error)
        when (page) {
            TrackPage.TRIM -> {
                Text("Choose the part you want to hear", style = MaterialTheme.typography.titleLarge)
                Text("Start and End are positions inside this recording. Your original file stays unchanged.")
                WaveformSelection(draft, peaks[draft.id]) { a, b -> draft = draft.copy(aMs = a, bMs = b) }
                TimeField("Start · A", draft.aMs) { draft = draft.copy(aMs = it) }
                TimeField("End · B", draft.bMs) { draft = draft.copy(bMs = it) }
                Text("Selected: ${shortDuration(draft.bMs - draft.aMs)} of ${shortDuration(draft.sourceDurationMs)}")
                if (draft.aMs < 0 ||
                    draft.bMs <= draft.aMs ||
                    draft.bMs > draft.sourceDurationMs
                ) {
                    Text("Start must be before End, within the recording.", color = MaterialTheme.colorScheme.error)
                }
                Button(
                    onClick = { c.auditionDraft(draft) },
                    enabled =
                        busy == null && draft.aMs >= 0 && draft.bMs > draft.aMs && draft.bMs <= draft.sourceDurationMs,
                ) { Text("Listen to selection") }
                TextButton(
                    onClick = { draft = draft.copy(aMs = 0, bMs = draft.sourceDurationMs) },
                ) { Text("Use whole recording") }
            }
            TrackPage.LOOP -> {
                Text("How many times should it play?", style = MaterialTheme.typography.titleLarge)
                ChoiceField(
                    "Playback",
                    repeatLabel(draft.repeat),
                    RepeatMode.entries.map { it.name to repeatLabel(it) },
                ) {
                    val mode = RepeatMode.valueOf(it)
                    draft =
                        draft.copy(repeat = mode, crossfadeMs = if (mode == RepeatMode.ONCE) 0 else draft.crossfadeMs)
                }
                when (draft.repeat) {
                    RepeatMode.TOTAL_PLAYS -> {
                        NumberField("Total plays", draft.totalPlays.toLong()) {
                            draft =
                                draft.copy(totalPlays = if (it in 1..1_000_000) it.toInt() else -1)
                        }
                        Text("3 total plays = the first play + 2 repeats.")
                    }
                    RepeatMode.DURATION ->
                        TimeField("Repeat for", draft.repeatDurationMs) {
                            draft =
                                draft.copy(repeatDurationMs = it)
                        }
                    RepeatMode.SESSION ->
                        Text(
                            "Repeats the trimmed selection until the mix ends. A partial final play stops at that boundary.",
                        )
                    RepeatMode.ONCE ->
                        Text(
                            "Plays the trimmed selection once, then stops. Use this for a meditation you want to finish before a volume change.",
                        )
                }
                if (draft.repeat != RepeatMode.ONCE) {
                    TimeField("Loop crossfade · 0 turns it off", draft.crossfadeMs) {
                        draft =
                            draft.copy(crossfadeMs = it)
                    }
                    Text(
                        "Overlaps the end with the next beginning for a smoother seam. Maximum: ${shortDuration(
                            (draft.bMs - draft.aMs).coerceAtLeast(0) / 2,
                        )}.",
                    )
                    Button(onClick = {
                        scheduled()?.let {
                            previewMix(
                                (it.startMs + it.stepMs - 1500).coerceAtLeast(it.startMs),
                                draft.crossfadeMs + 3000,
                            )
                        }
                    }, enabled = busy == null) { Text("Preview loop boundary") }
                }
            }
            TrackPage.FADES -> {
                Text("Fade in and fade out", style = MaterialTheme.typography.titleLarge)
                Text("Start quietly, or end gently. Each duration is independent; zero turns that fade off.")
                FadeEnvelopePreview(draft)
                TimeField("Fade in", draft.fadeInMs) { draft = draft.copy(fadeInMs = it) }
                Text(
                    "${draft.fadeInMs.coerceAtLeast(0)} ms · example: 0:00.500 = 500 ms",
                    style = MaterialTheme.typography.bodySmall,
                )
                TimeField("Fade out", draft.fadeOutMs) { draft = draft.copy(fadeOutMs = it) }
                Text(
                    "${draft.fadeOutMs.coerceAtLeast(0)} ms · example: 0:00.600 = 600 ms",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (draft.fadeInMs < 0 ||
                    draft.fadeOutMs < 0 ||
                    draft.fadeInMs + draft.fadeOutMs > draft.bMs - draft.aMs
                ) {
                    Text(
                        "Fade in + Fade out must fit the ${shortDuration(
                            draft.bMs - draft.aMs,
                        )} selection.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (draft.repeat !=
                    RepeatMode.ONCE
                ) {
                    ChoiceField(
                        "For repeated audio",
                        if (draft.fadeMode ==
                            FadeMode.OUTER_EDGES
                        ) {
                            "First start and final end only"
                        } else {
                            "Every play"
                        },
                        listOf("outer" to "First start and final end only", "every" to "Every play"),
                    ) {
                        draft =
                            draft.copy(fadeMode = if (it == "outer") FadeMode.OUTER_EDGES else FadeMode.EVERY_PLAY)
                    }
                }
                if (draft.crossfadeMs >
                    0
                ) {
                    Text(
                        "Your loop crossfade replaces fades at internal loop boundaries, avoiding a double volume dip.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                FlowRow {
                    TextButton(
                        onClick = { scheduled()?.let { previewMix(it.startMs, draft.fadeInMs + 3000) } },
                        enabled =
                            busy == null,
                    ) { Text("Preview fade in") }
                    TextButton(onClick = {
                        scheduled()?.let {
                            previewMix(
                                (it.endMs - draft.fadeOutMs - 1500).coerceAtLeast(it.startMs),
                                draft.fadeOutMs + 3000,
                            )
                        }
                    }, enabled = busy == null) { Text("Preview fade out") }
                }
            }
            TrackPage.CHANGES -> {
                Text("Change ${draft.name}’s volume", style = MaterialTheme.typography.titleLarge)
                Text("Choose when it changes, the new volume, and how long the transition takes.")
                if (draft.changes.isEmpty()) {
                    Text(
                        "For example: when Meditation ends, raise this audio from 40% to 100% over 15 seconds.",
                    )
                }
                draft.changes.forEach { change ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(volumeChangeSummary(draft, change, session.tracks))
                            Row {
                                TextButton(onClick = {
                                    changing = change
                                    addingChange = false
                                }) { Text("Edit") }
                                TextButton(onClick = {
                                    draft =
                                        draft.copy(changes = draft.changes.filterNot { it.id == change.id })
                                }) { Text("Delete") }
                            }
                        }
                    }
                }
                Button(onClick = {
                    changing = VolumeChange()
                    addingChange = true
                }) { Text("Add volume change") }
                TextButton(onClick = {
                    scheduled()?.let { previewMix(it.endMs - 2000) }
                }, enabled = busy == null) { Text("Preview when this audio ends") }
            }
            TrackPage.MORE -> {
                OutlinedTextField(draft.name, {
                    draft = draft.copy(name = it)
                }, label = { Text("Audio name") }, modifier = Modifier.fillMaxWidth())
                ExpandableSection("When this audio starts", "Immediately, at a mix time, or after another audio") {
                    TriggerEditor(draft.start, session.tracks.filterNot { it.id == draft.id }) {
                        draft =
                            draft.copy(start = it)
                    }
                }
                ExpandableSection("Exact volume", "${"%.2f".format(draft.volume * 100)}%") {
                    PercentField("Audio volume", draft.volume) {
                        draft =
                            draft.copy(volume = it)
                    }
                }
                ExpandableSection("Bookmarks & notes", "${draft.bookmarks.size} source markers") {
                    BookmarkEditor(draft, { draft = it }, jump = { b ->
                        if (b.sourceMs !in
                            draft.aMs until draft.bMs
                        ) {
                            error =
                                "This bookmark is outside the trim. Adjust Start and End first."
                        } else {
                            scheduled()?.let { previewMix(it.startMs + b.sourceMs - draft.aMs) }
                        }
                    })
                }
            }
        }
    }
    changing?.let { change ->
        VolumeChangeWizard(draft, session.tracks, change, addingChange, { changing = null }, apply = { updated ->
            draft =
                draft.copy(
                    changes =
                        if (addingChange) {
                            draft.changes + updated
                        } else {
                            draft.changes.map {
                                if (it.id ==
                                    updated.id
                                ) {
                                    updated
                                } else {
                                    it
                                }
                            }
                        },
                )
            changing = null
        }, validate = { updated ->
            val candidate =
                draft.copy(
                    changes =
                        if (addingChange) {
                            draft.changes + updated
                        } else {
                            draft.changes.map {
                                if (it.id ==
                                    updated.id
                                ) {
                                    updated
                                } else {
                                    it
                                }
                            }
                        },
                )
            Timeline.compile(snapshot(candidate))
        }, preview = { updated ->
            val candidate =
                draft.copy(
                    changes =
                        if (addingChange) {
                            draft.changes + updated
                        } else {
                            draft.changes.map {
                                if (it.id ==
                                    updated.id
                                ) {
                                    updated
                                } else {
                                    it
                                }
                            }
                        },
                )
            val timeline = Timeline.compile(snapshot(candidate))
            val at =
                updated.trigger.timeMs +
                    (updated.trigger.afterTrackId?.let { id -> timeline.tracks.first { it.track.id == id }.endMs } ?: 0)
            c.preview((at - 1500).coerceAtLeast(0), updated.transitionMs + 3000, snapshot(candidate))
        })
    }
}

@Composable
private fun VolumeChangeWizard(
    track: MixTrack,
    tracks: List<MixTrack>,
    original: VolumeChange,
    adding: Boolean,
    onClose: () -> Unit,
    apply: (VolumeChange) -> Unit,
    validate: (VolumeChange) -> Unit,
    preview: (VolumeChange) -> Unit,
) {
    var draft by remember(original.id) { mutableStateOf(original) }
    var mode by remember { mutableStateOf(if (adding || original.trigger.afterTrackId != null) "after" else "time") }
    var error by remember { mutableStateOf<String?>(null) }
    var information by remember { mutableStateOf<String?>(null) }
    val other = tracks.filterNot { it.id == track.id }

    fun candidate(): VolumeChange {
        require(mode != "after" || draft.trigger.afterTrackId != null) { "Choose the audio to wait for." }
        val result = if (mode == "time") draft.copy(trigger = draft.trigger.copy(afterTrackId = null)) else draft
        validate(result)
        return result
    }
    EditorWindow(if (adding) "Add volume change" else "Edit volume change", onClose, footer = {
        Column(Modifier.padding(16.dp)) {
            if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
            Button(onClick = {
                try {
                    apply(candidate())
                } catch (
                    e: Exception,
                ) {
                    error = e.message
                }
            }, modifier = Modifier.fillMaxWidth()) { Text(if (adding) "Add to audio" else "Update change") }
        }
    }) {
        Text("Audio to change", style = MaterialTheme.typography.labelLarge)
        Text(track.name, style = MaterialTheme.typography.titleLarge)
        ChoiceField(
            "When",
            if (mode == "after") "After another audio ends" else "At a mix time",
            listOf("after" to "After another audio ends", "time" to "At a mix time"),
        ) { mode = it }
        if (mode == "after") {
            if (other.isEmpty()) Text("Add another audio to the mix first, or choose At a mix time.")
            ChoiceField(
                "Wait for this audio to finish",
                other.find { it.id == draft.trigger.afterTrackId }?.name ?: "Choose audio…",
                other.map {
                    it.id to
                        it.name
                },
            ) {
                draft = draft.copy(trigger = draft.trigger.copy(afterTrackId = it))
            }
        }
        TimeField(
            if (mode ==
                "after"
            ) {
                "Delay after it ends"
            } else {
                "Time on the mix clock"
            },
            draft.trigger.timeMs,
        ) {
            draft =
                draft.copy(trigger = draft.trigger.copy(timeMs = it))
        }
        PercentField("Target volume", draft.target) { draft = draft.copy(target = it) }
        TimeField("Transition duration · 0 = instant", draft.transitionMs) { draft = draft.copy(transitionMs = it) }
        Card {
            Text(
                if (mode == "after" && draft.trigger.afterTrackId == null) {
                    "Choose the audio to wait for above."
                } else {
                    volumeChangeSummary(
                        track,
                        if (mode ==
                            "time"
                        ) {
                            draft.copy(trigger = draft.trigger.copy(afterTrackId = null))
                        } else {
                            draft
                        },
                        tracks,
                    )
                },
                Modifier.padding(16.dp),
            )
        }
        TextButton(onClick = {
            try {
                preview(candidate())
                error =
                    "Preview playing. It does not save the change or advance your mix."
            } catch (e: Exception) {
                error =
                    e.message
            }
        }) { Text("Preview this change") }
        information?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        Text(
            "After adding the change, use Save & play mix on the audio editor to hear it in the full mix.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
internal fun TriggerEditor(
    trigger: Trigger,
    tracks: List<MixTrack>,
    onChange: (Trigger) -> Unit,
) {
    ChoiceField(
        "Start this audio",
        trigger.afterTrackId?.let { id -> "After ${tracks.find { it.id == id }?.name ?: "missing audio"} ends" }
            ?: "At a mix time",
        listOf("time" to "At a mix time (0 = immediately)") + tracks.map { it.id to "After ${it.name} ends" },
    ) {
        onChange(trigger.copy(afterTrackId = it.takeUnless { key -> key == "time" }))
    }
    TimeField(
        if (trigger.afterTrackId ==
            null
        ) {
            "Mix time · 0 = immediately"
        } else {
            "Delay after it ends"
        },
        trigger.timeMs,
    ) { onChange(trigger.copy(timeMs = it)) }
}

@Composable
private fun BookmarkEditor(
    track: MixTrack,
    edit: (MixTrack) -> Unit,
    jump: (Bookmark) -> Unit,
) {
    var time by remember { mutableLongStateOf(track.aMs) }
    var name by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    TimeField("New marker · source time", time) { time = it }
    OutlinedTextField(name, { name = it }, label = { Text("Bookmark name") })
    OutlinedTextField(note, { note = it }, label = { Text("Optional note") })
    Button(onClick = {
        if (time !in 0..track.sourceDurationMs || name.isBlank()) {
            error = "Use a name and a time inside the recording."
        } else {
            edit(track.copy(bookmarks = track.bookmarks + Bookmark(sourceMs = time, name = name, note = note)))
            name =
                ""
            note = ""
            error = null
        }
    }) { Text("Add bookmark") }
    if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
    track.bookmarks.forEach { b ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                TimeField("Source timestamp", b.sourceMs) { value ->
                    edit(
                        track.copy(
                            bookmarks =
                                track.bookmarks.map {
                                    if (it.id ==
                                        b.id
                                    ) {
                                        it.copy(sourceMs = value)
                                    } else {
                                        it
                                    }
                                },
                        ),
                    )
                }
                OutlinedTextField(b.name, { value ->
                    edit(
                        track.copy(
                            bookmarks =
                                track.bookmarks.map {
                                    if (it.id ==
                                        b.id
                                    ) {
                                        it.copy(name = value)
                                    } else {
                                        it
                                    }
                                },
                        ),
                    )
                }, label = { Text("Name") })
                OutlinedTextField(b.note, { value ->
                    edit(
                        track.copy(
                            bookmarks =
                                track.bookmarks.map {
                                    if (it.id ==
                                        b.id
                                    ) {
                                        it.copy(note = value)
                                    } else {
                                        it
                                    }
                                },
                        ),
                    )
                }, label = { Text("Note") })
                FlowRow {
                    TextButton(onClick = { edit(track.copy(aMs = b.sourceMs)) }) { Text("Set Start") }
                    TextButton(onClick = { edit(track.copy(bMs = b.sourceMs)) }) { Text("Set End") }
                    TextButton(onClick = { jump(b) }) { Text("Listen here") }
                    TextButton(onClick = {
                        if (b.sourceMs !in track.aMs until track.bMs) {
                            error = "This marker is outside the trimmed selection."
                        } else {
                            edit(
                                track.copy(
                                    changes =
                                        track.changes +
                                            VolumeChange(
                                                trigger =
                                                    track.start.copy(
                                                        timeMs =
                                                            track.start.timeMs + b.sourceMs - track.aMs,
                                                    ),
                                            ),
                                ),
                            )
                        }
                    }) { Text("Volume point (first play)") }
                    TextButton(
                        onClick = { edit(track.copy(bookmarks = track.bookmarks.filterNot { it.id == b.id })) },
                    ) { Text("Delete") }
                }
            }
        }
    }
    OutlinedTextField(track.notes, {
        edit(track.copy(notes = it))
    }, label = { Text("Audio notes") }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun FadeEnvelopePreview(track: MixTrack) {
    val color = MaterialTheme.colorScheme.primary
    val duration = (track.bMs - track.aMs).coerceAtLeast(1).toDouble()
    Text("Your selection’s volume envelope", style = MaterialTheme.typography.labelLarge)
    Canvas(Modifier.fillMaxWidth().height(90.dp)) {
        val top = 8f
        val bottom = size.height - 8f
        val fadeIn = (track.fadeInMs / duration).coerceIn(0.0, 1.0).toFloat() * size.width
        val fadeOut = (1.0 - track.fadeOutMs / duration).coerceIn(0.0, 1.0).toFloat() * size.width
        val path =
            androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, if (track.fadeInMs == 0L) top else bottom)
                lineTo(fadeIn, top)
                lineTo(fadeOut.coerceAtLeast(fadeIn), top)
                lineTo(size.width, if (track.fadeOutMs == 0L) top else bottom)
            }
        drawPath(
            path,
            color,
            style =
                androidx.compose.ui.graphics.drawscope
                    .Stroke(5f),
        )
    }
}

@Composable
private fun WaveformSelection(
    track: MixTrack,
    peaks: FloatArray?,
    select: (Long, Long) -> Unit,
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableFloatStateOf(0f) }
    val duration = track.sourceDurationMs.coerceAtLeast(1)
    val window = duration / zoom
    val start = pan * (duration - window)
    val latest by rememberUpdatedState(track)
    val callback by rememberUpdatedState(select)
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    var dragA by remember { mutableStateOf(true) }
    Text(if (peaks == null) "Preparing waveform…" else "Drag Start / End handles · zoom ${"%.1f".format(zoom)}×")
    Canvas(
        Modifier.fillMaxWidth().height(160.dp).pointerInput(start, window) {
            detectDragGestures(onDragStart = { position ->
                val ms = start + position.x / size.width * window
                dragA = abs(ms - latest.aMs) <= abs(ms - latest.bMs)
            }) { change, _ ->
                change.consume()
                val ms = (start + change.position.x / size.width * window).toLong().coerceIn(0, duration)
                if (dragA) {
                    callback(ms.coerceAtMost(latest.bMs - 1).coerceAtLeast(0), latest.bMs)
                } else {
                    callback(latest.aMs, ms.coerceAtLeast(latest.aMs + 1).coerceAtMost(duration))
                }
            }
        },
    ) {
        fun x(ms: Double) = ((ms - start) / window * size.width).toFloat()
        if (peaks != null) {
            for (pixel in 0 until size.width.toInt()) {
                val lo =
                    ((start + pixel / size.width * window) / duration * peaks.size).toInt().coerceIn(
                        0,
                        peaks.lastIndex,
                    )
                val hi =
                    ((start + (pixel + 1) / size.width * window) / duration * peaks.size).toInt().coerceIn(
                        lo,
                        peaks.lastIndex,
                    )
                var peak = 0f
                for (bin in lo..hi) peak = maxOf(peak, peaks[bin])
                drawLine(
                    primary.copy(alpha = .6f),
                    Offset(pixel.toFloat(), size.height * (.5f - peak * .45f)),
                    Offset(pixel.toFloat(), size.height * (.5f + peak * .45f)),
                    1f,
                )
            }
        }
        val a = x(track.aMs.toDouble()).coerceIn(0f, size.width)
        val b = x(track.bMs.toDouble()).coerceIn(0f, size.width)
        if (b >
            a
        ) {
            drawRect(
                primary.copy(alpha = .12f),
                Offset(a, 0f),
                androidx.compose.ui.geometry
                    .Size(b - a, size.height),
            )
        }
        listOf(track.aMs, track.bMs).forEach { ms ->
            val px = x(ms.toDouble())
            if (px in 0f..size.width) {
                drawLine(secondary, Offset(px, 0f), Offset(px, size.height), 5f)
                drawCircle(secondary, 10f, Offset(px, size.height / 2))
            }
        }
        track.bookmarks.forEach { bmark ->
            val px = x(bmark.sourceMs.toDouble())
            if (px in 0f..size.width) drawLine(Color(0xFFFFA000), Offset(px, 0f), Offset(px, 24f), 4f)
        }
    }
    Text("Source view ${timeLabel(start.toLong())} – ${timeLabel((start + window).toLong())}")
    Text("Zoom", style = MaterialTheme.typography.labelLarge)
    Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 1f..40f)
    if (zoom > 1) Text("Scroll through recording", style = MaterialTheme.typography.labelLarge)
    if (zoom > 1) Slider(value = pan, onValueChange = { pan = it }, valueRange = 0f..1f)
}

@Composable
internal fun SpeechEditor(
    session: MixSession,
    onClose: () -> Unit,
    apply: (SpeechReduction) -> Unit,
) {
    var draft by remember { mutableStateOf(session.ducking) }
    var error by remember { mutableStateOf<String?>(null) }
    EditorWindow("Automatic background-volume reduction", onClose) {
        FilterChip(selected = draft.enabled, onClick = {
            draft = draft.copy(enabled = !draft.enabled)
        }, label = { Text(if (draft.enabled) "Enabled" else "Disabled") })
        Text(
            "Choose a voice-only stem. Local energy/zero-crossing detection estimates speech activity; music or noise in the voice stem can also trigger reduction. Listen and adjust the threshold.",
        )
        Text("Voice / meditation audio")
        session.tracks.forEach { t ->
            FilterChip(selected = draft.voiceTrackId == t.id, onClick = {
                draft =
                    draft.copy(voiceTrackId = t.id, targetTrackIds = draft.targetTrackIds - t.id)
            }, label = { Text(t.name) })
        }
        Text("Reduce these background tracks")
        session.tracks.filterNot { it.id == draft.voiceTrackId }.forEach { t ->
            FilterChip(selected = t.id in draft.targetTrackIds, onClick = {
                draft =
                    draft.copy(
                        targetTrackIds =
                            if (t.id in
                                draft.targetTrackIds
                            ) {
                                draft.targetTrackIds - t.id
                            } else {
                                draft.targetTrackIds + t.id
                            },
                    )
            }, label = { Text(t.name) })
        }
        PercentField("Remaining scheduled volume while speech is active", draft.remainingVolume) {
            draft =
                draft.copy(remainingVolume = it)
        }
        TimeField("How quickly to lower the background", draft.attackMs) { draft = draft.copy(attackMs = it) }
        TimeField("How quickly to restore the background", draft.releaseMs) { draft = draft.copy(releaseMs = it) }
        // Show positive magnitude for simple numeric entry, stored as dB below full scale.
        NumberField("Detection threshold below full scale (dB, 0–90)", (-draft.thresholdDb).toLong()) {
            draft =
                draft.copy(thresholdDb = -it.toDouble())
        }
        if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
        Button(onClick = {
            val d = draft
            if ((d.enabled && d.voiceTrackId == null) ||
                d.remainingVolume !in 0.0..1.0 ||
                d.attackMs !in 0..60_000 ||
                d.releaseMs !in 0..60_000 ||
                d.thresholdDb !in -90.0..0.0
            ) {
                error =
                    "Select a voice and valid reduction, speed and threshold settings."
            } else {
                apply(draft)
            }
        }) { Text("Apply speech reduction") }
    }
}
