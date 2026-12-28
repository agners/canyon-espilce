package io.github.agners.espilce.ble

import java.util.UUID

/** Protocol of the Canyon ECLIPS system, see https://github.com/agners/canyon-eclips-ble. */
object Protocol {
    const val LOCAL_NAME = "Canyon Power Supply"
    const val MANUFACTURER_ID = 0x0EC7

    val SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")

    /** Phone to bike, write. */
    val RX: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")

    /** Bike to phone, notify. */
    val TX: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private val EVENT = Regex("""Event received:\s*(\d+)\s*""")

    /** Number of a pushed `Event received: <n>` message, or null if [text] is something else. */
    fun parseEvent(text: String): Int? = EVENT.matchEntire(text)?.groupValues?.get(1)?.toIntOrNull()

    /** The first manufacturer data byte is the state of charge, so it can be read without connecting. */
    fun batteryFromAdvertisement(data: ByteArray?): Int? =
        data?.firstOrNull()?.toUByte()?.toInt()?.takeIf { it in 0..100 }
}

/** Every command is a single byte written to [Protocol.RX]. There is no dedicated power command. */
enum class Command(val byte: Byte) {
    FRONT_ON(0x03),
    FRONT_OFF(0x04),
    REAR_ON(0x05),
    REAR_OFF(0x06),
    DEVICE_INFO(0x0E);

    companion object {
        fun front(on: Boolean) = if (on) FRONT_ON else FRONT_OFF
        fun rear(on: Boolean) = if (on) REAR_ON else REAR_OFF
    }
}

/** Reply to [Command.DEVICE_INFO]. A field is null if the firmware did not report it. */
data class BikeStatus(
    val battery: Int? = null,
    val voltageMv: Int? = null,
    /** Positive while charging. */
    val currentMa: Int? = null,
    /** Status code of the charger, see [charging]. Null while the bike sleeps and does not ask it. */
    val charger: Int? = null,
    /** In its low-power sleep the bike only updates the battery level. */
    val asleep: Boolean? = null,
    val front: Boolean? = null,
    val rear: Boolean? = null,
    val speedKmh: Int? = null,
    val firmware: String? = null,
) {
    /**
     * Net power at the battery in watts: positive while it charges, negative while it drains.
     * The bike does not report the output of the dynamo or of the rider.
     */
    val powerW: Double?
        get() = if (voltageMv != null && currentMa != null) voltageMv / 1000.0 * currentMa / 1000.0 else null

    /** Null if unknown: a sleeping bike can charge without saying so. `USB` does not tell either. */
    val charging: Boolean? get() = charger?.let { it in CHARGING }

    val full: Boolean get() = charger == CHARGE_COMPLETED

    val anyLight: Boolean get() = front == true || rear == true

    /** Applies a pushed light event. Other events are ignored. */
    fun withEvent(event: Int): BikeStatus = when (event) {
        135 -> copy(front = true)
        136 -> copy(front = false)
        137 -> copy(rear = true)
        138 -> copy(rear = false)
        else -> this
    }

    companion object {
        private val INT = Regex("""-?\d+""")

        /** Trickle, pre, fast, taper and top-off charging. 0 is not charging. */
        private val CHARGING = 1..5
        private const val CHARGE_COMPLETED = 6
        private const val CHARGER_NOT_READ = 255
        private const val POWER_STATE_SLEEP = 1

        fun parse(text: String): BikeStatus {
            val fields = text.lines().mapNotNull { line ->
                val key = line.substringBefore(':', "").trim()
                if (key.isEmpty()) null else key to line.substringAfter(':').trim()
            }.toMap()

            fun int(key: String) = fields[key]?.let { INT.find(it)?.value?.toIntOrNull() }
            fun bool(key: String) = int(key)?.let { it != 0 }

            val charger = int("Chg")
            // The bike then repeats the voltage and current from before it fell asleep.
            val frozen = charger == CHARGER_NOT_READ
            // After the battery was disconnected, discharging reads as zero until the wheel turns.
            val current = int("iBat").takeIf { it != 0 || charger != 0 }

            return BikeStatus(
                battery = int("SOC"),
                voltageMv = int("VBat").takeUnless { frozen },
                currentMa = current.takeUnless { frozen },
                charger = charger.takeUnless { frozen },
                asleep = int("Power State")?.let { it == POWER_STATE_SLEEP },
                front = bool("FL"),
                rear = bool("RL"),
                speedKmh = int("Speed"),
                firmware = fields["FW"]?.takeIf { it.isNotEmpty() },
            )
        }
    }
}
