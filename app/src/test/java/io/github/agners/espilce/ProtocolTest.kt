package io.github.agners.espilce

import io.github.agners.espilce.ble.BikeStatus
import io.github.agners.espilce.ble.Command
import io.github.agners.espilce.ble.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProtocolTest {
    /** Captured from a bike on firmware 0.1.2, see the tests of canyon-eclips-ble. */
    private val reply = "UID: cps_02\nChg: 3, 0\niBat: 538 mA\nVBat: 7216 mV\nSOC: 6%\nUSB: 1\nFL: 0\nRL: 1\n" +
        "BL: 1\nSpeed: 8 km/h\nFW: 0.1.2\nPower State: 2\nCount: 2736\nTPS_COMM_Fail: 0\n" +
        "EEPROM_Ver: 0006\nPaired_Conn: 2\nVAC1: 3789\nVAC2: 0\n"

    @Test
    fun parsesReply() {
        val status = BikeStatus.parse(reply)
        assertEquals(BikeStatus(6, 7216, 538, 3, false, false, true, 8, "0.1.2"), status)
        assertEquals(true, status.charging)
        assertEquals(3.882, status.powerW!!, 0.001)
    }

    @Test
    fun dischargingIsNegativePower() {
        val status = BikeStatus.parse("Chg: 0, 2\niBat: -430 mA\nVBat: 7000 mV\n")
        assertEquals(false, status.charging)
        assertEquals(-3.01, status.powerW!!, 0.001)
    }

    @Test
    fun chargerStatus() {
        fun status(code: Int) = BikeStatus.parse("Chg: $code, 0\niBat: 0 mA\n")
        assertEquals((1..5).toList(), (0..7).filter { status(it).charging == true })
        assertEquals(listOf(6), (0..7).filter { status(it).full })
        assertEquals(0, status(6).currentMa)
        assertNull(status(0).currentMa) // Discharging is not measured yet.
    }

    @Test
    fun sleepingBikeOnlyKnowsTheBatteryLevel() {
        val status = BikeStatus.parse("Chg: 255, 0\niBat: -7 mA\nVBat: 8100 mV\nSOC: 95%\nPower State: 1\n")
        assertEquals(BikeStatus(battery = 95, asleep = true), status)
        assertNull(status.charging)
        assertNull(status.powerW)
    }

    @Test
    fun missingFieldsAreNull() {
        val status = BikeStatus.parse("SOC: \nnonsense\nFL: x\n")
        assertEquals(BikeStatus(), status)
        assertNull(status.powerW)
    }

    @Test
    fun events() {
        assertEquals(135, Protocol.parseEvent("Event received: 135"))
        assertEquals(138, Protocol.parseEvent("Event received: 138\n"))
        assertNull(Protocol.parseEvent("SOC: 6%\n"))
        assertEquals(true, BikeStatus(front = false).withEvent(135).front)
        assertEquals(false, BikeStatus(rear = true).withEvent(138).rear)
    }

    @Test
    fun commandBytes() {
        assertEquals(
            listOf(3, 4, 5, 6, 14),
            listOf(Command.front(true), Command.front(false), Command.rear(true), Command.rear(false), Command.DEVICE_INFO)
                .map { it.byte.toInt() },
        )
    }

    @Test
    fun batteryFromAdvertisement() {
        assertEquals(89, Protocol.batteryFromAdvertisement(byteArrayOf(89) + "FA:8F".toByteArray()))
        assertNull(Protocol.batteryFromAdvertisement(byteArrayOf()))
        assertNull(Protocol.batteryFromAdvertisement(null))
    }
}
