package com.whale.ime.compose.tools

internal data class StopwatchLap(val splitMs: Long, val totalMs: Long)

internal data class Stopwatch(
    private val accumulatedMs: Long = 0L,
    private val startedAtMs: Long? = null,
    val laps: List<StopwatchLap> = emptyList(),
) {
    val isRunning: Boolean get() = startedAtMs != null
    val canReset: Boolean get() = isRunning || accumulatedMs > 0 || laps.isNotEmpty()

    fun elapsedAt(nowMs: Long): Long =
        accumulatedMs + (startedAtMs?.let { nowMs - it } ?: 0L)

    fun start(nowMs: Long): Stopwatch =
        if (isRunning) this else copy(startedAtMs = nowMs)

    fun pause(nowMs: Long): Stopwatch =
        if (isRunning) copy(accumulatedMs = elapsedAt(nowMs), startedAtMs = null) else this

    fun recordLap(nowMs: Long): Stopwatch {
        if (!isRunning) return this
        val totalMs = elapsedAt(nowMs)
        val previousTotalMs = laps.lastOrNull()?.totalMs ?: 0L
        return copy(laps = laps + StopwatchLap(totalMs - previousTotalMs, totalMs))
    }
}

internal fun formatStopwatchTime(elapsedMs: Long): String {
    val hours = elapsedMs / 3_600_000
    val minutes = (elapsedMs / 60_000 % 60).toString().padStart(2, '0')
    val seconds = (elapsedMs / 1_000 % 60).toString().padStart(2, '0')
    val hundredths = (elapsedMs / 10 % 100).toString().padStart(2, '0')
    val shortTime = "$minutes:$seconds.$hundredths"
    return if (hours == 0L) shortTime else "${hours.toString().padStart(2, '0')}:$shortTime"
}
