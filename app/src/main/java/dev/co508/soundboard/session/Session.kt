package dev.co508.soundboard.session

import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

@Serializable
data class MixSession(
    val id: String = newId(),
    val name: String = "New session",
    val durationMs: Long = 1_800_000,
    val masterVolume: Double = 1.0,
    val finalFadeMs: Long = 0,
    val tracks: List<MixTrack> = emptyList(),
    val ducking: SpeechReduction = SpeechReduction(),
    val schemaVersion: Int = 1,
)

@Serializable
enum class RepeatMode { ONCE, TOTAL_PLAYS, DURATION, SESSION }

@Serializable
enum class FadeMode { EVERY_PLAY, OUTER_EDGES }

/** Session time, or the effective end of a track plus a nonnegative delay. */
@Serializable
data class Trigger(
    val timeMs: Long = 0,
    val afterTrackId: String? = null,
)

@Serializable
data class VolumeChange(
    val id: String = newId(),
    val trigger: Trigger = Trigger(),
    val target: Double = 1.0,
    val transitionMs: Long = 0,
)

@Serializable
data class Bookmark(
    val id: String = newId(),
    val sourceMs: Long,
    val name: String,
    val note: String = "",
)

@Serializable
data class MixTrack(
    val id: String = newId(),
    val name: String,
    val uri: String,
    val sourceDurationMs: Long,
    val aMs: Long = 0,
    val bMs: Long = sourceDurationMs,
    val repeat: RepeatMode = RepeatMode.ONCE,
    val totalPlays: Int = 1,
    val repeatDurationMs: Long = sourceDurationMs,
    val volume: Double = 1.0,
    val fadeInMs: Long = 0,
    val fadeOutMs: Long = 0,
    val fadeMode: FadeMode = FadeMode.OUTER_EDGES,
    val crossfadeMs: Long = 0,
    val start: Trigger = Trigger(),
    val changes: List<VolumeChange> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val notes: String = "",
    val enabled: Boolean = true,
)

@Serializable
data class SpeechReduction(
    val enabled: Boolean = false,
    val voiceTrackId: String? = null,
    val targetTrackIds: Set<String> = emptySet(),
    /** Multiplier, e.g. .25 leaves 25% of the current scheduled volume. */
    val remainingVolume: Double = 0.25,
    val attackMs: Long = 100,
    val releaseMs: Long = 500,
    val thresholdDb: Double = -35.0,
)

/** Snapshot history includes removed tracks, URI references and every setting. */
class SessionHistory(
    initial: MixSession,
) {
    var current: MixSession = initial
        private set
    private val past = ArrayDeque<MixSession>()
    private val future = ArrayDeque<MixSession>()
    private var mergeKey: String? = null

    fun endGroup() {
        mergeKey = null
    }

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    fun edit(
        session: MixSession,
        group: String? = null,
    ) {
        if (session == current) return
        if (group == null || group != mergeKey) past.addLast(current)
        mergeKey = group
        if (past.size > 100) past.removeFirst()
        current = session
        future.clear()
    }

    fun undo(): MixSession {
        endGroup()
        if (canUndo) {
            future.addLast(current)
            current = past.removeLast()
        }
        return current
    }

    fun redo(): MixSession {
        endGroup()
        if (canRedo) {
            past.addLast(current)
            current = future.removeLast()
        }
        return current
    }
}

fun MixSession.duplicate(): MixSession = copy(id = newId(), name = "$name (copy)")
