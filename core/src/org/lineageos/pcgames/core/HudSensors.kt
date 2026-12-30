package org.lineageos.pcgames.core

import org.lineageos.pctaskmanager.core.CpuSpeeds
import org.lineageos.pctaskmanager.core.CpuTimes
import org.lineageos.pctaskmanager.core.CpuUsage
import org.lineageos.pctaskmanager.core.GpuReader
import org.lineageos.pctaskmanager.core.GpuReading
import org.lineageos.pctaskmanager.core.NetDev
import org.lineageos.pctaskmanager.core.ProcSource
import org.lineageos.pctaskmanager.core.Trail

/**
 * The processor's temperature: the package sensor of the CPU's hwmon driver, by driver name (a table of real drivers,
 * with the label each one gives its package sensor), else the x86_pkg_temp thermal zone. The file found is kept: the
 * hwmon numbers do not change while the PC runs.
 */
class CpuTemperatureReader(private val source: ProcSource) {
    private val packageLabels = mapOf(
        "coretemp" to listOf("Package id 0"),
        "k10temp" to listOf("Tdie", "Tctl"),
        "zenpower" to listOf("Tdie", "Tctl"),
    )
    private var input: String? = null

    fun read(): Double? {
        val path = input ?: findInput()?.also { input = it } ?: return null
        return source.read(path)?.trim()?.toDoubleOrNull()?.div(MILLIDEGREES)
    }

    private fun findInput(): String? = findHwmonInput() ?: findThermalZone()

    private fun findHwmonInput(): String? = (0 until MAX_HWMONS).firstNotNullOfOrNull { index ->
        val dir = "/sys/class/hwmon/hwmon$index"
        packageLabels[source.read("$dir/name")?.trim()]?.let { labels -> inputFor(dir, labels) }
    }

    // coretemp numbers its inputs by core, with the package first on most PCs but not all: the label decides.
    private fun inputFor(dir: String, labels: List<String>): String {
        val byLabel = (1..MAX_INPUTS).mapNotNull { n -> source.read("$dir/temp${n}_label")?.trim()?.let { it to "$dir/temp${n}_input" } }.toMap()
        return labels.firstNotNullOfOrNull { byLabel[it] } ?: "$dir/temp1_input"
    }

    private fun findThermalZone(): String? = (0 until MAX_ZONES).firstNotNullOfOrNull { index ->
        "/sys/class/thermal/thermal_zone$index".takeIf { source.read("$it/type")?.trim() == PACKAGE_ZONE }?.let { "$it/temp" }
    }

    private companion object {
        const val MAX_HWMONS = 32
        const val MAX_INPUTS = 16
        const val MAX_ZONES = 32
        const val MILLIDEGREES = 1000.0
        const val PACKAGE_ZONE = "x86_pkg_temp"
    }
}

/**
 * The load of each logical processor, from the cpuN lines of /proc/stat, between two readings (Task Manager's CpuTimes
 * and CpuUsage, one line at a time). Empty on the first reading and when a processor goes offline or comes back.
 */
class CoreLoads {
    private var before: List<CpuTimes> = emptyList()

    /** How many processors the last reading had. */
    val count get() = before.size

    fun read(stat: String): List<Double> {
        val now = stat.lineSequence().filter { CORE_LINE.containsMatchIn(it) }
            .mapNotNull { CpuTimes.parse(it.replaceFirst(CORE_LINE, "cpu ")) }.toList()
        val loads = before.takeIf { it.size == now.size }?.zip(now) { old, new -> CpuUsage.between(old, new).totalPercent }.orEmpty()
        before = now
        return loads
    }

    private companion object {
        val CORE_LINE = Regex("^cpu\\d+\\s+")
    }
}

/**
 * The fastest processor's clock, in MHz: cpufreq's scaling_cur_freq of each one (kHz), else the "cpu MHz" lines of
 * /proc/cpuinfo (Task Manager's CpuSpeeds) where cpufreq is missing, as in a virtual machine. The fastest, not the
 * average: a game waits on its busiest thread.
 */
class CpuClockReader(private val source: ProcSource) {
    fun read(processors: Int): Double? {
        val khz = (0 until processors).mapNotNull { source.read("/sys/devices/system/cpu/cpu$it/cpufreq/scaling_cur_freq")?.trim()?.toDoubleOrNull() }
        return khz.maxOrNull()?.div(KHZ_PER_MHZ) ?: source.read(CPUINFO)?.let(CpuSpeeds::parse)?.maxOrNull()
    }

    private companion object {
        const val KHZ_PER_MHZ = 1000.0
        const val CPUINFO = "/proc/cpuinfo"
    }
}

/** How a GPU driver tells its current clock, in MHz, from the card's folder (/sys/class/drm/cardN). */
private fun interface ClockStrategy {
    fun read(source: ProcSource, card: String): Double?
}

/** amdgpu lists its clock levels in pp_dpm_sclk and marks the current one: "1: 2310Mhz *". */
private object AmdClock : ClockStrategy {
    private val MHZ = Regex("(\\d+)\\s*[Mm][Hh]z")

    override fun read(source: ProcSource, card: String): Double? = source.read("$card/device/pp_dpm_sclk")?.lineSequence()
        ?.firstOrNull { it.trim().endsWith("*") }
        ?.let { MHZ.find(it)?.groupValues?.get(1)?.toDoubleOrNull() }
}

/** i915 and xe give the actual clock in MHz in one file. */
private class FileClock(private val files: List<String>) : ClockStrategy {
    override fun read(source: ProcSource, card: String): Double? =
        files.firstNotNullOfOrNull { source.read("$card/$it")?.trim()?.toDoubleOrNull() }
}

/** The graphics card's clock, by driver. nouveau gives none. */
class GpuClockReader(private val source: ProcSource) {
    private val byDriver: Map<String, ClockStrategy> = mapOf(
        "amdgpu" to AmdClock,
        "i915" to FileClock(listOf("gt_act_freq_mhz", "gt/gt0/rps_act_freq_mhz")),
        "xe" to FileClock(listOf("device/tile0/gt0/freq0/act_freq")),
    )

    fun read(card: String, driver: String): Double? = byDriver[driver]?.read(source, card)
}

/** How a GPU's hwmon folder tells its power: watts now, or an energy counter read twice. */
private fun interface PowerStrategy {
    fun read(source: ProcSource, file: String, nowMillis: Long): Double?
}

/** amdgpu and nouveau report the power itself, in microwatts. */
private object DirectPower : PowerStrategy {
    override fun read(source: ProcSource, file: String, nowMillis: Long): Double? =
        source.read(file)?.trim()?.toDoubleOrNull()?.div(MICRO)?.takeIf { it > 0.0 }
}

/** i915 and xe on a discrete card count the energy used, in microjoules: the power is its growth over the time between readings. */
private class EnergyPower : PowerStrategy {
    private var before: Pair<Double, Long>? = null

    override fun read(source: ProcSource, file: String, nowMillis: Long): Double? {
        val energy = source.read(file)?.trim()?.toDoubleOrNull() ?: return null
        val old = before
        before = energy to nowMillis
        old ?: return null
        val seconds = (nowMillis - old.second) / MILLIS_PER_SECOND
        if (seconds <= 0.0 || energy < old.first) return null
        return (energy - old.first) / MICRO / seconds
    }
}

private const val MICRO = 1_000_000.0
private const val MILLIS_PER_SECOND = 1000.0

/**
 * Each graphics card's power draw, from the first file of [strategies] in its hwmon folder. Looked for once per card:
 * a card without such a file is not searched every reading. On an AMD APU the number is the whole chip's.
 */
class GpuPowerReader(private val source: ProcSource) {
    private val strategies: List<Pair<String, () -> PowerStrategy>> = listOf(
        "power1_average" to { DirectPower },
        "power1_input" to { DirectPower },
        "energy1_input" to { EnergyPower() },
    )
    private val found = HashMap<String, Pair<String, PowerStrategy>?>()

    /** The power of the card in [card] (/sys/class/drm/cardN), in watts. */
    fun read(card: String, nowMillis: Long): Double? {
        if (card !in found) found[card] = findFile(card)
        val (file, strategy) = found[card] ?: return null
        return strategy.read(source, file, nowMillis)
    }

    private fun findFile(card: String): Pair<String, PowerStrategy>? = (0 until MAX_HWMONS).firstNotNullOfOrNull { hwmon ->
        val dir = "$card/device/hwmon/hwmon$hwmon"
        strategies.firstOrNull { (file, _) -> source.read("$dir/$file") != null }?.let { (file, make) -> "$dir/$file" to make() }
    }

    private companion object {
        const val MAX_HWMONS = 32
    }
}

/**
 * The fastest fan, in RPM: every hwmon fanN_input (the CPU's and the case's on a desktop board, the laptop firmware
 * drivers such as thinkpad, asus and dell, a graphics card's own). The files are looked for once; many laptops have
 * none, and the overlay leaves the fan out.
 */
class FanReader(private val source: ProcSource) {
    private var inputs: List<String>? = null

    fun read(): Int? {
        val files = inputs ?: findInputs().also { inputs = it }
        return files.mapNotNull { source.read(it)?.trim()?.toIntOrNull() }.maxOrNull()
    }

    private fun findInputs(): List<String> = (0 until MAX_HWMONS).flatMap { hwmon ->
        (1..MAX_FANS).map { "/sys/class/hwmon/hwmon$hwmon/fan${it}_input" }
    }.filter { source.read(it) != null }

    private companion object {
        const val MAX_HWMONS = 32
        const val MAX_FANS = 8
    }
}

/** The network's download and upload, in bytes per second, over every interface Task Manager counts (NetDev). */
class NetRates {
    private var before: Triple<Long, Long, Long>? = null

    fun read(netdev: String?, nowMillis: Long): Pair<Double, Double>? {
        val counters = NetDev.parse(netdev ?: return null)
        val now = Triple(counters.sumOf { it.rxBytes }, counters.sumOf { it.txBytes }, nowMillis)
        val old = before
        before = now
        old ?: return null
        val seconds = (now.third - old.third) / MILLIS_PER_SECOND
        if (seconds <= 0.0) return null
        return (now.first - old.first).coerceAtLeast(0L) / seconds to (now.second - old.second).coerceAtLeast(0L) / seconds
    }
}

/**
 * Which cards the overlay shows: every one, the one the person chose, else the one that draws the games (the render
 * node's card, [renderCard]), else the discrete one: NVIDIA, else the card with the most video memory (a Radeon over
 * the Ryzen's own, #722), else the last card.
 */
object HudGpuPicker {
    private val NVIDIA_DRIVERS = setOf("nouveau", "nvidia")

    fun pick(gpus: List<HudGpuReading>, choice: HudGpuChoice, renderCard: String?): List<HudGpuReading> {
        if (choice.isAll) return gpus
        val chosen = gpus.firstOrNull { it.card == choice.card } ?: gpus.firstOrNull { it.card == renderCard } ?: discreteOf(gpus)
        return listOfNotNull(chosen)
    }

    private fun discreteOf(gpus: List<HudGpuReading>): HudGpuReading? = gpus.firstOrNull { it.driver in NVIDIA_DRIVERS }
        ?: gpus.filter { (it.vramTotalMb ?: 0L) > 0L }.sortedBy { it.vramTotalMb ?: 0L }.lastOrNull()
        ?: gpus.lastOrNull()
}

/**
 * The machine's side of an overlay reading: processor load, per processor loads, clock and temperature; every graphics
 * card's load, clock, temperature, power and memory; the fastest fan and the network. The frame rate, the memory,
 * the battery and the clock come from Android services and are added by the app, which also picks the cards to show.
 * Keep one sampler for the whole time the overlay shows: the loads, the network and the energy counter need the
 * earlier reading.
 */
class HudSampler(private val source: ProcSource) {
    private val gpuReader = GpuReader(source)
    private val cpuTemperature = CpuTemperatureReader(source)
    private val cpuClock = CpuClockReader(source)
    private val gpuPower = GpuPowerReader(source)
    private val gpuClock = GpuClockReader(source)
    private val fan = FanReader(source)
    private val cores = CoreLoads()
    private val net = NetRates()
    private val cpuTrail = Trail(LOAD_HISTORY)
    private val gpuTrails = HashMap<String, Trail>()
    private val gpuNames = HashMap<String, String>()
    private var cpuBefore: CpuTimes? = null

    fun read(nowMillis: Long): HudReading {
        val stat = source.read(PROC_STAT)
        val cpuNow = stat?.let(CpuTimes::parse)
        val cpuPercent = cpuBefore?.let { old -> cpuNow?.let { CpuUsage.between(old, it).totalPercent } }
        cpuBefore = cpuNow
        val corePercents = stat?.let(cores::read).orEmpty()
        val rates = net.read(source.read(NET_DEV), nowMillis)
        return HudReading(
            cpuPercent = cpuPercent,
            cpuCelsius = cpuTemperature.read(),
            cpuMhz = cpuClock.read(cores.count),
            cpuHistory = cpuPercent?.let(cpuTrail::add).orEmpty(),
            corePercents = corePercents,
            gpus = gpuReader.read(nowMillis).map { gpuOf(it, nowMillis) },
            fanRpm = fan.read(),
            netDownBytesPerSecond = rates?.first,
            netUpBytesPerSecond = rates?.second,
        )
    }

    private fun gpuOf(card: GpuReading, nowMillis: Long): HudGpuReading {
        val dir = "$DRM/${card.card}"
        return HudGpuReading(
            card = card.card,
            name = gpuNames.getOrPut(card.card) { nameOf(dir, card) },
            driver = card.driver,
            percent = card.busyPercent,
            celsius = card.temperatureCelsius,
            watts = gpuPower.read(dir, nowMillis),
            mhz = gpuClock.read(dir, card.driver),
            vramUsedMb = (card.vramUsedKb / KB_PER_MB).takeIf { card.vramTotalKb > 0L },
            vramTotalMb = (card.vramTotalKb / KB_PER_MB).takeIf { card.vramTotalKb > 0L },
            gttUsedMb = (card.gttUsedKb / KB_PER_MB).takeIf { card.gttTotalKb > 0L },
            loadHistory = card.busyPercent?.let { gpuTrails.getOrPut(card.card) { Trail(LOAD_HISTORY) }.add(it) }.orEmpty(),
        )
    }

    // amdgpu gives the product's name on many discrete cards (from the board's FRU); else "AMD GPU" and the like.
    private fun nameOf(dir: String, card: GpuReading): String =
        source.read("$dir/device/product_name")?.trim()?.takeIf { it.isNotEmpty() } ?: card.name

    private companion object {
        const val PROC_STAT = "/proc/stat"
        const val NET_DEV = "/proc/net/dev"
        const val DRM = "/sys/class/drm"
        const val KB_PER_MB = 1024L
        const val LOAD_HISTORY = 40
    }
}
