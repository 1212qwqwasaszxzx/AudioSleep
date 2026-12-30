package dev.co508.soundboard.session

import dev.co508.soundboard.data.Sound
import java.math.BigDecimal
import java.math.RoundingMode

/** User time input is exact to a millisecond; never parse through floating-point seconds. */
fun parseMixTime(text: String): Long? =
    try {
        val parts = text.trim().split(':')
        require(parts.size in 1..3 && parts.all { it.isNotBlank() })
        val seconds = parts.last().toBigDecimal()
        require(seconds >= BigDecimal.ZERO && seconds.scale() <= 3)
        if (parts.size > 1) require(seconds < BigDecimal(60))
        val minutes = if (parts.size > 1) parts[parts.lastIndex - 1].toLong() else 0
        val hours = if (parts.size == 3) parts[0].toLong() else 0
        require(minutes >= 0 && hours >= 0 && (parts.size != 3 || minutes < 60))
        val value =
            seconds
                .multiply(BigDecimal(1000))
                .add(BigDecimal(minutes).multiply(BigDecimal(60_000)))
                .add(BigDecimal(hours).multiply(BigDecimal(3_600_000)))
                .setScale(0, RoundingMode.UNNECESSARY)
                .longValueExact()
        value.takeIf { it in 0..604_800_000 }
    } catch (_: Exception) {
        null
    }

fun editTime(ms: Long): String {
    if (ms < 0) return ""
    return if (ms < 3_600_000) {
        "%d:%02d.%03d".format(java.util.Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms % 1000)
    } else {
        "%d:%02d:%02d.%03d".format(java.util.Locale.ROOT, ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
    }
}

fun shortDuration(ms: Long): String =
    when {
        ms < 0 -> "Choose a time"
        ms == 0L -> "Immediately"
        ms < 1000 -> "$ms ms"
        ms % 60_000 == 0L -> "${ms / 60_000} min"
        ms % 1000 == 0L -> "${ms / 1000} s"
        else -> "${BigDecimal(ms).divide(BigDecimal(1000)).stripTrailingZeros().toPlainString()} s"
    }

fun volumeChangeSummary(
    track: MixTrack,
    change: VolumeChange,
    tracks: List<MixTrack>,
): String {
    val source = tracks.find { it.id == change.trigger.afterTrackId }?.name ?: "missing audio"
    val whenText =
        if (change.trigger.afterTrackId == null) {
            "At ${editTime(change.trigger.timeMs)}"
        } else if (change.trigger.timeMs == 0L) {
            "When $source ends"
        } else {
            "${shortDuration(change.trigger.timeMs)} after $source ends"
        }
    val volume =
        BigDecimal
            .valueOf(
                change.target * 100,
            ).setScale(2, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
    val transition = if (change.transitionMs == 0L) "immediately" else "over ${shortDuration(change.transitionMs)}"
    return "$whenText → ${track.name} to $volume% $transition"
}

fun libraryTrack(
    sound: Sound,
    durationMs: Long,
): MixTrack =
    MixTrack(
        name = sound.name,
        uri = sound.uri,
        sourceDurationMs = durationMs,
        volume = sound.volumePercent.coerceIn(0, 100) / 100.0,
    )
