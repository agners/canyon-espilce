package io.github.agners.espilce

import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A battery level that the bike reported. */
data class BatteryPoint(val timeMs: Long, val percent: Int)

/**
 * Battery levels of the last six months, one `time,percent` file per bike. Holds measurements only, so a
 * gap is a time without a connection.
 *
 * @param seed measurements from before there was a history, used once.
 */
class BatteryHistory(private val directory: File, private val seed: () -> List<BatteryPoint> = { emptyList() }) {
    private var file: File? = null
    private val _points = MutableStateFlow(emptyList<BatteryPoint>())
    private val _latest = MutableStateFlow<BatteryPoint?>(null)

    /** Stored measurements, oldest first. */
    val points: StateFlow<List<BatteryPoint>> = _points.asStateFlow()

    /** The last measurement, which is not stored while the level stays the same. */
    val latest: StateFlow<BatteryPoint?> = _latest.asStateFlow()

    /** Switches to the history of the bike with this address. */
    @Synchronized
    fun open(address: String, now: Long = System.currentTimeMillis()) {
        val target = File(directory, "${address.replace(":", "")}.csv")
        if (target == file) return
        flush()
        val fresh = directory.list().isNullOrEmpty()
        directory.mkdirs()
        val lines = if (target.exists()) target.readLines() else emptyList()
        val loaded = (if (fresh) thin(seed().sortedBy { it.timeMs }) else lines.mapNotNull(::parse))
            // A time in the future comes from a phone clock that was wrong.
            .filter { it.timeMs in now - KEEP_MS..now + DAY_MS }
            .sortedBy { it.timeMs }
        // Rewritten without old rows and without a last row that was cut off.
        val temporary = File(directory, "${target.name}.tmp")
        temporary.writeText(loaded.joinToString("") { row(it) })
        temporary.renameTo(target)
        file = target
        _points.value = loaded
        _latest.value = loaded.lastOrNull()
    }

    @Synchronized
    fun add(point: BatteryPoint) {
        val last = _points.value.lastOrNull()
        _latest.value = point
        if (last == null || last.percent != point.percent || abs(point.timeMs - last.timeMs) >= SPACING_MS) store(point)
    }

    /** Stores the last measurement before a gap, so that the line to the next one starts at the right time. */
    @Synchronized
    fun flush() {
        val point = _latest.value ?: return
        val last = _points.value.lastOrNull() ?: return
        if (point.timeMs - last.timeMs >= MIN_SPACING_MS) store(point)
    }

    private fun store(point: BatteryPoint) {
        (file ?: return).appendText(row(point))
        val before = _points.value
        val ordered = before.isEmpty() || before.last().timeMs <= point.timeMs
        _points.value = (before + point).let { if (ordered) it else it.sortedBy { p -> p.timeMs } }
    }

    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        const val KEEP_MS = 184 * DAY_MS
        private const val SPACING_MS = 10 * 60 * 1000L
        private const val MIN_SPACING_MS = 60 * 1000L

        /** Dynamo charging during a ride gains less than this. */
        private const val CHARGE_PERCENT = 10

        private fun row(point: BatteryPoint) = "${point.timeMs},${point.percent}\n"

        private fun parse(line: String): BatteryPoint? {
            val time = line.substringBefore(',').toLongOrNull() ?: return null
            val percent = line.substringAfter(',', "").toIntOrNull()?.takeIf { it in 0..100 } ?: return null
            return BatteryPoint(time, percent)
        }

        /** Keeps what [add] and [flush] would have stored. */
        internal fun thin(points: List<BatteryPoint>): List<BatteryPoint> {
            val kept = mutableListOf<BatteryPoint>()
            points.forEachIndexed { i, point ->
                val last = kept.lastOrNull()
                val next = points.getOrNull(i + 1)
                if (last == null || last.percent != point.percent || point.timeMs - last.timeMs >= SPACING_MS ||
                    ((next == null || next.timeMs - point.timeMs >= SPACING_MS) &&
                        point.timeMs - last.timeMs >= MIN_SPACING_MS)
                ) {
                    kept += point
                }
            }
            return kept
        }

        /**
         * When the last charge ended, or when it started if the battery has not been used since.
         * Null if there was no charge.
         */
        fun lastCharge(points: List<BatteryPoint>): Long? {
            var peak = points.lastIndex
            for (i in points.indices.reversed()) {
                if (points[i].percent > points[peak].percent) peak = i
                if (points[i].percent <= points[peak].percent - CHARGE_PERCENT) {
                    if (points[peak].percent > points.last().percent) return points[peak].timeMs
                    var low = i
                    while (low > 0 && points[low - 1].percent <= points[low].percent) low--
                    return points[low].timeMs
                }
            }
            return null
        }
    }
}
