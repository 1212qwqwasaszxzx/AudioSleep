package dev.co508.soundboard.session

/** Countdown uses the paused session clock; wall deadline uses UTC epoch milliseconds. */
sealed interface SleepTimer {
    val fadeMs: Long

    data class Countdown(
        val endSessionMs: Long,
        override val fadeMs: Long,
    ) : SleepTimer

    data class WallClock(
        val deadlineEpochMs: Long,
        override val fadeMs: Long,
    ) : SleepTimer
}

data class Deadline(
    val remainingMs: Long,
    val gain: Double,
)

fun sleepDeadline(
    timer: SleepTimer?,
    sessionMs: Long,
    epochMs: Long,
): Deadline? {
    if (timer == null) return null
    val remaining =
        when (timer) {
            is SleepTimer.Countdown -> timer.endSessionMs - sessionMs
            is SleepTimer.WallClock -> timer.deadlineEpochMs - epochMs
        }.coerceAtLeast(0)
    return Deadline(remaining, if (remaining == 0L) 0.0 else ramp(remaining.toDouble(), timer.fadeMs))
}

fun validateTimer(
    remainingMs: Long,
    fadeMs: Long,
) {
    require(remainingMs > 0) { "Timer deadline must be in the future" }
    require(fadeMs in 0..remainingMs) { "Timer fade must be between 0 ms and the remaining timer duration" }
}
