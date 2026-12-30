package org.lineageos.pcgames.core

import java.util.Locale

/**
 * One graphics card's numbers. Null is what its driver does not give (no load on nouveau, no clock file, no video
 * memory files on Intel): the overlay leaves it out. [card] is the DRM folder's name (card1).
 */
data class HudGpuReading(
    val card: String,
    val name: String,
    val driver: String = "",
    val percent: Double? = null,
    val celsius: Double? = null,
    val watts: Double? = null,
    val mhz: Double? = null,
    val vramUsedMb: Long? = null,
    val vramTotalMb: Long? = null,
    val gttUsedMb: Long? = null,
    val loadHistory: List<Double> = emptyList(),
)

/**
 * One reading of the overlay. Null is a measure this PC does not give (no battery on a desktop, no fan file) or that
 * needs a second reading first; the overlay leaves it out. [gpus] are the cards to show, already picked.
 */
data class HudReading(
    val fps: Float? = null,
    val frames: HudFrameStats? = null,
    val cpuPercent: Double? = null,
    val cpuCelsius: Double? = null,
    val cpuMhz: Double? = null,
    val cpuHistory: List<Double> = emptyList(),
    val corePercents: List<Double> = emptyList(),
    val gpus: List<HudGpuReading> = emptyList(),
    val ramUsedMb: Long? = null,
    val ramTotalMb: Long? = null,
    val batteryWatts: Double? = null,
    val batteryPercent: Int? = null,
    val fanRpm: Int? = null,
    val netDownBytesPerSecond: Double? = null,
    val netUpBytesPerSecond: Double? = null,
    val clock: String? = null,
)

/** How a piece of a value is drawn: the number in bold, its unit smaller, a small prefix ("1%"), the frame rate (it may be colored). */
enum class HudPieceKind { NUMBER, UNIT, PREFIX, FPS }

data class HudPiece(val text: String, val kind: HudPieceKind)

/**
 * One row of the overlay: a measure ([number] tells the cards apart when several show, 0 otherwise), its values in
 * fixed columns (an empty cell keeps the columns lined up), and the load graph or the per core bars it may have.
 */
data class HudRow(
    val metric: HudMetric,
    val number: Int = 0,
    val cells: List<List<HudPiece>> = emptyList(),
    val loadHistory: List<Double> = emptyList(),
    val bars: List<Double> = emptyList(),
) {
    val hasContent get() = cells.any { it.isNotEmpty() } || bars.isNotEmpty()
}

/** The frame time graph's frames (newest last) and the caption's numbers, in milliseconds. */
data class HudGraphData(val kind: HudGraph, val millis: List<Double>, val minMillis: Double, val averageMillis: Double, val maxMillis: Double)

/** Everything one drawing of the overlay needs, without the labels' text (the app's strings). */
data class HudFrame(val format: HudFormat, val look: HudLook, val rows: List<HudRow>, val graph: HudGraphData?, val fps: Float?)

/** Turns a reading and the settings into the overlay's rows: which measures, which values, in which columns, in which units. */
object HudFrames {
    private const val MB_PER_GB = 1024.0
    private const val BYTES_PER_KB = 1024.0
    private const val BYTES_PER_MB = 1024.0 * 1024.0
    private const val MILLIS_PER_SECOND = 1000.0

    private val ROWS: Map<HudMetric, (HudReading, HudSettings) -> List<HudRow>> = mapOf(
        HudMetric.FPS to { r, s -> listOf(HudRow(HudMetric.FPS, cells = fpsCells(r, s.look.fields))) },
        HudMetric.GPU to { r, s ->
            r.gpus.mapIndexed { index, gpu ->
                HudRow(HudMetric.GPU, numberOf(index, r.gpus.size), gpuCells(gpu, s), loadGraphOf(gpu.loadHistory, s.look))
            }
        },
        HudMetric.CPU to { r, s -> listOf(HudRow(HudMetric.CPU, cells = cpuCells(r, s), loadHistory = loadGraphOf(r.cpuHistory, s.look))) },
        HudMetric.CORES to { r, _ -> listOf(HudRow(HudMetric.CORES, bars = r.corePercents)) },
        HudMetric.VRAM to { r, s ->
            r.gpus.mapIndexedNotNull { index, gpu ->
                gpu.vramTotalMb?.let { HudRow(HudMetric.VRAM, numberOf(index, r.gpus.size), vramCells(gpu, s.look.fields)) }
            }
        },
        HudMetric.RAM to { r, s ->
            val total = r.ramTotalMb?.takeIf { HudField.RAM_TOTAL in s.look.fields }
            listOf(HudRow(HudMetric.RAM, cells = listOf(memoryCell(r.ramUsedMb, total))))
        },
        HudMetric.BATTERY to { r, s ->
            val fields = s.look.fields
            val draw = valueCell(HudField.BATTERY_DRAW in fields, r.batteryWatts, "%.1f", "W")
            val charge = valueCell(HudField.BATTERY_CHARGE in fields, r.batteryPercent?.toDouble(), "%.0f", "%")
            listOf(HudRow(HudMetric.BATTERY, cells = listOf(draw, charge)))
        },
        HudMetric.FAN to { r, _ -> listOf(HudRow(HudMetric.FAN, cells = listOf(valueCell(true, r.fanRpm?.toDouble(), "%.0f", "RPM")))) },
        HudMetric.NET to { r, s ->
            val fields = s.look.fields
            val down = rateCell(HudField.NET_DOWN in fields, "↓", r.netDownBytesPerSecond)
            val up = rateCell(HudField.NET_UP in fields, "↑", r.netUpBytesPerSecond)
            listOf(HudRow(HudMetric.NET, cells = listOf(down, up)))
        },
        HudMetric.CLOCK to { r, _ ->
            listOf(HudRow(HudMetric.CLOCK, cells = listOf(r.clock?.let { listOf(HudPiece(it, HudPieceKind.NUMBER)) }.orEmpty())))
        },
    )

    fun build(reading: HudReading, settings: HudSettings): HudFrame {
        val layout = settings.format.layout
        val rows = layout.pick(settings.look).flatMap { ROWS.getValue(it)(reading, settings) }.filter { it.hasContent }
        val graph = settings.look.graph.takeIf { it != HudGraph.NONE && layout != HudLayout.FPS }
            ?.let { kind -> reading.frames?.let { HudGraphData(kind, it.recentMillis, it.minMillis, it.averageMillis, it.maxMillis) } }
        return HudFrame(settings.format, settings.look, rows, graph, reading.fps)
    }

    // The frame rate, the frame time (the average of the last frames, else the rate's own period) and the 1% low.
    private fun fpsCells(r: HudReading, fields: Set<HudField>): List<List<HudPiece>> {
        val rate = r.fps?.takeIf { HudField.FPS_RATE in fields }
            ?.let { listOf(HudPiece(format("%.0f", it), HudPieceKind.FPS), unit("FPS")) }.orEmpty()
        val millis = r.frames?.averageMillis ?: r.fps?.takeIf { it > 0f }?.let { MILLIS_PER_SECOND / it }
        val low = r.frames?.lowFps?.takeIf { HudField.LOW_1 in fields }
            ?.let { listOf(HudPiece("1%", HudPieceKind.PREFIX), number(format("%.0f", it))) }.orEmpty()
        return listOf(rate, valueCell(HudField.FRAME_TIME in fields, millis, "%.1f", "ms"), low)
    }

    private fun gpuCells(gpu: HudGpuReading, s: HudSettings): List<List<HudPiece>> {
        val fields = s.look.fields
        val cells = listOf(
            valueCell(HudField.GPU_LOAD in fields, gpu.percent, "%.0f", "%"),
            valueCell(HudField.GPU_CLOCK in fields, gpu.mhz, "%.0f", "MHz"),
            temperatureCell(HudField.GPU_TEMP in fields, gpu.celsius, s.units),
            valueCell(HudField.GPU_POWER in fields, gpu.watts, "%.0f", "W"),
        )
        return s.format.columns.map { cells[it] }
    }

    // No power column: the processor's counter (RAPL) is root only.
    private fun cpuCells(r: HudReading, s: HudSettings): List<List<HudPiece>> {
        val fields = s.look.fields
        val cells = listOf(
            valueCell(HudField.CPU_LOAD in fields, r.cpuPercent, "%.0f", "%"),
            valueCell(HudField.CPU_CLOCK in fields, r.cpuMhz, "%.0f", "MHz"),
            temperatureCell(HudField.CPU_TEMP in fields, r.cpuCelsius, s.units),
            emptyList(),
        )
        return s.format.columns.map { cells[it] }
    }

    private fun vramCells(gpu: HudGpuReading, fields: Set<HudField>): List<List<HudPiece>> {
        val total = gpu.vramTotalMb?.takeIf { HudField.VRAM_TOTAL in fields }
        val gtt = gpu.gttUsedMb?.takeIf { HudField.VRAM_GTT in fields }
            ?.let { listOf(HudPiece("GTT", HudPieceKind.PREFIX), number(format("%.1f", it / MB_PER_GB)), unit("GB")) }.orEmpty()
        return listOf(memoryCell(gpu.vramUsedMb, total), gtt)
    }

    private fun loadGraphOf(history: List<Double>, look: HudLook) = history.takeIf { look.hasLoadGraphs }.orEmpty()

    private fun numberOf(index: Int, count: Int) = (index + 1).takeIf { count > 1 } ?: 0

    /** A number and its unit, or an empty cell when the value is hidden or the PC does not give it. */
    private fun valueCell(isOn: Boolean, value: Double?, pattern: String, unitText: String): List<HudPiece> {
        val shown = value?.takeIf { isOn } ?: return emptyList()
        return listOf(number(format(pattern, shown)), unit(unitText))
    }

    private fun temperatureCell(isOn: Boolean, celsius: Double?, units: HudUnits): List<HudPiece> =
        valueCell(isOn, celsius?.let(units.fromCelsius), "%.0f", units.symbol)

    // "5.3/15.6 GB", or "5.3 GB" without the total.
    private fun memoryCell(usedMb: Long?, totalMb: Long?): List<HudPiece> {
        val used = usedMb ?: return emptyList()
        val totalText = totalMb?.let { format("/%.1f GB", it / MB_PER_GB) } ?: "GB"
        return listOf(number(format("%.1f", used / MB_PER_GB)), unit(totalText))
    }

    // Under a megabyte per second in KB/s, else in MB/s.
    private fun rateCell(isOn: Boolean, arrow: String, bytesPerSecond: Double?): List<HudPiece> {
        val rate = bytesPerSecond?.takeIf { isOn } ?: return emptyList()
        val value = rate.takeIf { it >= BYTES_PER_MB }?.let { format("%.1f", it / BYTES_PER_MB) to "MB/s" }
            ?: (format("%.0f", rate / BYTES_PER_KB) to "KB/s")
        return listOf(HudPiece(arrow, HudPieceKind.PREFIX), number(value.first), unit(value.second))
    }

    private fun number(text: String) = HudPiece(text, HudPieceKind.NUMBER)

    private fun unit(text: String) = HudPiece(text, HudPieceKind.UNIT)

    private fun format(pattern: String, value: Number) = String.format(Locale.ROOT, pattern, value)
}
