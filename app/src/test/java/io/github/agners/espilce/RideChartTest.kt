package io.github.agners.espilce

import io.github.agners.espilce.ui.niceStep
import org.junit.Assert.assertEquals
import org.junit.Test

class RideChartTest {
    @Test
    fun steps() {
        assertEquals(1f, niceStep(0f), 0f) // Standing still the whole time.
        assertEquals(2f, niceStep(6f), 0.001f)
        assertEquals(10f, niceStep(30f), 0.001f)
        assertEquals(0.5f, niceStep(1.2f), 0.001f)
    }
}
