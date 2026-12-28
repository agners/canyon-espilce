package io.github.agners.espilce

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.agners.espilce.ble.BikeConnection
import io.github.agners.espilce.ble.BikeException
import io.github.agners.espilce.ble.BikeStatus
import io.github.agners.espilce.ble.Command
import io.github.agners.espilce.ble.CurrentHold
import io.github.agners.espilce.ble.PairingException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class Link { Idle, Searching, Pairing, Connected }

data class BikeState(
    /** False until the saved bike was read from storage, to avoid a flash of the setup screen. */
    val loaded: Boolean = false,
    val permitted: Boolean = false,
    val bluetoothOn: Boolean = false,
    /** The bike to connect to. */
    val address: String? = null,
    val link: Link = Link.Idle,
    /** For display: short gaps in the current are filled, see [CurrentHold]. */
    val status: BikeStatus? = null,
    val error: String? = null,
)

/** Something that needs the connection. It is dropped when nobody does, so that the bike can sleep. */
enum class Holder { App, Recording, Widget }

/** Owns the connection to the bike. There is one instance per process. */
@SuppressLint("MissingPermission")
class BikeRepository(
    private val context: Context,
    private val settings: Settings,
    private val history: BatteryHistory,
    private val scope: CoroutineScope,
) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java).adapter
    private val holders = MutableStateFlow(emptySet<Holder>())
    private val paused = MutableStateFlow(false)
    private val connection = MutableStateFlow<BikeConnection?>(null)

    /** Keeps the periodic status reads from interleaving with a sequence of light commands. */
    private val sequence = Mutex()

    /** Status and time of the last reading, and of the last one written to storage. */
    @Volatile
    private var lastRead: Pair<BikeStatus, Long>? = null

    @Volatile
    private var lastSaved: Pair<BikeStatus, Long>? = null

    private val currentHold = CurrentHold()

    private val _state = MutableStateFlow(
        BikeState(permitted = hasPermissions(), bluetoothOn = adapter?.isEnabled == true),
    )
    val state: StateFlow<BikeState> = _state.asStateFlow()

    init {
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) = refreshPreconditions()
            },
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED,
        )
        scope.launch {
            val address = settings.lastBike.first()
            if (address != null) {
                val last = settings.snapshot.first()
                withContext(Dispatchers.IO) {
                    history.open(address)
                    // Not in the history if the app was killed, or from before there was one.
                    if (last.battery != null && last.time != null &&
                        last.time > (history.points.value.lastOrNull()?.timeMs ?: 0)
                    ) {
                        history.add(BatteryPoint(last.time, last.battery))
                        history.flush()
                    }
                }
            }
            _state.update { it.copy(loaded = true, address = it.address ?: address) }
        }
        scope.launch { superviseConnection() }
        scope.launch { pollWhileVisible() }
    }

    private suspend fun superviseConnection() {
        // Going away for a moment (rotation, a dialog, the next widget tap) keeps the connection.
        val needed = holders.map { it.isNotEmpty() }.distinctUntilChanged().transformLatest {
            if (!it) delay(LINGER)
            emit(it)
        }
        combine(state, needed, paused) { state, need, pause ->
            state.address.takeIf { need && !pause && state.permitted && state.bluetoothOn }
        }.distinctUntilChanged().collectLatest { address ->
            if (address != null) stayConnected(address)
        }
    }

    private suspend fun stayConnected(address: String) {
        var failures = 0
        currentHold.reset()
        withContext(Dispatchers.IO) { history.open(address) }
        try {
            while (true) {
                _state.update { it.copy(link = Link.Searching) }
                val bike = BikeConnection(context, device(address)) { event ->
                    _state.update { it.copy(status = it.status?.withEvent(event)) }
                }
                try {
                    // A direct attempt is fast but gives up. If the bike is asleep or away,
                    // autoConnect picks it up whenever it comes back.
                    bike.open(autoConnect = failures >= 2) {
                        _state.update { it.copy(link = Link.Pairing) }
                    }
                    publish(bike.readStatus())
                    settings.setLastBike(address)
                    _state.update { it.copy(link = Link.Connected, error = null) }
                    connection.value = bike
                    failures = 0
                    Log.i(TAG, "Connected")
                    throw bike.awaitClosed()
                } catch (e: PairingException) {
                    Log.w(TAG, "Giving up", e)
                    _state.update { it.copy(error = e.message) }
                    paused.value = true
                    return
                } catch (e: BikeException) {
                    Log.w(TAG, "Attempt $failures ended", e)
                    failures++
                    // The bike tends to drop the link once right after pairing. Only a repeated
                    // failure is worth showing.
                    if (failures >= 2) _state.update { it.copy(error = e.message) }
                } finally {
                    connection.value = null
                    bike.close()
                    withContext(NonCancellable) {
                        saveLastRead()
                        withContext(Dispatchers.IO) { history.flush() }
                    }
                }
                delay(RETRY_DELAY)
            }
        } finally {
            _state.update { it.copy(link = Link.Idle) }
        }
    }

    private fun device(address: String): BluetoothDevice =
        checkNotNull(adapter).getRemoteDevice(address)

    private suspend fun pollWhileVisible() {
        combine(connection, holders) { bike, holders -> bike.takeIf { Holder.App in holders } }
            .distinctUntilChanged()
            .collectLatest { bike ->
                while (bike != null) {
                    delay(POLL_INTERVAL)
                    try {
                        readStatus()
                    } catch (e: BikeException) {
                        Log.w(TAG, "Status read failed", e)
                    }
                }
            }
    }

    private suspend fun saveLastRead() {
        val read = lastRead ?: return
        if (read == lastSaved) return
        lastSaved = read
        settings.saveSnapshot(read.first, read.second)
    }

    private suspend fun publish(status: BikeStatus) {
        val saved = lastSaved
        val now = System.currentTimeMillis()
        lastRead = status to now
        val shown = currentHold.fill(status, now)
        _state.update { it.copy(status = shown) }
        status.battery?.let { withContext(Dispatchers.IO) { history.add(BatteryPoint(now, it)) } }
        // The rest is saved when the connection ends. Once a minute covers a killed process.
        if (saved == null || saved.first.front != status.front || saved.first.rear != status.rear ||
            saved.first.battery != status.battery || now - saved.second >= SAVE_INTERVAL
        ) {
            saveLastRead()
        }
    }

    fun hold(holder: Holder) = holders.update { it + holder }
    fun release(holder: Holder) = holders.update { it - holder }

    fun refreshPreconditions() {
        _state.update { it.copy(permitted = hasPermissions(), bluetoothOn = adapter?.isEnabled == true) }
    }

    /** Connects to [address], or to the current bike again if null. */
    fun connect(address: String? = null) {
        _state.update {
            val target = address ?: it.address
            if (target == it.address) it.copy(error = null) else it.copy(address = target, status = null, error = null)
        }
        paused.value = false
    }

    /** Disconnects until [connect] is called, which opening the app does. */
    fun disconnect() {
        _state.update { it.copy(error = null) }
        paused.value = true
    }

    /** Forgets the bike in this app. The Bluetooth pairing stays. */
    suspend fun forget() {
        lastRead = null
        lastSaved = null
        _state.update { it.copy(address = null, status = null, error = null) }
        settings.setLastBike(null)
    }

    /** Reads the status over the open connection. Returned as measured, without filled gaps. */
    suspend fun readStatus(): BikeStatus = sequence.withLock {
        val bike = connection.value ?: throw BikeException("Not connected")
        // A read that is cut short would leave the GATT busy for whoever comes next.
        withContext(NonCancellable) { bike.readStatus().also { publish(it) } }
    }

    /** Switches the given lights and leaves those that are null alone. */
    suspend fun setLights(front: Boolean? = null, rear: Boolean? = null) = switchLights { front to rear }

    /** Any light on: both off. Otherwise: both on. */
    suspend fun togglePower() = switchLights { bike -> (!bike.readStatus().anyLight).let { it to it } }

    suspend fun toggleFront() = switchLights { bike -> (bike.readStatus().front != true) to null }
    suspend fun toggleRear() = switchLights { bike -> null to (bike.readStatus().rear != true) }

    /** Waits for a connection if there is none yet, as after a tap on the widget. */
    private suspend fun switchLights(target: suspend (BikeConnection) -> Pair<Boolean?, Boolean?>) {
        val bike = withTimeoutOrNull(COMMAND_CONNECT_TIMEOUT) { connection.filterNotNull().first() }
            ?: throw BikeException("The bike is out of range or asleep")
        sequence.withLock {
            withContext(NonCancellable) {
                val (front, rear) = target(bike)
                // Front first, then rear, as in the Canyon app.
                if (front != null) {
                    bike.send(Command.front(front))
                    _state.update { it.copy(status = it.status?.copy(front = front)) }
                }
                if (rear != null) {
                    bike.send(Command.rear(rear))
                    _state.update { it.copy(status = it.status?.copy(rear = rear)) }
                }
                delay(SETTLE)
                publish(bike.readStatus())
            }
        }
    }

    private fun hasPermissions() = PERMISSIONS.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val TAG = "BikeRepository"
        private const val LINGER = 4_000L
        private const val RETRY_DELAY = 1_000L
        private const val POLL_INTERVAL = 2_000L
        private const val SAVE_INTERVAL = 60_000L
        private const val SETTLE = 150L
        private const val COMMAND_CONNECT_TIMEOUT = 25_000L

        val PERMISSIONS = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    }
}
