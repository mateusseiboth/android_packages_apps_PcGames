package org.lineageos.pcgames.hud

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.lineageos.pcgames.core.HudField
import org.lineageos.pcgames.core.HudFormat
import org.lineageos.pcgames.core.HudGpuChoice
import org.lineageos.pcgames.core.HudGraph
import org.lineageos.pcgames.core.HudInterval
import org.lineageos.pcgames.core.HudLook
import org.lineageos.pcgames.core.HudMetric
import org.lineageos.pcgames.core.HudPalette
import org.lineageos.pcgames.core.HudPosition
import org.lineageos.pcgames.core.HudPresets
import org.lineageos.pcgames.core.HudScope
import org.lineageos.pcgames.core.HudSettings
import org.lineageos.pcgames.core.HudSize
import org.lineageos.pcgames.core.HudUnits

/**
 * The performance overlay's settings: off by default; the Full format at the top left, normal size, over games, every
 * half second. Kept for the next start; a change while it runs reaches the service at once (same process, a StateFlow
 * it collects). The format's look is saved only once the person changes it: until then the format's own look applies.
 */
object HudState {
    private const val PREFS = "hud"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_POSITION = "position"
    private const val KEY_SIZE = "size"
    // The earlier "what it shows" setting: its names are formats now, so the key stays.
    private const val KEY_FORMAT = "detail"
    private const val KEY_SCOPE = "scope"
    private const val KEY_UNITS = "units"
    private const val KEY_INTERVAL = "interval"
    private const val KEY_GPU = "gpu"
    private const val KEY_ORDER = "order"
    private const val KEY_SHOWN = "shown"
    private const val KEY_FIELDS = "fields"
    private const val KEY_GRAPH = "graph"
    private const val KEY_LOAD_GRAPHS = "load_graphs"
    private const val KEY_PALETTE = "palette"
    private const val KEY_OPACITY = "opacity"
    private const val KEY_FPS_COLOR = "fps_color"
    private val LOOK_KEYS = listOf(KEY_ORDER, KEY_SHOWN, KEY_FIELDS, KEY_GRAPH, KEY_LOAD_GRAPHS, KEY_PALETTE, KEY_OPACITY, KEY_FPS_COLOR)
    private val settingsState = MutableStateFlow<HudSettings?>(null)
    private val enabledState = MutableStateFlow<Boolean?>(null)

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)

    /** Whether the overlay is on, for the hub's chip and page; the notification's button and the hotkey change it too. */
    fun enabled(context: Context): StateFlow<Boolean?> {
        if (enabledState.value == null) enabledState.value = isEnabled(context)
        return enabledState
    }

    fun settings(context: Context): StateFlow<HudSettings?> {
        if (settingsState.value == null) settingsState.value = readSettings(context)
        return settingsState
    }

    fun setEnabled(context: Context, isEnabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, isEnabled).apply()
        enabledState.value = isEnabled
        send(context, if (isEnabled) HudService.ACTION_START else HudService.ACTION_STOP)
    }

    /** The hotkey (HudCommandReceiver): on when off, off when on. */
    fun toggle(context: Context) = setEnabled(context, !isEnabled(context))

    fun setPosition(context: Context, position: HudPosition) = save(context) { putString(KEY_POSITION, position.name) }

    fun setSize(context: Context, size: HudSize) = save(context) { putString(KEY_SIZE, size.name) }

    /** A new format brings its own look: the person's changes to the earlier one are dropped. */
    fun setFormat(context: Context, format: HudFormat) = save(context) {
        putString(KEY_FORMAT, format.name)
        LOOK_KEYS.forEach { remove(it) }
    }

    fun setScope(context: Context, scope: HudScope) = save(context) { putString(KEY_SCOPE, scope.name) }

    fun setUnits(context: Context, units: HudUnits) = save(context) { putString(KEY_UNITS, units.name) }

    fun setInterval(context: Context, interval: HudInterval) = save(context) { putString(KEY_INTERVAL, interval.name) }

    fun setGpu(context: Context, gpu: HudGpuChoice) = save(context) { putString(KEY_GPU, gpu.card) }

    /** Changes the look: the measures, their order and values, the graphs, the colors and the background. */
    fun changeLook(context: Context, change: (HudLook) -> HudLook) {
        val look = change((settingsState.value ?: readSettings(context)).look)
        save(context) {
            putString(KEY_ORDER, namesOf(look.order))
            putString(KEY_SHOWN, namesOf(look.shown))
            putString(KEY_FIELDS, namesOf(look.fields))
            putString(KEY_GRAPH, look.graph.name)
            putBoolean(KEY_LOAD_GRAPHS, look.hasLoadGraphs)
            putString(KEY_PALETTE, look.palette.name)
            putInt(KEY_OPACITY, look.opacityPercent)
            putBoolean(KEY_FPS_COLOR, look.isFpsColored)
        }
    }

    /** Every setting back to its default, except whether the overlay is on. */
    fun reset(context: Context) {
        val isOn = isEnabled(context)
        save(context) {
            clear()
            putBoolean(KEY_ENABLED, isOn)
        }
    }

    /** Starts the overlay again after a restart of the PC, when the person left it on. */
    fun restore(context: Context) {
        if (isEnabled(context)) send(context, HudService.ACTION_START)
    }

    /** The service stops (its notification's button, or the page): the setting goes back to off. */
    internal fun turnOff(context: Context) {
        prefs(context).edit().putBoolean(KEY_ENABLED, false).apply()
        enabledState.value = false
    }

    private fun save(context: Context, edit: SharedPreferences.Editor.() -> Unit) {
        prefs(context).edit().apply(edit).apply()
        settingsState.value = readSettings(context)
    }

    private fun readSettings(context: Context): HudSettings {
        val prefs = prefs(context)
        val format = HudFormat.named(prefs.getString(KEY_FORMAT, null))
        return HudSettings(
            position = HudPosition.named(prefs.getString(KEY_POSITION, null)),
            size = HudSize.named(prefs.getString(KEY_SIZE, null)),
            format = format,
            scope = HudScope.named(prefs.getString(KEY_SCOPE, null)),
            look = readLook(prefs, format),
            units = HudUnits.named(prefs.getString(KEY_UNITS, null)),
            interval = HudInterval.named(prefs.getString(KEY_INTERVAL, null)),
            gpu = HudGpuChoice.named(prefs.getString(KEY_GPU, null)),
        )
    }

    // A measure added in a later version goes at the end of a saved order.
    private fun readLook(prefs: SharedPreferences, format: HudFormat): HudLook {
        val preset = HudPresets.lookOf(format)
        val savedOrder = prefs.getString(KEY_ORDER, null) ?: return preset
        val order = parse(savedOrder, HudMetric.entries)
        return HudLook(
            order = order + HudMetric.entries.filter { it !in order },
            shown = parse(prefs.getString(KEY_SHOWN, null).orEmpty(), HudMetric.entries).toSet(),
            fields = parse(prefs.getString(KEY_FIELDS, null).orEmpty(), HudField.entries).toSet(),
            graph = HudGraph.named(prefs.getString(KEY_GRAPH, null), preset.graph),
            hasLoadGraphs = prefs.getBoolean(KEY_LOAD_GRAPHS, preset.hasLoadGraphs),
            palette = HudPalette.named(prefs.getString(KEY_PALETTE, null), preset.palette),
            opacityPercent = prefs.getInt(KEY_OPACITY, preset.opacityPercent),
            isFpsColored = prefs.getBoolean(KEY_FPS_COLOR, preset.isFpsColored),
        )
    }

    private fun namesOf(values: Collection<Enum<*>>) = values.joinToString(",") { it.name }

    private fun <T : Enum<T>> parse(text: String, entries: List<T>): List<T> =
        text.split(',').mapNotNull { name -> entries.firstOrNull { it.name == name } }

    private fun send(context: Context, action: String) {
        val intent = Intent(context, HudService::class.java).setAction(action)
        if (action == HudService.ACTION_START) return context.startForegroundService(intent).let {}
        runCatching { context.startService(intent) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
