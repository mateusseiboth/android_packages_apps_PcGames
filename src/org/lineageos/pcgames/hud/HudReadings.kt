package org.lineageos.pcgames.hud

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemProperties
import android.text.format.DateFormat
import java.io.File
import java.io.IOException
import java.util.Date
import org.lineageos.pcgames.core.BatteryPower
import org.lineageos.pcgames.core.HudFrameStats
import org.lineageos.pcgames.core.HudGpuChoice
import org.lineageos.pcgames.core.HudGpuPicker
import org.lineageos.pcgames.core.HudReading
import org.lineageos.pcgames.core.HudSampler
import org.lineageos.pctaskmanager.core.ProcSource

/**
 * One overlay reading: the machine's numbers from the core sampler; the memory, the battery and the time from Android;
 * and the cards to show (HudGpuPicker, with the render node's card as the one that draws the games). Shared by the
 * overlay's service and the settings page's preview; keep one for as long as either shows, the loads need the earlier
 * reading.
 */
class HudReadings(private val context: Context) {
    private val sampler = HudSampler(SysfsSource)
    private val activities = context.getSystemService(ActivityManager::class.java)
    private val batteries = context.getSystemService(BatteryManager::class.java)
    private val renderCard by lazy { findRenderCard() }

    /** The cards the PC has, for the page's choice; empty before the first reading. */
    @Volatile var cards: List<Pair<String, String>> = emptyList()
        private set

    @Synchronized
    fun read(nowMillis: Long, gpu: HudGpuChoice, fps: Float?, frames: HudFrameStats?): HudReading {
        val machine = sampler.read(nowMillis)
        cards = machine.gpus.map { it.card to it.name }
        val memory = ActivityManager.MemoryInfo().also(activities::getMemoryInfo)
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val isPresent = battery?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false) == true
        val isDischarging = isPresent && battery?.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_DISCHARGING
        val current = batteries.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        return machine.copy(
            fps = fps,
            frames = frames,
            gpus = HudGpuPicker.pick(machine.gpus, gpu, renderCard),
            ramUsedMb = (memory.totalMem - memory.availMem) / BYTES_PER_MB,
            ramTotalMb = memory.totalMem / BYTES_PER_MB,
            batteryWatts = BatteryPower.watts(current, battery?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0), isDischarging),
            batteryPercent = battery?.takeIf { isPresent }?.let(::percentOf),
            clock = DateFormat.getTimeFormat(context).format(Date()),
        )
    }

    private fun percentOf(battery: Intent): Int? {
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return (level * PERCENT / scale).takeIf { level >= 0 && scale > 0 }
    }

    /**
     * The card of the render node pc-gpu-power.sh publishes (vendor.pc.gpu.render_node, /dev/dri/renderD129): the
     * GPU minigbm allocates every app's buffers on, so the one that draws the games. Its sysfs device is the card's.
     */
    private fun findRenderCard(): String? {
        val node = SystemProperties.get(RENDER_NODE_PROP).takeIf { it.isNotEmpty() } ?: return null
        val device = deviceOf(File(node).name) ?: return null
        val cards = File(DRM).list()?.filter { CARD.matches(it) }.orEmpty()
        return cards.firstOrNull { deviceOf(it) == device }
    }

    private fun deviceOf(name: String): String? = try {
        File("$DRM/$name/device").canonicalPath
    } catch (_: IOException) {
        null
    }

    private companion object {
        const val RENDER_NODE_PROP = "vendor.pc.gpu.render_node"
        const val DRM = "/sys/class/drm"
        val CARD = Regex("card\\d+")
        const val BYTES_PER_MB = 1024L * 1024L
        const val PERCENT = 100
    }
}

/** The kernel's files, read as text: where the machine's numbers come from (PcTaskManager's readers take a ProcSource). */
internal object SysfsSource : ProcSource {
    override fun read(path: String): String? = try {
        File(path).readText()
    } catch (_: IOException) {
        null
    }

    override fun listPids(): List<Int> = emptyList()
}
