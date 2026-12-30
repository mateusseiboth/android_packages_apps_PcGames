package org.lineageos.pcgames.core

/**
 * The game's frame times over the last moments: the average, the slowest and fastest of the last frames, the "1% low"
 * (the frame rate of the slowest 1% of frames, over a longer stretch) and the last frames for the graph, newest last.
 */
data class HudFrameStats(
    val averageMillis: Double,
    val lowFps: Double?,
    val minMillis: Double,
    val maxMillis: Double,
    val recentMillis: List<Double>,
)

/**
 * The frame times of one picture from the moments its frames reached the screen (present times, in nanoseconds of one
 * monotonic clock), in any order and repeated between readings: only the frames newer than the last one seen count.
 * When a reading does not reach back to that frame (frames were missed in between), the first gap is not a frame time
 * and is left out; so is a pause longer than [MAX_GAP_NANOS]. One thread only.
 */
class FrameTimes(private val capacity: Int = CAPACITY) {
    private val millis = ArrayDeque<Double>()
    private var lastPresent = 0L
    private var lastAddedMillis = 0L

    /** Adds the frames of one reading taken at [nowMillis] (uptime); true when it had new frames. */
    fun add(presentTimes: List<Long>, nowMillis: Long): Boolean {
        val sorted = presentTimes.filter { it > 0L && it != Long.MAX_VALUE }.sorted()
        val newer = sorted.filter { it > lastPresent }
        if (newer.isEmpty()) return false
        var previous = lastPresent.takeIf { it > 0L && it in sorted } ?: 0L
        newer.forEach { present ->
            val gap = present - previous
            if (previous > 0L && gap <= MAX_GAP_NANOS) push(gap / NANOS_PER_MILLI)
            previous = present
        }
        lastPresent = newer.last()
        lastAddedMillis = nowMillis
        return true
    }

    /** One frame of a source that misses none (the hub's own frames, for the preview): the gap from the last one is a frame time. */
    fun addFrame(presentNanos: Long, nowMillis: Long) {
        val gap = presentNanos - lastPresent
        if (lastPresent > 0L && gap in 1L..MAX_GAP_NANOS) push(gap / NANOS_PER_MILLI)
        lastPresent = presentNanos
        lastAddedMillis = nowMillis
    }

    fun clear() {
        millis.clear()
        lastPresent = 0L
        lastAddedMillis = 0L
    }

    /** The numbers of the last frames, or null with too few frames or none for [STALE_MILLIS] (a paused game). */
    fun stats(nowMillis: Long): HudFrameStats? {
        if (millis.size < MIN_FRAMES || nowMillis - lastAddedMillis > STALE_MILLIS) return null
        val recent = millis.toList().takeLast(RECENT_FRAMES)
        val worstCount = maxOf(MIN_WORST, Math.round(millis.size * LOW_SHARE).toInt())
        val worst = millis.sortedDescending().take(worstCount)
        return HudFrameStats(
            averageMillis = recent.average(),
            lowFps = MILLIS_PER_SECOND / worst.average(),
            minMillis = recent.min(),
            maxMillis = recent.max(),
            recentMillis = millis.toList().takeLast(GRAPH_FRAMES),
        )
    }

    private fun push(value: Double) {
        millis.addLast(value)
        while (millis.size > capacity) millis.removeFirst()
    }

    companion object {
        /** About ten seconds at 100 frames per second: the stretch the 1% low covers. */
        const val CAPACITY = 1_000
        const val STALE_MILLIS = 2_000L
        const val RECENT_FRAMES = 120
        const val GRAPH_FRAMES = 240
        private const val MIN_FRAMES = 2
        private const val MIN_WORST = 2
        private const val LOW_SHARE = 0.01
        private const val MAX_GAP_NANOS = 1_000_000_000L
        private const val NANOS_PER_MILLI = 1_000_000.0
        private const val MILLIS_PER_SECOND = 1_000.0
    }
}

/**
 * SurfaceFlinger's frame statistics of one layer (`dumpsys SurfaceFlinger --latency <layer>`): the refresh period on
 * the first line, then one line per frame of its last display frames (64 of them) with the desired present time, the
 * actual present time and the time the frame was ready, in nanoseconds. A frame not on screen yet has no actual time
 * (0 or the largest number).
 */
object LayerLatency {
    private const val ACTUAL = 1
    private val SEPARATORS = Regex("\\s+")

    fun presentTimes(dump: String): List<Long> = dump.lineSequence().drop(1).mapNotNull { line ->
        line.trim().split(SEPARATORS).getOrNull(ACTUAL)?.toLongOrNull()?.takeIf { it > 0L && it != Long.MAX_VALUE }
    }.toList()
}

/**
 * The layers SurfaceFlinger lists (`dumpsys SurfaceFlinger --list`): one per line, as
 * `RequestedLayerState{<name> parentId=12 z=3}` on this version, the bare name on older ones. A layer's name is what
 * `--latency` takes. Names carry their window's title: `SurfaceView[<package>/<activity>](BLAST)#<n>` for the
 * SurfaceView most games draw into (GameActivity, Unity, Unreal), `<package>/<activity>#<n>` for the window's own
 * buffer (NativeActivity, apps).
 */
object LayerNames {
    private const val PREFIX = "RequestedLayerState{"
    private val ENDS = listOf(" parentId=", " relativeParentId=", " mirrorId=", " !handle", " z=", " layerStack=")

    fun parse(list: String): List<String> = list.lineSequence().map(String::trim).filter { it.isNotEmpty() }.map(::nameOf).toList()

    /** The layers that may hold [app]'s picture: its SurfaceViews' buffers first, then its windows' buffers. */
    fun candidates(names: List<String>, app: String): List<String> {
        val surfaces = names.filter { it.startsWith("SurfaceView[$app/") && it.contains("(BLAST)") }
        val windows = names.filter { it.startsWith("$app/") }
        return surfaces + windows
    }

    private fun nameOf(line: String): String {
        if (!line.startsWith(PREFIX)) return line
        val body = line.removePrefix(PREFIX)
        val end = ENDS.map { body.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: body.lastIndexOf('}').takeIf { it >= 0 } ?: body.length
        return body.substring(0, end)
    }
}
