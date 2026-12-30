package dev.co508.soundboard.session

import kotlin.math.min

class InvalidSession(
    val problems: List<String>,
) : IllegalArgumentException(problems.joinToString("\n"))

data class ResolvedChange(
    val atMs: Long,
    val target: Double,
    val transitionMs: Long,
)

data class ScheduledTrack(
    val track: MixTrack,
    val startMs: Long,
    val endMs: Long,
    val changes: List<ResolvedChange>,
) {
    val lengthMs: Long get() = track.bMs - track.aMs
    val stepMs: Long get() = lengthMs - track.crossfadeMs

    fun volumeAt(sessionMs: Double): Double {
        var value = track.volume
        for (change in changes) {
            if (sessionMs < change.atMs) break
            if (change.transitionMs > 0 && sessionMs < change.atMs + change.transitionMs) {
                return value + (change.target - value) * (sessionMs - change.atMs) / change.transitionMs
            }
            value = change.target
        }
        return value
    }

    /** Up to two overlapping source voices, represented by source time and gain. */
    fun voicesAt(
        sessionMs: Double,
        emit: (sourceMs: Double, gain: Double) -> Unit,
    ) {
        if (sessionMs < startMs || sessionMs >= endMs || !track.enabled) return
        val elapsed = sessionMs - startMs
        val iteration = (elapsed / stepMs).toLong()
        for (i in maxOf(0, iteration - 1)..iteration) {
            if (track.repeat == RepeatMode.ONCE && i > 0) continue
            if (track.repeat == RepeatMode.TOTAL_PLAYS && i >= track.totalPlays) continue
            val offset = elapsed - i * stepMs
            if (offset < 0 || offset >= lengthMs) continue
            val iterationStart = startMs + i * stepMs
            // No incoming iteration may start beyond the actual track end.
            if (iterationStart >= endMs) continue
            val iterationEnd = min(iterationStart + lengthMs, endMs)
            val hasPrevious = i > 0
            val hasNext =
                track.repeat != RepeatMode.ONCE &&
                    (track.repeat != RepeatMode.TOTAL_PLAYS || i + 1 < track.totalPlays) &&
                    iterationStart + stepMs < endMs
            var gain = volumeAt(sessionMs)
            if (hasPrevious && track.crossfadeMs > 0) gain *= min(1.0, offset / track.crossfadeMs)
            if (hasNext && track.crossfadeMs > 0) {
                gain *= min(1.0, (lengthMs - offset) / track.crossfadeMs)
            }
            val every = track.fadeMode == FadeMode.EVERY_PLAY
            if (every) {
                // A crossfade replaces internal fades, rather than multiplying them.
                if (!hasPrevious || track.crossfadeMs == 0L) {
                    gain *= ramp(offset, track.fadeInMs)
                }
                if (!hasNext || track.crossfadeMs == 0L || iterationEnd == endMs) {
                    gain *= ramp(iterationEnd - sessionMs, track.fadeOutMs)
                }
            } else {
                gain *= ramp(elapsed, track.fadeInMs)
                gain *= ramp(endMs - sessionMs, track.fadeOutMs)
            }
            emit(track.aMs + offset, gain)
        }
    }
}

internal fun ramp(
    remaining: Double,
    durationMs: Long,
): Double = if (durationMs == 0L) 1.0 else (remaining / durationMs).coerceIn(0.0, 1.0)

data class Timeline(
    val session: MixSession,
    val tracks: List<ScheduledTrack>,
) {
    fun finalGainAt(ms: Double): Double =
        if (ms < 0 || ms >= session.durationMs) {
            0.0
        } else {
            session.masterVolume * ramp(session.durationMs - ms, session.finalFadeMs)
        }

    companion object {
        fun compile(session: MixSession): Timeline {
            val problems = mutableListOf<String>()

            fun check(
                ok: Boolean,
                message: String,
            ) {
                if (!ok) problems += message
            }
            check(session.schemaVersion == 1, "Unsupported session version ${session.schemaVersion}")
            // Long clocks are supported; this safety limit also bounds export sizes/overflow.
            check(session.durationMs in 1..604_800_000, "Session duration must be between 1 ms and 7 days")
            check(session.name.isNotBlank(), "Session name is required")
            check(session.masterVolume.isFinite() && session.masterVolume in 0.0..1.0, "Master volume must be 0–100%")
            check(session.finalFadeMs in 0..session.durationMs, "Final fade must fit the session duration")
            check(session.tracks.size <= 128, "A session supports up to 128 tracks")
            val ids = session.tracks.map { it.id }
            check(ids.distinct().size == ids.size, "Track IDs must be unique")
            val byId = session.tracks.associateBy { it.id }
            session.tracks.forEach { t ->
                val label = t.name.ifBlank { t.id }
                val length = t.bMs - t.aMs
                check(t.sourceDurationMs in 1..604_800_000, "$label: source duration must be between 1 ms and 7 days")
                check(
                    t.aMs >= 0 && t.bMs <= t.sourceDurationMs && length > 0,
                    "$label: A must precede B within the source duration",
                )
                check(t.volume.isFinite() && t.volume in 0.0..1.0, "$label: volume must be 0–100%")
                check(t.totalPlays in 1..1_000_000, "$label: total plays must be 1–1000000 (includes the first play)")
                check(t.repeatDurationMs > 0, "$label: repeat duration must be positive")
                check(t.fadeInMs >= 0 && t.fadeOutMs >= 0, "$label: fade durations cannot be negative")
                check(
                    t.crossfadeMs >= 0 && t.crossfadeMs <= length / 2,
                    "$label: crossfade must be 0–half of the A–B range",
                )
                check(
                    t.repeat != RepeatMode.ONCE || t.crossfadeMs == 0L,
                    "$label: crossfade requires repeated playback",
                )
                if (t.fadeInMs >= 0 && t.fadeOutMs >= 0 && length > 0) {
                    check(
                        t.fadeInMs <= length && t.fadeOutMs <= length && t.fadeInMs <= length - t.fadeOutMs,
                        "$label: fade-in plus fade-out must fit the A–B range",
                    )
                }
                (listOf(t.start) + t.changes.map { it.trigger }).forEach { trigger ->
                    check(trigger.timeMs in 0..604_800_000, "$label: trigger time/delay must be 0–7 days")
                    check(
                        trigger.afterTrackId == null || trigger.afterTrackId in byId,
                        "$label: trigger refers to a removed track",
                    )
                }
                check(
                    t.changes
                        .map { it.id }
                        .distinct()
                        .size == t.changes.size,
                    "$label: volume event IDs must be unique",
                )
                t.changes.forEach { change ->
                    check(change.target.isFinite() && change.target in 0.0..1.0, "$label: target volume must be 0–100%")
                    check(change.transitionMs in 0..session.durationMs, "$label: transition must fit the session")
                }
                t.bookmarks.forEach { b ->
                    check(b.sourceMs in 0..t.sourceDurationMs, "$label: bookmark '${b.name}' is outside the source")
                    check(b.name.isNotBlank(), "$label: bookmark name is required")
                }
            }
            val d = session.ducking
            check(!d.enabled || d.voiceTrackId in byId, "Speech reduction needs a voice track")
            check(
                d.targetTrackIds.all {
                    it in byId && it != d.voiceTrackId
                },
                "Speech reduction targets must exist and differ from the voice track",
            )
            check(
                d.remainingVolume.isFinite() && d.remainingVolume in 0.0..1.0,
                "Speech reduction remaining volume must be 0–100%",
            )
            check(
                d.attackMs in 0..60_000 && d.releaseMs in 0..60_000,
                "Speech reduction attack/release must be 0–60000 ms",
            )
            check(d.thresholdDb.isFinite() && d.thresholdDb in -90.0..0.0, "Speech threshold must be -90–0 dB")
            if (problems.isNotEmpty()) throw InvalidSession(problems)
            val starts = mutableMapOf<String, Long>()
            val ends = mutableMapOf<String, Long>()
            val visiting = mutableSetOf<String>()

            fun resolve(id: String): Long {
                ends[id]?.let { return it }
                if (!visiting.add(
                        id,
                    )
                ) {
                    throw InvalidSession(listOf("Circular end-of-audio dependency at ${byId[id]?.name}"))
                }
                val t = byId.getValue(id)
                val start = t.start.timeMs + (t.start.afterTrackId?.let { resolve(it) } ?: 0L)
                val length = t.bMs - t.aMs
                val naturalLength =
                    when (t.repeat) {
                        RepeatMode.ONCE -> length
                        RepeatMode.TOTAL_PLAYS -> length + (t.totalPlays - 1L) * (length - t.crossfadeMs)
                        RepeatMode.DURATION -> t.repeatDurationMs
                        RepeatMode.SESSION -> session.durationMs
                    }
                val end = min(session.durationMs, start + naturalLength)
                check(start < session.durationMs, "${t.name}: start is at or beyond session end")
                if (start < end) {
                    check(
                        t.fadeInMs <= end - start - t.fadeOutMs,
                        "${t.name}: fades do not fit effective playback duration",
                    )
                }
                starts[id] = start
                ends[id] = end
                visiting.remove(id)
                return end
            }
            session.tracks.forEach { resolve(it.id) }
            val scheduled =
                session.tracks.map { t ->
                    val events =
                        t.changes
                            .map {
                                ResolvedChange(
                                    it.trigger.timeMs + (it.trigger.afterTrackId?.let(ends::getValue) ?: 0),
                                    it.target,
                                    it.transitionMs,
                                )
                            }.sortedBy { it.atMs }
                    events.forEachIndexed { index, e ->
                        check(
                            e.atMs >= starts.getValue(t.id) && e.atMs < ends.getValue(t.id),
                            "${t.name}: volume change must occur during track playback",
                        )
                        check(
                            e.transitionMs <= ends.getValue(t.id) - e.atMs,
                            "${t.name}: volume transition extends past track end",
                        )
                        if (index > 0) {
                            val prev = events[index - 1]
                            check(
                                e.atMs > prev.atMs && e.atMs >= prev.atMs + prev.transitionMs,
                                "${t.name}: volume changes conflict or overlap",
                            )
                        }
                    }
                    // Volume dependencies don't determine ends, but reject cycles in the full trigger graph.
                    ScheduledTrack(t, starts.getValue(t.id), ends.getValue(t.id), events)
                }
            val visited = mutableSetOf<String>()
            visiting.clear()

            fun visit(id: String) {
                if (id in visiting) throw InvalidSession(listOf("Circular trigger dependency at ${byId[id]?.name}"))
                if (!visited.add(id)) return
                visiting.add(id)
                val t = byId.getValue(id)
                (listOf(t.start) + t.changes.map { it.trigger }).mapNotNull { it.afterTrackId }.forEach(::visit)
                visiting.remove(id)
            }
            ids.forEach(::visit)
            if (problems.isNotEmpty()) throw InvalidSession(problems)
            return Timeline(session, scheduled)
        }
    }
}
