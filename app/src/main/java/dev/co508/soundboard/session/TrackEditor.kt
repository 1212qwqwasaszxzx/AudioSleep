package dev.co508.soundboard.session

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs

fun repeatLabel(mode: RepeatMode): String =
    when (mode) {
        RepeatMode.ONCE -> "Play once"
        RepeatMode.TOTAL_PLAYS -> "Total plays (includes first)"
        RepeatMode.DURATION -> "Repeat for duration"
        RepeatMode.SESSION -> "Repeat until session ends"
    }

@Composable
internal fun TrackEditor(
    original: MixTrack,
    session: MixSession,
    c: SessionController,
    onClose: () -> Unit,
) {
    var draft by remember(original.id) { mutableStateOf(original) }
    var advanced by remember { mutableStateOf(false) }
    val peaks by c.peaks.collectAsStateWithLifecycle()
    val busy by c.busy.collectAsStateWithLifecycle()
    var error by remember { mutableStateOf<String?>(null) }
    var bookmarkTime by remember { mutableLongStateOf(original.aMs) }
    var bookmarkName by remember { mutableStateOf("") }
    var bookmarkNote by remember { mutableStateOf("") }
    LaunchedEffect(original.id) { c.prepareWaveform(original.id) }

    fun snapshot(): MixSession = session.copy(tracks = session.tracks.map { if (it.id == draft.id) draft else it })

    fun scheduled(): ScheduledTrack? =
        try {
            Timeline.compile(snapshot()).tracks.find { it.track.id == draft.id }
        } catch (e: InvalidSession) {
            error = e.message
            null
        }

    fun preview(
        at: Long,
        durationMs: Long = 6000,
    ) {
        c.preview(at.coerceAtLeast(0), durationMs, snapshot = snapshot())
    }
    EditorWindow("Edit ${original.name}", onClose) {
        Text(
            "Source timestamps identify positions inside the original file. Session timestamps identify when a sound plays in the mix.",
        )
        OutlinedTextField(draft.name, {
            draft = draft.copy(name = it)
        }, label = { Text("Audio name") }, modifier = Modifier.fillMaxWidth())
        Text("Source duration ${timeLabel(draft.sourceDurationMs)}")
        if (busy != null) {
            Text(busy.orEmpty())
            TextButton(onClick = c::cancelWork) { Text("Cancel preparation") }
        }
        WaveformSelection(draft, peaks[draft.id]) { a, b -> draft = draft.copy(aMs = a, bMs = b) }
        NumberField("A — source start (ms)", draft.aMs) { draft = draft.copy(aMs = it) }
        NumberField("B — source end (ms)", draft.bMs) { draft = draft.copy(bMs = it) }
        PercentField("Audio volume", draft.volume) { draft = draft.copy(volume = it) }
        Text("Repeat", style = MaterialTheme.typography.titleMedium)
        RepeatMode.entries.forEach { mode ->
            FilterChip(selected = draft.repeat == mode, onClick = {
                draft = draft.copy(repeat = mode)
            }, label = { Text(repeatLabel(mode)) })
        }
        if (draft.repeat == RepeatMode.TOTAL_PLAYS) {
            NumberField("Total plays (1 = once; 3 = first + 2 repeats)", draft.totalPlays.toLong()) {
                draft =
                    draft.copy(totalPlays = if (it in 1..1_000_000) it.toInt() else -1)
            }
        }
        if (draft.repeat ==
            RepeatMode.DURATION
        ) {
            NumberField("Total repeated playback duration (ms)", draft.repeatDurationMs) {
                draft =
                    draft.copy(repeatDurationMs = it)
            }
        }
        Text("Independent fades", style = MaterialTheme.typography.titleMedium)
        NumberField("Fade-in duration (ms; 0 disables)", draft.fadeInMs) { draft = draft.copy(fadeInMs = it) }
        NumberField("Fade-out duration (ms; 0 disables)", draft.fadeOutMs) { draft = draft.copy(fadeOutMs = it) }
        FlowRow {
            FilterChip(selected = draft.fadeMode == FadeMode.EVERY_PLAY, onClick = {
                draft =
                    draft.copy(fadeMode = FadeMode.EVERY_PLAY)
            }, label = { Text("Fades on every play") })
            FilterChip(selected = draft.fadeMode == FadeMode.OUTER_EDGES, onClick = {
                draft =
                    draft.copy(fadeMode = FadeMode.OUTER_EDGES)
            }, label = { Text("First fade-in / final fade-out") })
        }
        NumberField("Loop crossfade (ms; 0 disables)", draft.crossfadeMs) { draft = draft.copy(crossfadeMs = it) }
        Text(
            "Crossfades overlap adjacent plays and shorten total duration. At internal boundaries crossfade replaces per-play fades to avoid double attenuation. Outer fades still apply.",
        )
        Text("Transition previews", style = MaterialTheme.typography.titleMedium)
        Text("Auditions use this draft without saving it. Main session progress stays paused.")
        FlowRow {
            TextButton(
                onClick = { scheduled()?.let { preview(it.startMs, draft.fadeInMs + 3000) } },
            ) { Text("Preview fade-in") }
            TextButton(onClick = {
                scheduled()?.let {
                    preview((it.endMs - draft.fadeOutMs - 1500).coerceAtLeast(it.startMs), draft.fadeOutMs + 3000)
                }
            }) { Text("Preview fade-out") }
            TextButton(onClick = {
                scheduled()?.let {
                    preview((it.startMs + it.stepMs - 1500).coerceAtLeast(it.startMs), draft.crossfadeMs + 3000)
                }
            }) { Text("Preview loop boundary") }
            TextButton(
                onClick = { scheduled()?.let { preview(it.endMs - 2000) } },
            ) { Text("Preview audio-end transition") }
            TextButton(onClick = { c.previewTransport.stop() }) { Text("Stop preview") }
        }
        TextButton(onClick = {
            advanced = !advanced
        }) { Text(if (advanced) "Hide schedules and bookmarks" else "Schedules, bookmarks and notes") }
        if (advanced) {
            HorizontalDivider()
            Text("Start audio", style = MaterialTheme.typography.titleMedium)
            TriggerEditor(
                draft.start,
                session.tracks.filterNot { it.id == draft.id },
            ) { draft = draft.copy(start = it) }
            Text("Volume changes", style = MaterialTheme.typography.titleMedium)
            draft.changes.forEach { change ->
                Card(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TriggerEditor(change.trigger, session.tracks.filterNot { it.id == draft.id }) { trigger ->
                            draft =
                                draft.copy(
                                    changes =
                                        draft.changes.map {
                                            if (it.id ==
                                                change.id
                                            ) {
                                                it.copy(trigger = trigger)
                                            } else {
                                                it
                                            }
                                        },
                                )
                        }
                        PercentField("Target volume", change.target) { target ->
                            draft =
                                draft.copy(
                                    changes =
                                        draft.changes.map {
                                            if (it.id ==
                                                change.id
                                            ) {
                                                it.copy(target = target)
                                            } else {
                                                it
                                            }
                                        },
                                )
                        }
                        NumberField("Transition duration (ms; 0 = immediate)", change.transitionMs) { duration ->
                            draft =
                                draft.copy(
                                    changes =
                                        draft.changes.map {
                                            if (it.id ==
                                                change.id
                                            ) {
                                                it.copy(transitionMs = duration)
                                            } else {
                                                it
                                            }
                                        },
                                )
                        }
                        FlowRow {
                            TextButton(onClick = {
                                scheduled()
                                    ?.changes
                                    ?.find {
                                        it.atMs ==
                                            (
                                                change.trigger.timeMs +
                                                    (
                                                        change.trigger.afterTrackId?.let { id ->
                                                            runCatching {
                                                                Timeline
                                                                    .compile(snapshot())
                                                                    .tracks
                                                                    .find { t ->
                                                                        t.track.id ==
                                                                            id
                                                                    }?.endMs
                                                            }.getOrNull()
                                                        }
                                                            ?: 0
                                                    )
                                            )
                                    }?.let { preview(it.atMs - 1500, it.transitionMs + 3000) }
                            }) { Text("Preview change") }
                            TextButton(onClick = {
                                draft =
                                    draft.copy(changes = draft.changes.filterNot { it.id == change.id })
                            }) { Text("Delete change") }
                        }
                    }
                }
            }
            TextButton(onClick = {
                draft =
                    draft.copy(changes = draft.changes + VolumeChange(trigger = draft.start, target = draft.volume))
            }) { Text("Add volume change") }
            HorizontalDivider()
            Text("Bookmarks — source timestamps", style = MaterialTheme.typography.titleMedium)
            NumberField("New bookmark source timestamp (ms)", bookmarkTime) { bookmarkTime = it }
            OutlinedTextField(bookmarkName, {
                bookmarkName = it
            }, label = { Text("Bookmark name") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(bookmarkNote, {
                bookmarkNote = it
            }, label = { Text("Optional bookmark note") }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = {
                if (bookmarkTime !in 0..draft.sourceDurationMs ||
                    bookmarkName.isBlank()
                ) {
                    error = "Bookmark needs a name and a valid source timestamp."
                } else {
                    draft =
                        draft.copy(
                            bookmarks =
                                draft.bookmarks +
                                    Bookmark(sourceMs = bookmarkTime, name = bookmarkName, note = bookmarkNote),
                        )
                    bookmarkName = ""
                    bookmarkNote = ""
                }
            }) { Text("Add bookmark") }
            draft.bookmarks.forEach { b ->
                Card(Modifier.fillMaxWidth()) {
                    Column {
                        NumberField("Source time (ms)", b.sourceMs) { value ->
                            draft =
                                draft.copy(
                                    bookmarks =
                                        draft.bookmarks.map {
                                            if (it.id ==
                                                b.id
                                            ) {
                                                it.copy(sourceMs = value)
                                            } else {
                                                it
                                            }
                                        },
                                )
                        }
                        OutlinedTextField(b.name, { name ->
                            draft =
                                draft.copy(
                                    bookmarks =
                                        draft.bookmarks.map {
                                            if (it.id ==
                                                b.id
                                            ) {
                                                it.copy(name = name)
                                            } else {
                                                it
                                            }
                                        },
                                )
                        }, label = { Text("Bookmark name") })
                        OutlinedTextField(b.note, { note ->
                            draft =
                                draft.copy(
                                    bookmarks =
                                        draft.bookmarks.map {
                                            if (it.id ==
                                                b.id
                                            ) {
                                                it.copy(note = note)
                                            } else {
                                                it
                                            }
                                        },
                                )
                        }, label = { Text("Bookmark note") })
                        FlowRow {
                            TextButton(onClick = { draft = draft.copy(aMs = b.sourceMs) }) { Text("Set A") }
                            TextButton(onClick = { draft = draft.copy(bMs = b.sourceMs) }) { Text("Set B") }
                            TextButton(onClick = {
                                if (b.sourceMs !in
                                    draft.aMs until draft.bMs
                                ) {
                                    error =
                                        "Bookmark is outside A–B. Adjust the selection first."
                                } else {
                                    scheduled()?.let { preview(it.startMs + b.sourceMs - draft.aMs) }
                                }
                            }) { Text("Jump / audition first play") }
                            TextButton(onClick = {
                                if (b.sourceMs !in draft.aMs until draft.bMs) {
                                    error = "Bookmark is outside A–B."
                                } else {
                                    draft =
                                        draft.copy(
                                            changes =
                                                draft.changes +
                                                    VolumeChange(
                                                        trigger =
                                                            draft.start.copy(
                                                                timeMs =
                                                                    draft.start.timeMs + b.sourceMs - draft.aMs,
                                                            ),
                                                    ),
                                        )
                                }
                            }) { Text("Volume change on first play") }
                            TextButton(onClick = {
                                draft =
                                    draft.copy(bookmarks = draft.bookmarks.filterNot { it.id == b.id })
                            }) { Text("Delete bookmark") }
                        }
                    }
                }
            }
            OutlinedTextField(draft.notes, {
                draft = draft.copy(notes = it)
            }, label = { Text("Audio notes") }, modifier = Modifier.fillMaxWidth())
        }
        if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
        FlowRow {
            Button(onClick = {
                c.updateTrack(draft.id) { draft }
                onClose()
            }, enabled = busy == null) { Text("Save audio settings") }
            TextButton(onClick = {
                error =
                    try {
                        Timeline.compile(snapshot())
                        "Settings are valid"
                    } catch (e: InvalidSession) {
                        e.message
                    }
            }) { Text("Validate settings") }
        }
    }
}

@Composable
internal fun TriggerEditor(
    trigger: Trigger,
    tracks: List<MixTrack>,
    onChange: (Trigger) -> Unit,
) {
    FlowRow {
        FilterChip(selected = trigger.afterTrackId == null, onClick = {
            onChange(trigger.copy(afterTrackId = null))
        }, label = { Text("At session time / delay") })
        tracks.forEach { t ->
            FilterChip(selected = trigger.afterTrackId == t.id, onClick = {
                onChange(trigger.copy(afterTrackId = t.id))
            }, label = { Text("After ${t.name} ends") })
        }
    }
    NumberField(
        if (trigger.afterTrackId ==
            null
        ) {
            "Session time (ms; 0 = immediately)"
        } else {
            "Delay after audio ends (ms; 0 = immediately)"
        },
        trigger.timeMs,
    ) { onChange(trigger.copy(timeMs = it)) }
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
    Text(if (peaks == null) "Waveform is preparing…" else "Drag A/B handles • zoom ${"%.1f".format(zoom)}×")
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
    Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 1f..40f)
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
        NumberField("Reduction attack (ms)", draft.attackMs) { draft = draft.copy(attackMs = it) }
        NumberField("Restore release (ms)", draft.releaseMs) { draft = draft.copy(releaseMs = it) }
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
