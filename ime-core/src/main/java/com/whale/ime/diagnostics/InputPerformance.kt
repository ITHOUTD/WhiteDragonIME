package com.whale.ime.diagnostics

import androidx.annotation.Keep
import com.whale.ime.preference.ManagedPreference
import java.util.Locale

/** In-memory timing only. Callers supply fixed categories and elapsed times. */
object InputPerformance {
    enum class Stage {
        TOUCH_DOWN_AGE, TOUCH_UP_AGE, TOUCH_DISPATCH, KEY_FEEDBACK, KEY_DISPATCH,
        ENGINE, RIME_PROCESS, RIME_CONTEXT, RIME_CANDIDATES, CANDIDATE_PUBLISH,
        KEYBOARD_DRAW, CANDIDATE_DRAW, EDITOR_READ, EDITOR_WRITE, FRAME_TOTAL,
    }

    private const val CAPACITY = 1024
    private class Samples {
        private val nanos = LongArray(CAPACITY)
        private var count = 0L

        @Synchronized
        fun add(duration: Long) {
            nanos[(count % CAPACITY).toInt()] = duration
            count++
        }

        @Synchronized
        fun snapshot(): Pair<Long, LongArray> =
            count to nanos.copyOf(minOf(count, CAPACITY.toLong()).toInt())
    }

    private class Session {
        val series = Array(Stage.entries.size) { Samples() }
        var droppedFrameReports = 0L
    }

    @Volatile private var session: Session? = null
    val enabled: Boolean get() = session != null

    @Keep
    private val preferenceListener = ManagedPreference.OnChangeListener<Boolean> { _, enabled ->
        session = if (enabled) Session() else null
    }

    fun bind(preference: ManagedPreference<Boolean>) {
        preferenceListener.onChange(preference.key, preference.getValue())
        preference.registerOnChangeListener(preferenceListener)
    }

    fun reset() {
        if (enabled) session = Session()
    }

    inline fun <T> measure(stage: Stage, block: () -> T): T {
        if (!enabled) return block()
        val start = System.nanoTime()
        try {
            return block()
        } finally {
            record(stage, System.nanoTime() - start)
        }
    }

    fun record(stage: Stage, nanos: Long) {
        if (nanos >= 0) session?.series?.get(stage.ordinal)?.add(nanos)
    }

    fun recordFrame(nanos: Long, droppedReports: Int) {
        val active = session ?: return
        if (nanos >= 0) active.series[Stage.FRAME_TOTAL.ordinal].add(nanos)
        synchronized(active) { active.droppedFrameReports += droppedReports }
    }

    fun report(): String {
        val active = session ?: return "输入性能诊断已关闭"
        return buildString {
            appendLine("输入性能 · 单位 ms · 每项最近 $CAPACITY 样本")
            appendLine("阶段 | 样本/总数 | P50 | P95 | P99 | >16.7 ms")
            for (stage in Stage.entries) {
                val (count, values) = active.series[stage.ordinal].snapshot()
                if (values.isEmpty()) continue
                values.sort()
                fun percentile(p: Int): Double = values[(values.size * p + 99) / 100 - 1] / 1e6
                appendLine(String.format(
                    Locale.ROOT, "%s | %d/%d | %.3f | %.3f | %.3f | %d",
                    stage.name, values.size, count, percentile(50), percentile(95), percentile(99),
                    values.count { it > 16_700_000 },
                ))
            }
            append("未送达的帧统计回调: ${synchronized(active) { active.droppedFrameReports }}")
        }
    }
}
