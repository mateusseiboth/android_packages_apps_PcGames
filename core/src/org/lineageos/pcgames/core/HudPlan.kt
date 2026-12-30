package org.lineageos.pcgames.core

/** Which side of the game's window the overlay sits against, left to right. */
enum class HudEdge { START, CENTER, END }

/** Where the overlay sits: a corner of the game's window, or the middle of its top edge. */
enum class HudPosition(val isTop: Boolean, val edge: HudEdge) {
    TOP_LEFT(true, HudEdge.START),
    TOP_CENTER(true, HudEdge.CENTER),
    TOP_RIGHT(true, HudEdge.END),
    BOTTOM_LEFT(false, HudEdge.START),
    BOTTOM_RIGHT(false, HudEdge.END),
    ;

    companion object {
        val DEFAULT = TOP_LEFT

        fun named(name: String?): HudPosition = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** How large the overlay is drawn, in percent of its normal size. The names are the ones kept before (small, medium, large text). */
enum class HudSize(val percent: Int) {
    SMALL(75),
    MEDIUM(100),
    LARGE(150),
    ;

    val scale get() = percent / PERCENT

    companion object {
        val DEFAULT = MEDIUM
        private const val PERCENT = 100f

        fun named(name: String?): HudSize = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** One measure of the overlay: a row of the block, a group of the line. */
enum class HudMetric { FPS, GPU, CPU, CORES, VRAM, RAM, BATTERY, FAN, NET, CLOCK }

/**
 * A value inside a measure that the person can show or hide: the frame time next to the frame rate, the clock speed
 * of the graphics card. The processor's power is not one: its counter (RAPL) is root only, and the app has no root helper.
 */
enum class HudField(val metric: HudMetric) {
    FPS_RATE(HudMetric.FPS),
    FRAME_TIME(HudMetric.FPS),
    LOW_1(HudMetric.FPS),
    GPU_LOAD(HudMetric.GPU),
    GPU_CLOCK(HudMetric.GPU),
    GPU_TEMP(HudMetric.GPU),
    GPU_POWER(HudMetric.GPU),
    CPU_LOAD(HudMetric.CPU),
    CPU_CLOCK(HudMetric.CPU),
    CPU_TEMP(HudMetric.CPU),
    VRAM_TOTAL(HudMetric.VRAM),
    VRAM_GTT(HudMetric.VRAM),
    RAM_TOTAL(HudMetric.RAM),
    BATTERY_DRAW(HudMetric.BATTERY),
    BATTERY_CHARGE(HudMetric.BATTERY),
    NET_DOWN(HudMetric.NET),
    NET_UP(HudMetric.NET),
}

/** How the measures are laid out: the frame rate alone, one horizontal line, or a block with one row per measure. */
enum class HudLayout(val pick: (HudLook) -> List<HudMetric>) {
    FPS({ listOf(HudMetric.FPS) }),
    // The per core bars need the block's width.
    LINE({ look -> look.rows - HudMetric.CORES }),
    BLOCK({ look -> look.rows }),
}

/**
 * The overlay's formats, each with its own look (HudPresets): the frame rate only, a compact line, the full block, and
 * the classic block of the tuning tools (no box, outlined text, a color per measure). [columns] orders the use, clock,
 * temperature and power of the processor and graphics card. FPS, COMPACT and FULL keep the names of the earlier
 * "what it shows" setting, so a saved choice carries over.
 */
enum class HudFormat(val layout: HudLayout, val isClassic: Boolean, val columns: List<Int>) {
    FPS(HudLayout.FPS, false, listOf(0, 1, 2, 3)),
    COMPACT(HudLayout.LINE, false, listOf(0, 1, 2, 3)),
    FULL(HudLayout.BLOCK, false, listOf(0, 1, 2, 3)),
    CLASSIC(HudLayout.BLOCK, true, listOf(0, 2, 1, 3)),
    ;

    companion object {
        val DEFAULT = FULL

        fun named(name: String?): HudFormat = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** The frame time graph under the block or at the end of the line: a line, one bar per frame, or none. */
enum class HudGraph {
    LINE,
    HISTOGRAM,
    NONE,
    ;

    companion object {
        fun named(name: String?, fallback: HudGraph): HudGraph = entries.firstOrNull { it.name == name } ?: fallback
    }
}

/** The classic palette's color per measure, as the tuning tools color each part. */
private object ClassicColors {
    val LABELS = mapOf(
        HudMetric.GPU to 0xFF8BE36B.toInt(),
        HudMetric.CPU to 0xFF5AB8FF.toInt(),
        HudMetric.CORES to 0xFF5AB8FF.toInt(),
        HudMetric.VRAM to 0xFFD59BFF.toInt(),
        HudMetric.RAM to 0xFFF59BD0.toInt(),
        HudMetric.FPS to 0xFFFFB347.toInt(),
        HudMetric.BATTERY to 0xFFFFD866.toInt(),
        HudMetric.FAN to 0xFF9CDCFE.toInt(),
        HudMetric.NET to 0xFF7FE0C4.toInt(),
        HudMetric.CLOCK to 0xFFE0E0E0.toInt(),
    )
}

/** The labels' and the graph's colors (ARGB). Classic gives each measure its own label color. */
enum class HudPalette(private val labelColor: Int, val graphColor: Int, val swatch: List<Int>) {
    TIDE(0xFF3DD6C6.toInt(), 0xFF3DD6C6.toInt(), listOf(0xFF3DD6C6.toInt(), 0xFF0B0D12.toInt())),
    EMBER(0xFFFF8A3D.toInt(), 0xFFFF8A3D.toInt(), listOf(0xFFFF8A3D.toInt(), 0xFF0B0D12.toInt())),
    CLASSIC(0xFFE0E0E0.toInt(), 0xFF8BE36B.toInt(), listOf(0xFF8BE36B.toInt(), 0xFFFFB347.toInt())),
    MONO(0xFFA9B1BD.toInt(), 0xFFF2F4F8.toInt(), listOf(0xFFF2F4F8.toInt(), 0xFF4A5160.toInt())),
    ;

    fun labelColorOf(metric: HudMetric): Int = ClassicColors.LABELS[metric]?.takeIf { this == CLASSIC } ?: labelColor

    companion object {
        fun named(name: String?, fallback: HudPalette): HudPalette = entries.firstOrNull { it.name == name } ?: fallback
    }
}

/** The temperature's unit: the number from degrees Celsius, and its symbol. */
enum class HudUnits(val symbol: String, val fromCelsius: (Double) -> Double) {
    CELSIUS("°C", { it }),
    FAHRENHEIT("°F", { it * 9.0 / 5.0 + 32.0 }),
    ;

    companion object {
        val DEFAULT = CELSIUS

        fun named(name: String?): HudUnits = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** How often the overlay reads and draws its numbers. */
enum class HudInterval(val millis: Long) {
    MS_250(250L),
    MS_500(500L),
    S_1(1_000L),
    S_2(2_000L),
    ;

    companion object {
        val DEFAULT = MS_500

        fun named(name: String?): HudInterval = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * Which graphics card the overlay shows: the one that draws the games (AUTO), every card, or one card by its DRM
 * folder's name (card1). A card that is gone falls back to AUTO.
 */
data class HudGpuChoice(val card: String) {
    val isAll get() = card == ALL_NAME

    companion object {
        const val AUTO_NAME = "auto"
        const val ALL_NAME = "all"
        val AUTO = HudGpuChoice(AUTO_NAME)
        val ALL = HudGpuChoice(ALL_NAME)

        fun named(name: String?) = HudGpuChoice(name ?: AUTO_NAME)
    }
}

/**
 * What a format sets and the person can change after: every measure in its order, the ones shown, the values shown
 * inside them, the frame time graph, the load graphs next to the processor and graphics card, the colors, the
 * background's opacity (0 is no box, the text gets an outline) and the frame rate in green, yellow or red.
 */
data class HudLook(
    val order: List<HudMetric>,
    val shown: Set<HudMetric>,
    val fields: Set<HudField>,
    val graph: HudGraph,
    val hasLoadGraphs: Boolean,
    val palette: HudPalette,
    val opacityPercent: Int,
    val isFpsColored: Boolean,
) {
    /** The shown measures, in order. */
    val rows get() = order.filter { it in shown }

    /** [metric] moved one place up ([step] -1) or down (+1); the ends stay. */
    fun moved(metric: HudMetric, step: Int): HudLook {
        val from = order.indexOf(metric)
        val target = from + step
        if (from < 0 || target !in order.indices) return this
        val reordered = order.toMutableList().apply { add(target, removeAt(from)) }
        return copy(order = reordered)
    }

    fun withMetric(metric: HudMetric, isShown: Boolean) = copy(shown = toggled(shown, metric, isShown))

    fun withField(field: HudField, isShown: Boolean) = copy(fields = toggled(fields, field, isShown))

    private fun <T> toggled(values: Set<T>, value: T, isOn: Boolean): Set<T> = if (isOn) values + value else values - value
}

/** Each format's own look, as the mockup the owner chose has them. Measures a format leaves out keep every value on. */
object HudPresets {
    private val LOOKS: Map<HudFormat, HudLook> = mapOf(
        HudFormat.FPS to preset(
            mapOf(HudMetric.FPS to listOf(HudField.FPS_RATE)),
            HudGraph.NONE, hasLoadGraphs = false, HudPalette.TIDE, opacityPercent = 60,
        ),
        HudFormat.COMPACT to preset(
            mapOf(
                HudMetric.GPU to listOf(HudField.GPU_LOAD, HudField.GPU_TEMP),
                HudMetric.CPU to listOf(HudField.CPU_LOAD, HudField.CPU_TEMP),
                HudMetric.VRAM to emptyList(),
                HudMetric.RAM to emptyList(),
                HudMetric.FPS to listOf(HudField.FPS_RATE, HudField.FRAME_TIME),
            ),
            HudGraph.LINE, hasLoadGraphs = false, HudPalette.TIDE, opacityPercent = 60,
        ),
        HudFormat.FULL to preset(
            mapOf(
                HudMetric.GPU to listOf(HudField.GPU_LOAD, HudField.GPU_CLOCK, HudField.GPU_TEMP, HudField.GPU_POWER),
                HudMetric.CPU to listOf(HudField.CPU_LOAD, HudField.CPU_CLOCK, HudField.CPU_TEMP),
                HudMetric.CORES to emptyList(),
                HudMetric.VRAM to listOf(HudField.VRAM_TOTAL),
                HudMetric.RAM to listOf(HudField.RAM_TOTAL),
                HudMetric.FAN to emptyList(),
                HudMetric.FPS to listOf(HudField.FPS_RATE, HudField.FRAME_TIME, HudField.LOW_1),
            ),
            HudGraph.LINE, hasLoadGraphs = true, HudPalette.TIDE, opacityPercent = 70,
        ),
        HudFormat.CLASSIC to preset(
            mapOf(
                HudMetric.GPU to listOf(HudField.GPU_LOAD, HudField.GPU_TEMP, HudField.GPU_CLOCK, HudField.GPU_POWER),
                HudMetric.CPU to listOf(HudField.CPU_LOAD, HudField.CPU_TEMP, HudField.CPU_CLOCK),
                HudMetric.RAM to emptyList(),
                HudMetric.VRAM to emptyList(),
                HudMetric.FPS to listOf(HudField.FPS_RATE, HudField.FRAME_TIME),
            ),
            HudGraph.LINE, hasLoadGraphs = false, HudPalette.CLASSIC, opacityPercent = 0,
        ),
    )

    fun lookOf(format: HudFormat): HudLook = LOOKS.getValue(format)

    private fun preset(
        rows: Map<HudMetric, List<HudField>>,
        graph: HudGraph,
        hasLoadGraphs: Boolean,
        palette: HudPalette,
        opacityPercent: Int,
    ): HudLook {
        val others = HudMetric.entries.filter { it !in rows }
        val fields = rows.values.flatten() + HudField.entries.filter { it.metric !in rows }
        return HudLook(rows.keys.toList() + others, rows.keys.toSet(), fields.toSet(), graph, hasLoadGraphs, palette, opacityPercent, isFpsColored = false)
    }
}

/**
 * Over which windows the overlay shows: the games the hub lists (Android games), or every app, which also covers the
 * windows of Linux games (they all belong to the compositor's app, so they cannot be told apart from other Linux apps).
 */
enum class HudScope {
    GAMES,
    EVERY_APP,
    ;

    companion object {
        val DEFAULT = GAMES

        fun named(name: String?): HudScope = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** The overlay's settings as one value, for the service and the preview to draw with. */
data class HudSettings(
    val position: HudPosition = HudPosition.DEFAULT,
    val size: HudSize = HudSize.DEFAULT,
    val format: HudFormat = HudFormat.DEFAULT,
    val scope: HudScope = HudScope.DEFAULT,
    val look: HudLook = HudPresets.lookOf(format),
    val units: HudUnits = HudUnits.DEFAULT,
    val interval: HudInterval = HudInterval.DEFAULT,
    val gpu: HudGpuChoice = HudGpuChoice.AUTO,
) {
    /** The person changed the format's look: the page marks it as custom. */
    val isCustom get() = look != HudPresets.lookOf(format)

    /** The frame times are read only when something shows them: each reading costs SurfaceFlinger a little work. */
    val needsFrameTimes get() = isGraphShown || isFpsShown && (HudField.FRAME_TIME in look.fields || HudField.LOW_1 in look.fields)

    private val isGraphShown get() = format.layout != HudLayout.FPS && look.graph != HudGraph.NONE

    private val isFpsShown get() = HudMetric.FPS in format.layout.pick(look)
}

/** The frame rate's color when the person turns it on: green from 60, yellow from 30, red below. */
object HudFpsColor {
    private val STEPS = listOf(60f to 0xFF6EE7A0.toInt(), 30f to 0xFFFFD166.toInt())
    private const val SLOW = 0xFFFF6B6B.toInt()

    fun of(fps: Float): Int = STEPS.firstOrNull { fps >= it.first }?.second ?: SLOW
}

/** What the overlay does with the frame rate the system reports. */
object HudFps {
    /**
     * The system reports the rate only while the game draws: with no report for this long the game shows a still
     * picture (paused, a loading screen), and the overlay shows 0 instead of the last rate.
     */
    const val STALE_MILLIS = 2_000L

    fun shown(lastFps: Float?, lastReportMillis: Long, nowMillis: Long): Float? {
        val fps = lastFps ?: return null
        return fps.takeIf { nowMillis - lastReportMillis <= STALE_MILLIS } ?: 0f
    }
}

/** The battery's draw from the health service's numbers, only while it runs on the battery. */
object BatteryPower {
    private const val MICRO = 1_000_000.0
    private const val MILLI = 1_000.0

    /** Watts from the current (microamperes; the sign differs between drivers) and the voltage (millivolts). */
    fun watts(currentMicroAmps: Long?, voltageMilliVolts: Int?, isDischarging: Boolean): Double? {
        if (!isDischarging) return null
        val current = currentMicroAmps?.takeIf { it != 0L && it != Int.MIN_VALUE.toLong() && it != Long.MIN_VALUE } ?: return null
        val voltage = voltageMilliVolts?.takeIf { it > 0 } ?: return null
        return Math.abs(current) / MICRO * (voltage / MILLI)
    }
}

/** A rectangle in display pixels: the game's window, or the whole display. */
data class HudBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * Where the overlay goes: in the chosen corner of the game's window, [margin] pixels in, or centered on its top edge,
 * so a windowed game on the desktop has it on its own window and a full-screen game on the screen. The overlay window
 * is placed by gravity, so its own size is not needed: x is the distance from the left or right edge (from the
 * display's middle when centered) and y from the top or bottom edge.
 */
object HudPlacement {
    private val HORIZONTAL: Map<HudEdge, (HudBounds, Int, Int) -> Int> = mapOf(
        HudEdge.START to { window, _, margin -> (window.left + margin).coerceAtLeast(0) },
        HudEdge.CENTER to { window, width, _ -> (window.left + window.right) / 2 - width / 2 },
        HudEdge.END to { window, width, margin -> (width - window.right + margin).coerceAtLeast(0) },
    )

    fun offsets(position: HudPosition, window: HudBounds, displayWidth: Int, displayHeight: Int, margin: Int): Pair<Int, Int> {
        val x = HORIZONTAL.getValue(position.edge)(window, displayWidth, margin)
        val y = if (position.isTop) window.top + margin else displayHeight - window.bottom + margin
        return x to y.coerceAtLeast(0)
    }
}
