package io.github.agners.espilce.ble

/**
 * Fills short gaps in the measured current for display. The bike often skips it in single readings,
 * mostly for a few seconds, and the value would flicker.
 */
class CurrentHold {
    private var measured: Pair<BikeStatus, Long>? = null

    /** [status], with the last measured current if it has none and that is still plausible. */
    fun fill(status: BikeStatus, timeMs: Long): BikeStatus {
        if (status.currentMa != null) {
            measured = status to timeMs
            return status
        }
        val (last, lastMs) = measured ?: return status
        val chargingChanged = status.charging != null && status.charging != last.charging
        // Switching a light changes the current, so the old value would be wrong and not just old.
        if (timeMs - lastMs !in 0..HOLD_MS || status.asleep == true || chargingChanged ||
            status.front != last.front || status.rear != last.rear
        ) {
            measured = null
            return status
        }
        return status.copy(currentMa = last.currentMa, voltageMv = status.voltageMv ?: last.voltageMv)
    }

    fun reset() {
        measured = null
    }

    private companion object {
        const val HOLD_MS = 15_000L
    }
}
