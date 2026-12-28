package io.github.agners.espilce.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agners.espilce.BatteryHistory
import io.github.agners.espilce.BatteryPoint
import io.github.agners.espilce.EspilceApp
import io.github.agners.espilce.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private const val HOUR_MS = 60 * 60 * 1000L
private const val DAY_MS = 24 * HOUR_MS

private enum class Range(val label: String, val description: String, val lengthMs: Long?) {
    Charge("Charge", "Since the last charge", null),
    Week("Week", "Last 7 days", 7 * DAY_MS),
    Month("Month", "Last 30 days", 30 * DAY_MS),
    HalfYear("6 months", "Last 6 months", BatteryHistory.KEEP_MS),
}

@Composable
fun BatteryScreen(app: EspilceApp, onBack: () -> Unit) {
    val stored by app.battery.points.collectAsStateWithLifecycle()
    val latest by app.battery.latest.collectAsStateWithLifecycle()
    val points = remember(stored, latest) {
        stored + listOfNotNull(latest?.takeIf { it.timeMs > (stored.lastOrNull()?.timeMs ?: 0) })
    }
    var range by rememberSaveable { mutableStateOf(Range.Charge) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LifecycleStartEffect(points) {
        now = System.currentTimeMillis()
        onStopOrDispose {}
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Battery") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Back") }
                },
            )
        },
        // The navigation bar already covers the bottom.
        contentWindowInsets = WindowInsets.statusBars,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            RangePicker(range) { range = it }
            if (points.isEmpty()) {
                Text("No measurements yet. Connect to the bike to take the first one.")
            } else {
                val charge = remember(points) { BatteryHistory.lastCharge(points) }
                val start = range.lengthMs?.let { now - it }
                    ?: (charge ?: points.first().timeMs).coerceAtMost(now - HOUR_MS)
                val description = if (range == Range.Charge && charge == null) {
                    "Since the first measurement. No charge recorded yet."
                } else {
                    range.description
                }
                BatteryChart(points, start, maxOf(now, points.last().timeMs), description)
                Text(
                    "The app only measures while it is connected to the bike.",
                    Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun RangePicker(selected: Range, onSelect: (Range) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        Range.entries.forEachIndexed { index, range ->
            ToggleButton(
                checked = range == selected,
                onCheckedChange = { onSelect(range) },
                modifier = Modifier.weight(1f).semantics { contentDescription = range.description },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    Range.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
                contentPadding = PaddingValues(0.dp),
            ) { Text(range.label, maxLines = 1) }
        }
    }
}

/** Dots are measurements, the line between them is interpolated. Touch and drag to read single dots. */
@Composable
private fun BatteryChart(points: List<BatteryPoint>, start: Long, end: Long, description: String) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val color = colors.primary
    val shown = remember(points, start, end) { points.filter { it.timeMs in start..end } }
    // One more on the left, so that the line enters the chart at the right height.
    val line = remember(points, start, end) {
        listOfNotNull(points.lastOrNull { it.timeMs < start }) + shown
    }
    var selected by remember { mutableStateOf<BatteryPoint?>(null) }
    val current = selected?.takeIf { it in shown } ?: points.last()
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall.copy(colors.onSurfaceVariant)
    val ticks = remember(start, end) { timeTicks(start, end, ZoneId.systemDefault()) }
    val surface = colors.surfaceContainer

    Surface(Modifier.fillMaxWidth(), color = surface, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
            Column {
                Text("${current.percent} %", style = MaterialTheme.typography.headlineMediumEmphasized)
                Text(
                    "Measured ${formatDateAndTime(context, current.timeMs)}",
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                )
            }
            val gutter = 44.dp
            // Room for half a dot at the right edge.
            val inset = 5.dp
            Canvas(
                Modifier.fillMaxWidth().height(260.dp)
                    .semantics {
                        contentDescription = "Battery level, $description, ${shown.size} measurements" +
                            if (shown.isEmpty()) "" else ", from ${shown.first().percent} % to ${shown.last().percent} %"
                    }
                    .scrub(shown, start, end) { x ->
                        val left = gutter.toPx()
                        val right = size.width - inset.toPx()
                        val time = start + ((x - left) / (right - left)).coerceIn(0f, 1f).toDouble() * (end - start)
                        selected = shown.minByOrNull { abs(it.timeMs - time) }
                    },
            ) {
                val left = gutter.toPx()
                val right = size.width - inset.toPx()
                val top = 8.dp.toPx()
                val bottom = size.height - 24.dp.toPx()
                fun x(time: Long) = left + (right - left) * ((time - start).toDouble() / (end - start)).toFloat()
                fun y(percent: Int) = bottom - (bottom - top) * percent / 100

                for (percent in 0..100 step 25) {
                    drawLine(
                        if (percent == 0) colors.onSurfaceVariant else colors.outlineVariant.copy(alpha = 0.5f),
                        Offset(left, y(percent)), Offset(size.width, y(percent)), 1.dp.toPx(),
                    )
                    val text = measurer.measure("$percent %", label)
                    drawText(
                        text, topLeft = Offset(left - text.size.width - 8.dp.toPx(), y(percent) - text.size.height / 2f),
                    )
                }
                var free = 0f
                for (tick in ticks.times) {
                    val at = x(tick.toInstant().toEpochMilli())
                    val text = measurer.measure(tickLabel(context, tick, ticks.unit), label)
                    val textLeft = (at - text.size.width / 2f).coerceAtMost(size.width - text.size.width)
                    drawLine(colors.onSurfaceVariant, Offset(at, bottom), Offset(at, bottom + 4.dp.toPx()), 1.dp.toPx())
                    if (textLeft >= free) {
                        drawText(text, topLeft = Offset(textLeft, size.height - text.size.height))
                        free = textLeft + text.size.width + 6.dp.toPx()
                    }
                }

                val path = Path()
                line.forEachIndexed { i, point ->
                    if (i == 0) path.moveTo(x(point.timeMs), y(point.percent)) else path.lineTo(x(point.timeMs), y(point.percent))
                }
                clipRect(left = left) {
                    drawPath(
                        path, color.copy(alpha = 0.4f),
                        style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
                // Smaller when there are many, so that the line between them stays visible.
                val dot = if (shown.size > 60) 5.dp else 7.dp
                drawPoints(
                    shown.map { Offset(x(it.timeMs), y(it.percent)) }, PointMode.Points, color, dot.toPx(), StrokeCap.Round,
                )
                selected?.takeIf { it in shown }?.let {
                    val at = Offset(x(it.timeMs), y(it.percent))
                    drawLine(colors.onSurfaceVariant, Offset(at.x, top), Offset(at.x, bottom), 1.dp.toPx())
                    drawCircle(surface, 8.dp.toPx(), at)
                    drawCircle(color, 6.dp.toPx(), at)
                }
            }
            if (shown.isEmpty()) {
                Text("No measurements in this time.", style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(7.dp)) { drawCircle(color) }
                Text("Measured", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                Canvas(Modifier.padding(start = 12.dp).size(20.dp, 2.dp)) { drawRect(color.copy(alpha = 0.4f)) }
                Text("Estimated in between", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
            Text(description, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal enum class TickUnit { Time, Day, Month }

internal class TimeTicks(val unit: TickUnit, val times: List<ZonedDateTime>)

/** Round local times between [start] and [end], at most five of them, or one per month. */
internal fun timeTicks(start: Long, end: Long, zone: ZoneId): TimeTicks {
    val from = Instant.ofEpochMilli(start).atZone(zone)
    val to = Instant.ofEpochMilli(end).atZone(zone)
    fun collect(first: ZonedDateTime, next: (ZonedDateTime) -> ZonedDateTime) =
        generateSequence(first, next).takeWhile { it <= to }.filter { it >= from }.toList()

    val span = end - start
    val minutes = listOf(15, 30, 60, 120, 180, 360, 720).find { span / (it * 60_000L) < 5 }
    if (minutes != null) {
        // From the wall clock of each day, so that the ticks stay round when the clocks change.
        val days = generateSequence(from.toLocalDate()) { it.plusDays(1) }.takeWhile { it <= to.toLocalDate() }
        val times = days.flatMap { day ->
            (0 until 24 * 60 step minutes).asSequence()
                .map { day.atTime(LocalTime.ofSecondOfDay(it * 60L)).atZone(zone) }
        }
        return TimeTicks(TickUnit.Time, times.filter { it in from..to }.distinct().toList())
    }
    val days = listOf(1L, 2, 7, 14).find { span / (it * DAY_MS) < 5 }
    if (days != null) {
        // Counted from a fixed day, so that the ticks do not move from one day to the next.
        val day = from.toLocalDate().toEpochDay()
        val first = LocalDate.ofEpochDay(day - Math.floorMod(day, days))
        return TimeTicks(TickUnit.Day, collect(first.atStartOfDay(zone)) { it.plusDays(days) })
    }
    return TimeTicks(
        TickUnit.Month,
        collect(from.toLocalDate().withDayOfMonth(1).atStartOfDay(zone)) { it.plusMonths(1) },
    )
}

private fun tickLabel(context: Context, time: ZonedDateTime, unit: TickUnit): String {
    val skeleton = when {
        unit == TickUnit.Month -> "MMM"
        unit == TickUnit.Day || time.toLocalTime() == LocalTime.MIDNIGHT -> "dMMM"
        DateFormat.is24HourFormat(context) -> "Hm"
        else -> "hm"
    }
    val locale = Locale.getDefault()
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(time)
}
