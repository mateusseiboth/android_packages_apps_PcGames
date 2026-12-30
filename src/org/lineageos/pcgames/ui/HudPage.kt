package org.lineageos.pcgames.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.lineageos.pcgames.HubViewModel
import org.lineageos.pcgames.Page
import org.lineageos.pcgames.R
import org.lineageos.pcgames.core.FrameTimes
import org.lineageos.pcgames.core.HudField
import org.lineageos.pcgames.core.HudFormat
import org.lineageos.pcgames.core.HudFrames
import org.lineageos.pcgames.core.HudGpuChoice
import org.lineageos.pcgames.core.HudGraph
import org.lineageos.pcgames.core.HudInterval
import org.lineageos.pcgames.core.HudLayout
import org.lineageos.pcgames.core.HudMetric
import org.lineageos.pcgames.core.HudPalette
import org.lineageos.pcgames.core.HudPosition
import org.lineageos.pcgames.core.HudReading
import org.lineageos.pcgames.core.HudScope
import org.lineageos.pcgames.core.HudSettings
import org.lineageos.pcgames.core.HudSize
import org.lineageos.pcgames.core.HudUnits
import org.lineageos.pcgames.hud.HudHotkey
import org.lineageos.pcgames.hud.HudReadings
import org.lineageos.pcgames.hud.HudState
import org.lineageos.pcgames.hud.HudView
import org.lineageos.pcgames.hud.HudWords
import org.lineageos.pcui.scroll.desktopVerticalScroll

private val FORMAT_LABELS = mapOf(
    HudFormat.FPS to R.string.hud_format_fps,
    HudFormat.COMPACT to R.string.hud_format_compact,
    HudFormat.FULL to R.string.hud_format_full,
    HudFormat.CLASSIC to R.string.hud_format_classic,
)

private val SCOPE_LABELS = mapOf(HudScope.GAMES to R.string.hud_scope_games, HudScope.EVERY_APP to R.string.hud_scope_every_app)

private val POSITION_LABELS = mapOf(
    HudPosition.TOP_LEFT to R.string.hud_position_top_left,
    HudPosition.TOP_CENTER to R.string.hud_position_top_center,
    HudPosition.TOP_RIGHT to R.string.hud_position_top_right,
    HudPosition.BOTTOM_LEFT to R.string.hud_position_bottom_left,
    HudPosition.BOTTOM_RIGHT to R.string.hud_position_bottom_right,
)

// The preview puts the overlay where the game's window would have it.
private val PREVIEW_ALIGNMENT = mapOf(
    HudPosition.TOP_LEFT to Alignment.TopStart,
    HudPosition.TOP_CENTER to Alignment.TopCenter,
    HudPosition.TOP_RIGHT to Alignment.TopEnd,
    HudPosition.BOTTOM_LEFT to Alignment.BottomStart,
    HudPosition.BOTTOM_RIGHT to Alignment.BottomEnd,
)

private val GRAPH_LABELS = mapOf(
    HudGraph.LINE to R.string.hud_graph_line,
    HudGraph.HISTOGRAM to R.string.hud_graph_histogram,
    HudGraph.NONE to R.string.hud_graph_none,
)

private val PALETTE_LABELS = mapOf(
    HudPalette.TIDE to R.string.hud_palette_tide,
    HudPalette.EMBER to R.string.hud_palette_ember,
    HudPalette.CLASSIC to R.string.hud_palette_classic,
    HudPalette.MONO to R.string.hud_palette_mono,
)

private val METRIC_NAMES = mapOf(
    HudMetric.FPS to R.string.hud_metric_fps,
    HudMetric.GPU to R.string.hud_metric_gpu,
    HudMetric.CPU to R.string.hud_metric_cpu,
    HudMetric.CORES to R.string.hud_metric_cores,
    HudMetric.VRAM to R.string.hud_metric_vram,
    HudMetric.RAM to R.string.hud_metric_ram,
    HudMetric.BATTERY to R.string.hud_metric_battery,
    HudMetric.FAN to R.string.hud_metric_fan,
    HudMetric.NET to R.string.hud_metric_net,
    HudMetric.CLOCK to R.string.hud_metric_clock,
)

private val FIELD_LABELS = mapOf(
    HudField.FPS_RATE to R.string.hud_field_fps,
    HudField.FRAME_TIME to R.string.hud_field_frame_time,
    HudField.LOW_1 to R.string.hud_field_low,
    HudField.GPU_LOAD to R.string.hud_field_load,
    HudField.GPU_CLOCK to R.string.hud_field_clock,
    HudField.GPU_TEMP to R.string.hud_field_temp,
    HudField.GPU_POWER to R.string.hud_field_power,
    HudField.CPU_LOAD to R.string.hud_field_load,
    HudField.CPU_CLOCK to R.string.hud_field_clock,
    HudField.CPU_TEMP to R.string.hud_field_temp,
    HudField.VRAM_TOTAL to R.string.hud_field_total,
    HudField.VRAM_GTT to R.string.hud_field_gtt,
    HudField.RAM_TOTAL to R.string.hud_field_total,
    HudField.BATTERY_DRAW to R.string.hud_field_draw,
    HudField.BATTERY_CHARGE to R.string.hud_field_charge,
    HudField.NET_DOWN to R.string.hud_field_down,
    HudField.NET_UP to R.string.hud_field_up,
)

private val OPACITIES = listOf(0, 35, 60, 70, 85, 100)

// The mockup's evening scene, behind the preview.
private val SCENE = listOf(Color(0xFF22305F), Color(0xFF7A4F8A), Color(0xFFF0915E), Color(0xFF2A3046), Color(0xFF151C2B))

private const val PREVIEW_ZOOM = 0.75f

/** The chip at the top of the games: whether the performance overlay is on, and the way to its page. */
@Composable
fun HudChip(onOpen: () -> Unit) {
    val context = LocalContext.current
    val isOn by HudState.enabled(context).collectAsState()
    StatusChip(isOn == true, stringResource(if (isOn == true) R.string.hud_chip_on else R.string.hud_chip_off), onOpen)
}

/**
 * The performance overlay: turning it on and off; its format; the measures, their order and values; the graphs;
 * position, size, background and colors; over which apps, which graphics card, how often and in which unit; and a
 * live preview with this PC's numbers. A change applies at once while it runs. B goes back to the games.
 */
@Composable
fun HudPage(model: HubViewModel) {
    val context = LocalContext.current
    val isOn by HudState.enabled(context).collectAsState()
    val settings by HudState.settings(context).collectAsState()
    val first = remember { FocusRequester() }
    BackHandler { model.show(Page.GAMES) }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val current = settings ?: return
    val preview = rememberPreview(current)

    Row(
        Modifier.fillMaxSize().background(HubColors.night).padding(horizontal = 56.dp, vertical = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        Column(
            Modifier.width(600.dp).fillMaxHeight().desktopVerticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.hud_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = HubColors.text)
            Text(stringResource(R.string.hud_summary), style = MaterialTheme.typography.bodyLarge, color = HubColors.muted)
            Spacer(Modifier.height(8.dp))
            OptionRow(
                stringResource(if (isOn == true) R.string.hud_turn_off else R.string.hud_turn_on),
                { HudState.setEnabled(context, isOn != true) },
                Modifier.focusRequester(first),
            )
            FormatSection(current)
            MeasuresSection(current)
            GraphSection(current)
            LookSection(current)
            BehaviorSection(current, preview.cards)
            Spacer(Modifier.height(8.dp))
            OptionRow(stringResource(R.string.hud_reset), { HudState.reset(context) })
        }
        PreviewPane(current, preview.reading, Modifier.weight(1f))
    }
}

/** The preview's live numbers, and the PC's cards (DRM name to card name) for the card choice. */
private class Preview(val reading: HudReading?, val cards: List<Pair<String, String>>)

/**
 * This PC's numbers at the chosen interval, read off the main thread. No game runs under the page, so the hub's own
 * frames stand in for one: their times give the preview's frame rate, frame time and graph.
 */
@Composable
private fun rememberPreview(settings: HudSettings): Preview {
    val context = LocalContext.current
    val readings = remember { HudReadings(context) }
    val frameTimes = remember { FrameTimes() }
    var preview by remember { mutableStateOf(Preview(null, emptyList())) }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { frameTimes.addFrame(it, SystemClock.uptimeMillis()) }
    }
    LaunchedEffect(settings.interval, settings.gpu) {
        while (true) {
            val now = SystemClock.uptimeMillis()
            val frames = frameTimes.stats(now)
            val fps = frames?.let { (MILLIS_PER_SECOND / it.averageMillis).toFloat() }
            val reading = withContext(Dispatchers.IO) { readings.read(now, settings.gpu, fps, frames) }
            preview = Preview(reading, readings.cards)
            delay(settings.interval.millis)
        }
    }
    return preview
}

private const val MILLIS_PER_SECOND = 1000.0

@Composable
private fun FormatSection(settings: HudSettings) {
    val context = LocalContext.current
    SectionTitle(R.string.hud_format)
    // Choosing the format again brings back its own look.
    ChipRow {
        FORMAT_LABELS.forEach { (format, label) ->
            Chip(stringResource(label), settings.format == format, { HudState.setFormat(context, format) })
        }
    }
    if (settings.isCustom) Note(R.string.hud_custom, HubColors.ember)
}

/** Each measure: shown or not, moved up or down, and the values it shows. The FPS format has only the frame rate. */
@Composable
private fun MeasuresSection(settings: HudSettings) {
    val look = settings.look
    val layout = settings.format.layout
    SectionTitle(R.string.hud_measures)
    val metrics = look.order.filter { layout != HudLayout.FPS || it == HudMetric.FPS }
    metrics.forEachIndexed { index, metric ->
        val note = R.string.hud_cores_note.takeIf { metric == HudMetric.CORES && layout == HudLayout.LINE }
        // Keyed by the measure, so a moved row keeps its focus.
        key(metric) {
            MetricRow(settings, metric, canMove = layout != HudLayout.FPS, isFirst = index == 0, isLast = index == metrics.lastIndex, note = note)
        }
    }
}

@Composable
private fun MetricRow(settings: HudSettings, metric: HudMetric, canMove: Boolean, isFirst: Boolean, isLast: Boolean, note: Int?) {
    val context = LocalContext.current
    val look = settings.look
    val isShown = metric in look.shown || settings.format.layout == HudLayout.FPS
    val fields = HudField.entries.filter { it.metric == metric }
    // The FPS format always shows the frame rate: only its values can change.
    val onToggle = { HudState.changeLook(context) { it.withMetric(metric, !isShown) } }.takeIf { canMove } ?: {}
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x0FFFFFFF)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(
                stringResource(METRIC_NAMES.getValue(metric)),
                isShown,
                onToggle,
                Modifier.weight(1f),
                dot = if (isShown) HubColors.tide else HubColors.muted,
            )
            if (canMove && !isFirst) Chip("▲", false, { HudState.changeLook(context) { it.moved(metric, -1) } })
            if (canMove && !isLast) Chip("▼", false, { HudState.changeLook(context) { it.moved(metric, 1) } })
        }
        if (isShown && fields.isNotEmpty()) {
            ChipRow {
                fields.forEach { field ->
                    val isOn = field in look.fields
                    Chip(stringResource(FIELD_LABELS.getValue(field)), isOn, { HudState.changeLook(context) { it.withField(field, !isOn) } })
                }
            }
        }
        note?.let { Note(it) }
    }
}

@Composable
private fun GraphSection(settings: HudSettings) {
    if (settings.format.layout == HudLayout.FPS) return
    val context = LocalContext.current
    val look = settings.look
    SectionTitle(R.string.hud_graph_title)
    ChipRow {
        GRAPH_LABELS.forEach { (graph, label) ->
            Chip(stringResource(label), look.graph == graph, { HudState.changeLook(context) { it.copy(graph = graph) } })
        }
    }
    if (settings.format.layout != HudLayout.BLOCK) return
    ChipRow {
        Chip(stringResource(R.string.hud_load_graphs), look.hasLoadGraphs, { HudState.changeLook(context) { it.copy(hasLoadGraphs = !look.hasLoadGraphs) } })
    }
}

@Composable
private fun LookSection(settings: HudSettings) {
    val context = LocalContext.current
    val look = settings.look
    SectionTitle(R.string.hud_position)
    ChipRow {
        POSITION_LABELS.forEach { (position, label) ->
            Chip(stringResource(label), settings.position == position, { HudState.setPosition(context, position) })
        }
    }
    SectionTitle(R.string.hud_size)
    ChipRow {
        HudSize.entries.forEach { size -> Chip("${size.percent}%", settings.size == size, { HudState.setSize(context, size) }) }
    }
    SectionTitle(R.string.hud_background)
    ChipRow {
        OPACITIES.forEach { opacity ->
            val label = stringResource(R.string.hud_background_none).takeIf { opacity == 0 } ?: "$opacity%"
            Chip(label, look.opacityPercent == opacity, { HudState.changeLook(context) { it.copy(opacityPercent = opacity) } })
        }
    }
    SectionTitle(R.string.hud_colors)
    ChipRow {
        PALETTE_LABELS.forEach { (palette, label) ->
            Chip(
                stringResource(label),
                look.palette == palette,
                { HudState.changeLook(context) { it.copy(palette = palette) } },
                dot = Color(palette.swatch.first()),
            )
        }
        Chip(stringResource(R.string.hud_fps_color), look.isFpsColored, { HudState.changeLook(context) { it.copy(isFpsColored = !look.isFpsColored) } })
    }
}

/** Over which apps, which graphics card (the cards this PC has), how often, which temperature unit, and the shortcut. */
@Composable
private fun BehaviorSection(settings: HudSettings, cards: List<Pair<String, String>>) {
    val context = LocalContext.current
    SectionTitle(R.string.hud_scope)
    ChipRow {
        SCOPE_LABELS.forEach { (scope, label) -> Chip(stringResource(label), settings.scope == scope, { HudState.setScope(context, scope) }) }
    }
    Note(R.string.hud_scope_summary)
    SectionTitle(R.string.hud_gpu)
    val gpuChoices = listOf(HudGpuChoice.AUTO to stringResource(R.string.hud_gpu_auto)) +
        listOfNotNull((HudGpuChoice.ALL to stringResource(R.string.hud_gpu_all)).takeIf { cards.size > 1 }) +
        cards.map { (card, name) -> HudGpuChoice(card) to stringResource(R.string.hud_gpu_card, name, card) }
    gpuChoices.forEach { (choice, label) ->
        OptionRow(label, { HudState.setGpu(context, choice) }, isSelected = settings.gpu == choice)
    }
    SectionTitle(R.string.hud_interval)
    ChipRow {
        HudInterval.entries.forEach { interval ->
            Chip(intervalLabel(interval), settings.interval == interval, { HudState.setInterval(context, interval) })
        }
    }
    SectionTitle(R.string.hud_units)
    ChipRow {
        HudUnits.entries.forEach { units -> Chip(units.symbol, settings.units == units, { HudState.setUnits(context, units) }) }
    }
    if (HudHotkey.isAvailable) Note(R.string.hud_hotkey, text = stringResource(R.string.hud_hotkey, HudHotkey.KEYS))
}

@Composable
private fun intervalLabel(interval: HudInterval): String {
    val millis = interval.millis
    return stringResource(R.string.hud_interval_seconds, (millis / MILLIS_IN_SECOND).toInt()).takeIf { millis % MILLIS_IN_SECOND == 0L }
        ?: stringResource(R.string.hud_interval_millis, millis.toInt())
}

private const val MILLIS_IN_SECOND = 1000L

/** The overlay as it looks now, over a stand-in for a game, with this PC's numbers. */
@Composable
private fun PreviewPane(settings: HudSettings, reading: HudReading?, modifier: Modifier) {
    val context = LocalContext.current
    val words = remember { HudWords.of(context) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.hud_preview), style = MaterialTheme.typography.titleMedium, color = HubColors.text)
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Brush.verticalGradient(SCENE)).padding(12.dp),
            contentAlignment = PREVIEW_ALIGNMENT.getValue(settings.position),
        ) {
            reading?.let { HudFrames.build(it, settings) }?.let { frame ->
                AndroidView(factory = { HudView(it) }, update = { it.show(frame, words, settings.size, PREVIEW_ZOOM) })
            }
        }
    }
}

@Composable
private fun SectionTitle(text: Int) {
    Spacer(Modifier.height(8.dp))
    Text(stringResource(text), style = MaterialTheme.typography.titleMedium, color = HubColors.text)
}

@Composable
private fun Note(textId: Int, color: Color = HubColors.muted, text: String = stringResource(textId)) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/**
 * A small choice that shows its focus with the accent color, for rows walked with the D-pad; the chosen one is
 * outlined. [dot] is a color mark in front (a palette, a measure that is shown).
 */
@Composable
private fun Chip(text: String, isSelected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, dot: Color? = null) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier
            .onFocusChanged { isFocused = it.isFocused }
            .clip(shape)
            .background(if (isFocused) HubColors.ember else Color(0x14FFFFFF))
            .border(if (isSelected && !isFocused) 2.dp else 0.dp, if (isSelected) HubColors.tide else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dot?.let {
            Box(Modifier.size(10.dp).clip(CircleShape).background(it))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (isFocused) HubColors.night else HubColors.text)
    }
}
