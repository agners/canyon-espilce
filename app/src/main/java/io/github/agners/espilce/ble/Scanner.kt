package io.github.agners.espilce.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class FoundBike(val address: String, val rssi: Int, val battery: Int?)

/** Emits every sighting of a bike until the collector stops. */
@SuppressLint("MissingPermission")
fun scanForBikes(context: Context): Flow<FoundBike> = callbackFlow {
    val scanner = context.getSystemService(BluetoothManager::class.java).adapter?.bluetoothLeScanner
        ?: throw BikeException("Bluetooth is off")
    val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val data = result.scanRecord?.getManufacturerSpecificData(Protocol.MANUFACTURER_ID)
            trySend(FoundBike(result.device.address, result.rssi, Protocol.batteryFromAdvertisement(data)))
        }

        override fun onScanFailed(errorCode: Int) {
            close(BikeException("The Bluetooth search failed (code $errorCode)"))
        }
    }
    val filters = listOf(ScanFilter.Builder().setDeviceName(Protocol.LOCAL_NAME).build())
    val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
    scanner.startScan(filters, settings, callback)
    awaitClose { scanner.stopScan(callback) }
}
