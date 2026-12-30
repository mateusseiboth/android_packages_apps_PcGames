package org.lineageos.pcgames.hud

import android.os.ParcelFileDescriptor
import android.os.ServiceManager
import android.util.Log
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.lineageos.pcgames.core.FrameTimes
import org.lineageos.pcgames.core.HudFrameStats
import org.lineageos.pcgames.core.LayerLatency
import org.lineageos.pcgames.core.LayerNames

/**
 * The game's frame times, from SurfaceFlinger's frame statistics of its layer: the same as `dumpsys SurfaceFlinger
 * --latency <layer>`, through SurfaceFlinger's binder dump (DUMP permission). It covers the last 64 display frames
 * (about a second at 60 Hz, a quarter of a second at 240 Hz), so it is read four times a second. The layer is found
 * from `--list`: the app's SurfaceView buffers first, then its windows' buffers, the one that presented the most frames.
 *
 * Limits: the times are when frames reached the screen, so a frame the compositor dropped is a longer frame here; a
 * window of a Linux game belongs to the compositor's app, whose busiest window counts; FrameMetrics would only give
 * this app's own frames. Without the permission, nothing is read and the overlay falls back to the frame rate's period.
 * Each reading is a little work on SurfaceFlinger's main thread, so this runs only while a frame time is shown.
 * [poll] runs on one thread; [stats] may be read from any.
 */
class FrameTimeSource {
    private val times = FrameTimes()
    private val readers: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "hud-dump").apply { isDaemon = true } }
    private var app: String? = null
    private var layer: String? = null
    private var lookedAt = 0L
    private var lastFrameAt = 0L
    private var isRefused = false

    @Volatile private var latest: HudFrameStats? = null
    @Volatile private var latestAt = 0L

    /** Reads the newest frames of [app]'s picture; at [nowMillis] (uptime). */
    fun poll(app: String, nowMillis: Long) {
        if (isRefused) return
        if (app != this.app) restart(app)
        if (isLayerStale(nowMillis) && nowMillis - lookedAt >= LOOK_MILLIS) {
            layer = findLayer(app)
            lookedAt = nowMillis
            lastFrameAt = nowMillis
        }
        val name = layer ?: return
        if (times.add(presentTimesOf(name), nowMillis)) lastFrameAt = nowMillis
        latest = times.stats(nowMillis)
        latestAt = nowMillis
    }

    /** The last numbers, or null when they are older than a moment (no game, a paused game, no permission). */
    fun stats(nowMillis: Long): HudFrameStats? = latest?.takeIf { nowMillis - latestAt <= FrameTimes.STALE_MILLIS }

    fun release() {
        readers.shutdownNow()
    }

    private fun restart(app: String) {
        this.app = app
        times.clear()
        layer = null
        lookedAt = 0L
        latest = null
    }

    private fun isLayerStale(nowMillis: Long) = layer == null || nowMillis - lastFrameAt > FrameTimes.STALE_MILLIS

    // Of the app's layers, the one that presented the most frames lately: a game's picture, not its menu or an ad.
    private fun findLayer(app: String): String? {
        val names = LayerNames.parse(dump(LIST).orEmpty())
        return LayerNames.candidates(names, app).take(MAX_CANDIDATES)
            .map { it to presentTimesOf(it).size }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }?.first
    }

    private fun presentTimesOf(layer: String): List<Long> = dump(LATENCY, layer)?.let(LayerLatency::presentTimes).orEmpty()

    /**
     * SurfaceFlinger's dump with [args], as text. The dump call waits until SurfaceFlinger has written it all, so the
     * pipe is read on another thread at the same time (a long layer list would fill it), as dumpsys does.
     */
    private fun dump(vararg args: String): String? {
        val flinger = ServiceManager.getService(SURFACE_FLINGER) ?: return null
        val (source, sink) = ParcelFileDescriptor.createPipe()
        val text = try {
            val reading = readers.submit(Callable { ParcelFileDescriptor.AutoCloseInputStream(source).bufferedReader().use { it.readText() } })
            sink.use { flinger.dump(it.fileDescriptor, arrayOf(*args)) }
            reading.get(DUMP_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            Log.w(TAG, "hud: no frame times: ${e.message}")
            runCatching { sink.close() }
            runCatching { source.close() }
            null
        }
        return text?.also(::checkRefused)?.takeUnless { isRefused }
    }

    // SurfaceFlinger answers without the DUMP permission with one line instead of an error.
    private fun checkRefused(text: String) {
        if (!text.startsWith(DENIED)) return
        isRefused = true
        Log.w(TAG, "hud: SurfaceFlinger refused the frame times: ${text.trim()}")
    }

    private companion object {
        const val TAG = "PcGames"
        const val SURFACE_FLINGER = "SurfaceFlinger"
        const val LIST = "--list"
        const val LATENCY = "--latency"
        const val DENIED = "Permission Denial"
        const val LOOK_MILLIS = 3_000L
        const val MAX_CANDIDATES = 4
        const val DUMP_TIMEOUT_MILLIS = 2_000L
    }
}
