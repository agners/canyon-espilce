package io.github.agners.espilce

import io.github.agners.espilce.ble.BikeStatus
import io.github.agners.espilce.ble.CurrentHold
import org.junit.Assert.assertEquals
import org.junit.Test

class CurrentHoldTest {
    private val measured = BikeStatus(79, 8118, -374, 0, false, true, true)
    private val gap = measured.copy(voltageMv = 8117, currentMa = null)
    private val hold = CurrentHold().apply { fill(measured, 1_000) }

    @Test
    fun fillsShortGaps() {
        assertEquals(gap.copy(currentMa = -374), hold.fill(gap, 3_000))
        assertEquals(gap.copy(currentMa = -374), hold.fill(gap, 16_000))
        val unread = gap.copy(voltageMv = null, charger = null)
        assertEquals(unread.copy(voltageMv = 8118, currentMa = -374), hold.fill(unread, 16_000))
    }

    @Test
    fun givesUpAfterAWhile() {
        assertEquals(gap, hold.fill(gap, 16_001))
    }

    @Test
    fun newValueReplacesTheOld() {
        val next = measured.copy(currentMa = -100)
        assertEquals(next, hold.fill(next, 10_000))
        assertEquals(-100, hold.fill(gap, 20_000).currentMa)
    }

    @Test
    fun dropsAValueThatNoLongerApplies() {
        for (changed in listOf(gap.copy(front = false), gap.copy(rear = false), gap.copy(charger = 3), gap.copy(asleep = true))) {
            val hold = CurrentHold().apply { fill(measured, 1_000) }
            assertEquals(changed, hold.fill(changed, 2_000))
            assertEquals(gap, hold.fill(gap, 3_000))
        }
    }

    @Test
    fun nothingToHold() {
        assertEquals(gap, CurrentHold().fill(gap, 1_000))
        hold.reset()
        assertEquals(gap, hold.fill(gap, 2_000))
    }
}
