package io.github.agners.espilce.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

open class BikeException(message: String) : Exception(message)

/** Trying again on its own will not help, the user has to act. */
class PairingException(message: String) : BikeException(message)

/**
 * One GATT connection to the bike. Use it once: [open], then [send] and [readStatus], then [close].
 * The caller must hold the Bluetooth runtime permissions.
 */
@SuppressLint("MissingPermission")
class BikeConnection(
    private val context: Context,
    private val device: BluetoothDevice,
    private val onEvent: (Int) -> Unit,
) {
    private val closed = CompletableDeferred<BikeException>()
    private val operations = Mutex()
    private val incoming = Channel<String>(Channel.UNLIMITED)
    private var gatt: BluetoothGatt? = null
    private var rx: BluetoothGattCharacteristic? = null

    @Volatile
    private var pending: CompletableDeferred<Int>? = null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> pending?.complete(status)
                BluetoothProfile.STATE_DISCONNECTED -> fail("Connection lost (status $status)")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = done(status)
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) = done(status)
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = done(status)
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) =
            done(status)

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            c: BluetoothGattCharacteristic,
            value: ByteArray,
        ) = received(value)

        @Deprecated("Only called before Android 13")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            c.value?.let(::received)
        }
    }

    private fun done(status: Int) {
        pending?.complete(status)
    }

    private fun fail(message: String) {
        val error = BikeException(message)
        closed.complete(error)
        pending?.completeExceptionally(error)
        incoming.close(error)
    }

    private fun received(value: ByteArray) {
        val text = value.decodeToString()
        val event = Protocol.parseEvent(text)
        if (event != null) onEvent(event) else incoming.trySend(text)
    }

    /** Pairs if needed, connects and subscribes to replies. */
    suspend fun open(autoConnect: Boolean, onPairing: () -> Unit) {
        if (device.bondState != BluetoothDevice.BOND_BONDED) {
            onPairing()
            bond()
        }
        operation("connect", if (autoConnect) AUTO_CONNECT_TIMEOUT else CONNECT_TIMEOUT) {
            @Suppress("DEPRECATION") // The replacement needs Android 17.
            gatt = device.connectGatt(context, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
            gatt != null
        }
        val gatt = checkNotNull(gatt)
        // The status reply is about 250 bytes. It is reassembled either way, so failure is fine.
        try {
            operation("set MTU", MTU_TIMEOUT) { gatt.requestMtu(MTU) }
        } catch (e: BikeException) {
            Log.w(TAG, "Continuing with the default MTU", e)
        }
        operation("discover services") { gatt.discoverServices() }

        val service = gatt.getService(Protocol.SERVICE)
        val tx = service?.getCharacteristic(Protocol.TX)
        val cccd = tx?.getDescriptor(Protocol.CCCD)
        rx = service?.getCharacteristic(Protocol.RX)
        if (tx == null || cccd == null || rx == null) {
            throw PairingException("This device is not a Canyon ECLIPS system")
        }
        gatt.setCharacteristicNotification(tx, true)
        operation("subscribe") { enableNotifications(gatt, cccd) }
    }

    suspend fun send(command: Command) = operation("send $command") { write(command) }

    suspend fun readStatus(): BikeStatus {
        while (incoming.tryReceive().isSuccess) Log.d(TAG, "Dropped stale data")
        send(Command.DEVICE_INFO)
        val reply = StringBuilder()
        try {
            withTimeout(REPLY_TIMEOUT) {
                // A small MTU splits the reply. It is complete once a chunk ends in a newline
                // and nothing follows for a moment.
                while (true) {
                    reply.append(
                        if (reply.endsWith("\n")) {
                            withTimeoutOrNull(REPLY_IDLE) { incoming.receive() } ?: break
                        } else {
                            incoming.receive()
                        },
                    )
                }
            }
        } catch (_: TimeoutCancellationException) {
            throw BikeException("The bike did not answer")
        }
        return BikeStatus.parse(reply.toString())
    }

    /** Suspends until the link drops. */
    suspend fun awaitClosed(): BikeException = closed.await()

    fun close() {
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        fail("Disconnected")
    }

    private fun enableNotifications(gatt: BluetoothGatt, cccd: BluetoothGattDescriptor): Boolean {
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (Build.VERSION.SDK_INT >= 33) {
            return gatt.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
        }
        @Suppress("DEPRECATION")
        return cccd.setValue(value) && gatt.writeDescriptor(cccd)
    }

    private fun write(command: Command): Boolean {
        val gatt = gatt ?: return false
        val rx = rx ?: return false
        val value = byteArrayOf(command.byte)
        val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        if (Build.VERSION.SDK_INT >= 33) {
            return gatt.writeCharacteristic(rx, value, type) == BluetoothStatusCodes.SUCCESS
        }
        rx.writeType = type
        @Suppress("DEPRECATION")
        return rx.setValue(value) && gatt.writeCharacteristic(rx)
    }

    /** Android allows only one outstanding GATT operation, so they run one after the other. */
    private suspend fun operation(name: String, timeout: Long = OPERATION_TIMEOUT, start: () -> Boolean) =
        operations.withLock {
            if (closed.isCompleted) throw closed.await()
            val result = CompletableDeferred<Int>()
            pending = result
            try {
                if (!start()) throw BikeException("Could not $name")
                val status = withTimeout(timeout) { result.await() }
                if (status != BluetoothGatt.GATT_SUCCESS) throw BikeException("Could not $name (status $status)")
            } catch (_: TimeoutCancellationException) {
                throw BikeException("Could not $name in time")
            } finally {
                pending = null
            }
        }

    private suspend fun bond() {
        val result = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val changed = IntentCompat.getParcelableExtra(
                    intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java,
                )
                if (changed?.address != device.address) return
                when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                    BluetoothDevice.BOND_BONDED -> result.complete(true)
                    BluetoothDevice.BOND_NONE -> result.complete(false)
                }
            }
        }
        // Sent by the system, but the Bluetooth app is not the system UID: this must be exported.
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED,
        )
        try {
            if (device.bondState == BluetoothDevice.BOND_NONE && !device.createBond()) {
                throw PairingException("Pairing could not be started")
            }
            val bonded = withTimeoutOrNull(BOND_TIMEOUT) { result.await() } ?: false
            if (!bonded) throw PairingException("Pairing failed. Check the six digits and enter them within 30 seconds.")
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    private companion object {
        const val TAG = "BikeConnection"
        const val MTU = 517
        const val CONNECT_TIMEOUT = 12_000L
        const val AUTO_CONNECT_TIMEOUT = 300_000L
        const val OPERATION_TIMEOUT = 5_000L
        const val MTU_TIMEOUT = 2_000L
        const val BOND_TIMEOUT = 90_000L
        const val REPLY_TIMEOUT = 5_000L
        const val REPLY_IDLE = 200L
    }
}
