package io.github.agners.espilce.recording

import io.github.agners.espilce.ble.BikeStatus
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class Sample(
    val timeMs: Long,
    val speedKmh: Int?,
    /** Positive while the battery charges. */
    val powerW: Double?,
    val battery: Int?,
)

data class Ride(val file: File, val samples: List<Sample>) {
    val name: String get() = file.name
    val startMs: Long = samples.first().timeMs
    val durationMs: Long = samples.last().timeMs - startMs
    val averageSpeed: Double? = samples.mapNotNull { it.speedKmh }.ifEmpty { null }?.average()
    val maxSpeed: Int? = samples.mapNotNull { it.speedKmh }.maxOrNull()
    val averagePower: Double? = samples.mapNotNull { it.powerW }.ifEmpty { null }?.average()
}

/** Each ride is one CSV file. Rows are appended as they come, so a crash loses nothing. */
class RideStore(private val directory: File) {
    private val cache = ConcurrentHashMap<String, Pair<Long, Ride>>()

    fun create(now: Instant = Instant.now()): File {
        directory.mkdirs()
        val name = FILE_NAME.format(LocalDateTime.ofInstant(now, ZoneId.systemDefault()))
        return File(directory, "ride-$name.csv").apply { writeText(HEADER + "\n") }
    }

    fun append(file: File, status: BikeStatus, now: Instant = Instant.now()) {
        file.appendText(row(status, now) + "\n")
    }

    /** All rides with data, newest first. */
    fun list(): List<Ride> = directory.listFiles { file -> file.extension == "csv" }.orEmpty()
        .sortedByDescending { it.name }
        .mapNotNull(::load)

    fun load(file: File): Ride? {
        val length = file.length()
        cache[file.name]?.let { (cachedLength, ride) -> if (cachedLength == length) return ride }
        val samples = file.useLines { lines -> lines.drop(1).mapNotNull(::parse).toList() }
        if (samples.isEmpty()) return null
        return Ride(file, samples).also { cache[file.name] = length to it }
    }

    fun delete(ride: Ride) {
        ride.file.delete()
        cache.remove(ride.name)
    }

    companion object {
        const val HEADER =
            "time,speed_kmh,battery_power_w,battery_voltage_v,battery_current_a,battery_percent,front_light,rear_light"
        private val FILE_NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT)

        fun row(status: BikeStatus, now: Instant): String {
            fun decimal(value: Double?) = value?.let { String.format(Locale.ROOT, "%.3f", it) }
            fun flag(value: Boolean?) = value?.let { if (it) 1 else 0 }
            val time = OffsetDateTime.ofInstant(now, ZoneId.systemDefault()).truncatedTo(ChronoUnit.MILLIS)
            return listOf(
                DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(time),
                status.speedKmh,
                decimal(status.powerW),
                decimal(status.voltageMv?.div(1000.0)),
                decimal(status.currentMa?.div(1000.0)),
                status.battery,
                flag(status.front),
                flag(status.rear),
            ).joinToString(",") { it?.toString().orEmpty() }
        }

        /** Null for a row that was cut off, e.g. by an empty phone battery. */
        fun parse(line: String): Sample? {
            val cells = line.split(',')
            if (cells.size < 8) return null
            val time = runCatching { OffsetDateTime.parse(cells[0]) }.getOrNull() ?: return null
            return Sample(
                timeMs = time.toInstant().toEpochMilli(),
                speedKmh = cells[1].toIntOrNull(),
                powerW = cells[2].toDoubleOrNull(),
                battery = cells[5].toIntOrNull(),
            )
        }
    }
}
