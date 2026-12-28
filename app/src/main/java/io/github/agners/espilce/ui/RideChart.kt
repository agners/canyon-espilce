package io.github.agners.espilce.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.agners.espilce.recording.Ride
import io.github.agners.espilce.recording.Sample
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** 1, 2 or 5 times a power of ten, so that about three lines fit. */
internal fun niceStep(range: Float): Float {
    if (range <= 0f) return 1f
    val raw = range / 3
    val magnitude = 10f.pow(floor(log10(raw)))
    return magnitude * when {
        raw <= magnitude -> 1
        raw <= 2 * magnitude -> 2
        raw <= 5 * magnitude -> 5
        else -> 10
    }
}

/** Calls [onMove] with the horizontal position of a finger. Vertical drags still scroll the page. */
internal fun Modifier.scrub(vararg keys: Any?, onMove: PointerInputScope.(Float) -> Unit): Modifier =
    pointerInput(*keys) {
        awaitEachGesture { onMove(awaitFirstDown(requireUnconsumed = false).position.x) }
    }.pointerInput(*keys) {
        detectHorizontalDragGestures { change, _ -> onMove(change.position.x) }
    }

/** One value over time. Touch and drag to read single points. */
@Composable
fun RideChart(
    title: String,
    note: String,
    ride: Ride,
    color: Color,
    value: (Sample) -> Float?,
    format: (Float) -> String,
) {
    val points = remember(ride) { ride.samples.mapNotNull { s -> value(s)?.let { (s.timeMs - ride.startMs) to it } } }
    // Missed readings are a gap in the line, not a straight connection.
    val maxGap = remember(points) {
        val gaps = points.zipWithNext { a, b -> b.first - a.first }.sorted()
        (gaps.getOrNull(gaps.size / 2) ?: 0L) * 5 / 2
    }
    var selected by remember(ride.name) { mutableStateOf<Int?>(null) }
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall.copy(MaterialTheme.colorScheme.onSurfaceVariant)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val cursor = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surfaceContainer

    Surface(Modifier.fillMaxWidth(), color = surface, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(20.dp), Arrangement.spacedBy(8.dp)) {
            Row {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                selected?.let(points::getOrNull)?.let { (time, y) ->
                    Text("${format(y)} at ${formatDuration(time)}", style = MaterialTheme.typography.titleMedium)
                }
            }
            if (note.isNotEmpty()) {
                Text(
                    note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                )
            }
            if (points.isEmpty()) {
                Text("The bike did not report this value.")
                return@Column
            }

            val step = niceStep(maxOf(points.maxOf { it.second }, 0f) - minOf(points.minOf { it.second }, 0f))
            val high = (ceil(points.maxOf { it.second } / step) * step).coerceAtLeast(0f)
            val low = (floor(points.minOf { it.second } / step) * step).coerceAtMost(0f)
            val top = if (high == low) low + step else high
            val end = points.last().first.coerceAtLeast(1)
            val gutter = 44.dp

            fun PointerInputScope.nearest(x: Float): Int {
                val left = gutter.toPx()
                val time = ((x - left) / (size.width - left)).coerceIn(0f, 1f) * end
                return points.indices.minBy { abs(points[it].first - time) }
            }

            Canvas(
                Modifier.fillMaxWidth().height(180.dp)
                    .semantics {
                        contentDescription = "$title over time, from ${format(points.minOf { it.second })} " +
                            "to ${format(points.maxOf { it.second })}"
                    }
                    .scrub(points) { selected = nearest(it) },
            ) {
                val left = gutter.toPx()
                val bottom = size.height - 20.dp.toPx()
                val head = 8.dp.toPx()
                fun x(time: Long) = left + (size.width - left) * time / end
                fun y(v: Float) = bottom - (bottom - head) * (v - low) / (top - low)

                var tick = low
                while (tick <= top + step / 2) {
                    val zero = abs(tick) < step / 100
                    drawLine(
                        if (zero) cursor else grid, Offset(left, y(tick)), Offset(size.width, y(tick)), 1.dp.toPx(),
                    )
                    val text = measurer.measure(
                        if (step < 1) String.format(Locale.getDefault(), "%.1f", tick) else "${tick.toInt()}",
                        label,
                    )
                    drawText(text, topLeft = Offset(left - text.size.width - 8.dp.toPx(), y(tick) - text.size.height / 2f))
                    tick += step
                }
                val start = measurer.measure("0:00", label)
                drawText(start, topLeft = Offset(left, size.height - start.size.height))
                val finish = measurer.measure(formatDuration(end), label)
                drawText(
                    finish, topLeft = Offset(size.width - finish.size.width, size.height - finish.size.height),
                )

                val path = Path()
                points.forEachIndexed { i, (time, v) ->
                    if (i == 0 || time - points[i - 1].first > maxGap) {
                        path.moveTo(x(time), y(v))
                        // A lone point still shows up, thanks to the round cap.
                        path.lineTo(x(time), y(v))
                    } else {
                        path.lineTo(x(time), y(v))
                    }
                }
                drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

                selected?.let(points::getOrNull)?.let { (time, v) ->
                    drawLine(cursor, Offset(x(time), head), Offset(x(time), bottom), 1.dp.toPx())
                    drawCircle(surface, 7.dp.toPx(), Offset(x(time), y(v)))
                    drawCircle(color, 5.dp.toPx(), Offset(x(time), y(v)))
                }
            }
        }
    }
}
