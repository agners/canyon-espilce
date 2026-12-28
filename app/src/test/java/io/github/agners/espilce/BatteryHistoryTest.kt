package io.github.agners.espilce

import io.github.agners.espilce.ui.TickUnit
import io.github.agners.espilce.ui.timeTicks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneId
import java.time.ZonedDateTime

class BatteryHistoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val minute = 60_000L
    private val day = 24 * 60 * minute
    private val now = 1_800_000_000_000

    private fun levels(vararg percent: Int) = percent.mapIndexed { i, p -> BatteryPoint(i * day, p) }

    @Test
    fun storesChangesAndTheEndOfAConnection() {
        val directory = folder.root.resolve("battery")
        val history = BatteryHistory(directory)
        history.open("FA:01", now)
        listOf(0L to 80, 1L to 80, 2L to 79, 5L to 79, 12L to 79, 14L to 79).forEach { (minutes, percent) ->
            history.add(BatteryPoint(now + minutes * minute, percent))
        }
        val changes = listOf(0L, 2L, 12L).map { now + it * minute }
        assertEquals(changes, history.points.value.map { it.timeMs })
        assertEquals(now + 14 * minute, history.latest.value?.timeMs)
        history.flush()
        history.flush()

        directory.resolve("FA01.csv").appendText("18000") // cut off
        val reopened = BatteryHistory(directory)
        reopened.open("FA:01", now + day)
        assertEquals(changes + (now + 14 * minute), reopened.points.value.map { it.timeMs })
        reopened.add(BatteryPoint(now + day, 50))
        reopened.open("FA:02", now + day)
        assertTrue(reopened.points.value.isEmpty())
        reopened.open("FA:01", now + day)
        assertEquals(50, reopened.points.value.last().percent)
        reopened.open("FA:02", now + day)
        reopened.open("FA:01", now + 185 * day)
        assertEquals(listOf(50), reopened.points.value.map { it.percent })
    }

    @Test
    fun seedsOnlyTheFirstBike() {
        val history = BatteryHistory(folder.root.resolve("battery")) {
            List(100) { BatteryPoint(now - day + it * 5_000, 60) }
        }
        history.open("FA:01", now)
        assertEquals(listOf(now - day, now - day + 99 * 5_000), history.points.value.map { it.timeMs })
        history.open("FA:02", now)
        assertTrue(history.points.value.isEmpty())
    }

    @Test
    fun lastCharge() {
        assertEquals(null, BatteryHistory.lastCharge(emptyList()))
        assertEquals(null, BatteryHistory.lastCharge(levels(90, 80, 84, 70))) // Dynamo only.
        assertEquals(3 * day, BatteryHistory.lastCharge(levels(50, 20, 100, 100, 90, 93, 60)))
        assertEquals(1 * day, BatteryHistory.lastCharge(levels(50, 20, 60, 80))) // Charging now.
    }

    @Test
    fun ticks() {
        val zone = ZoneId.of("Europe/Zurich")
        fun at(text: String) = ZonedDateTime.of(java.time.LocalDateTime.parse(text), zone).toInstant().toEpochMilli()

        val hours = timeTicks(at("2026-10-24T20:00:00"), at("2026-10-25T14:00:00"), zone) // Clocks change.
        assertEquals(TickUnit.Time, hours.unit)
        assertEquals(listOf(0, 6, 12), hours.times.map { it.hour })

        val week = timeTicks(at("2026-12-21T10:00:00"), at("2026-12-28T10:00:00"), zone)
        assertEquals(TickUnit.Day, week.unit)
        assertTrue(week.times.size in 3..4 && week.times.all { it.hour == 0 })

        val months = timeTicks(at("2026-06-27T10:00:00"), at("2026-12-28T10:00:00"), zone)
        assertEquals((7..12).toList(), months.times.map { it.monthValue })

        for (minutes in listOf(60L, 200, 1_000, 5_000, 20_000, 43_200, 90_000, 264_960)) {
            val end = at("2026-12-28T10:07:00")
            assertTrue("$minutes", timeTicks(end - minutes * minute, end, zone).times.size in 1..7)
        }
    }
}
