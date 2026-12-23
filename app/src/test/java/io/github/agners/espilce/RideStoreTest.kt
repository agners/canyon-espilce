package io.github.agners.espilce

import io.github.agners.espilce.ble.BikeStatus
import io.github.agners.espilce.recording.RideStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.util.Locale

class RideStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun roundTrip() {
        val locale = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY) // Decimal comma must not end up in the CSV.
        try {
            val store = RideStore(folder.root)
            val start = Instant.parse("2026-12-23T10:00:00Z")
            val file = store.create(start)
            assertTrue(store.list().isEmpty())
            store.append(file, BikeStatus(battery = 80, voltageMv = 7500, currentMa = -400, speedKmh = 20), start)
            store.append(file, BikeStatus(speedKmh = 30), start.plusSeconds(10))
            file.appendText("2026-12-23T11:0") // cut off

            val ride = store.list().single()
            assertEquals(2, ride.samples.size)
            assertEquals(10_000, ride.durationMs)
            assertEquals(25.0, ride.averageSpeed!!, 0.001)
            assertEquals(30, ride.maxSpeed)
            assertEquals(-3.0, ride.samples[0].powerW!!, 0.001)
            assertEquals(null, ride.samples[1].powerW)

            store.delete(ride)
            assertTrue(store.list().isEmpty())
        } finally {
            Locale.setDefault(locale)
        }
    }
}
