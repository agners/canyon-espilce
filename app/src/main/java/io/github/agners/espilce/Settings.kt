package io.github.agners.espilce

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.agners.espilce.ble.BikeStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

/** What the widget shows while there is no connection. */
data class Snapshot(
    val paired: Boolean = false,
    val front: Boolean? = null,
    val rear: Boolean? = null,
    val battery: Int? = null,
    val time: Long? = null,
)

class Settings(context: Context) {
    private val store = context.dataStore

    /** Address of the last bike that was connected successfully. */
    val lastBike: Flow<String?> = store.data.map { it[BIKE] }.distinctUntilChanged()

    val intervalSeconds: Flow<Int> = store.data.map { it[INTERVAL] ?: 5 }.distinctUntilChanged()

    /** Whether to show the notes about the app on the next start. */
    val showWelcome: Flow<Boolean> = store.data.map { it[HIDE_WELCOME] != true }.distinctUntilChanged()

    val snapshot: Flow<Snapshot> = store.data.map {
        Snapshot(it[BIKE] != null, it[FRONT], it[REAR], it[BATTERY], it[TIME])
    }.distinctUntilChanged()

    suspend fun setLastBike(address: String?) {
        store.edit {
            if (address == null) {
                listOf(BIKE, FRONT, REAR, BATTERY, TIME).forEach { key -> it.remove(key) }
            } else {
                it[BIKE] = address
            }
        }
    }

    suspend fun setIntervalSeconds(seconds: Int) {
        store.edit { it[INTERVAL] = seconds }
    }

    suspend fun hideWelcome() {
        store.edit { it[HIDE_WELCOME] = true }
    }

    suspend fun saveSnapshot(status: BikeStatus, time: Long) {
        store.edit { prefs ->
            status.front?.let { prefs[FRONT] = it } ?: prefs.remove(FRONT)
            status.rear?.let { prefs[REAR] = it } ?: prefs.remove(REAR)
            status.battery?.let { prefs[BATTERY] = it } ?: prefs.remove(BATTERY)
            prefs[TIME] = time
        }
    }

    private companion object {
        val BIKE = stringPreferencesKey("bike")
        val INTERVAL = intPreferencesKey("interval")
        val HIDE_WELCOME = booleanPreferencesKey("hide_welcome")
        val FRONT = booleanPreferencesKey("front")
        val REAR = booleanPreferencesKey("rear")
        val BATTERY = intPreferencesKey("battery")
        val TIME = longPreferencesKey("time")
    }
}
