package io.github.agners.espilce

import android.app.Application
import android.content.Context
import androidx.glance.appwidget.updateAll
import io.github.agners.espilce.recording.RideStore
import io.github.agners.espilce.widget.LightsWidget
import io.github.agners.espilce.widget.LightsWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class EspilceApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings by lazy { Settings(this) }
    val rides by lazy { RideStore(filesDir.resolve("rides")) }
    val battery by lazy {
        BatteryHistory(filesDir.resolve("battery")) {
            rides.list().flatMap { it.samples }
                .mapNotNull { sample -> sample.battery?.let { BatteryPoint(sample.timeMs, it) } }
        }
    }
    val bike by lazy { BikeRepository(this, settings, battery, scope) }

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            settings.snapshot.drop(1).collect { LightsWidget().updateAll(this@EspilceApp) }
        }
        scope.launch {
            bike.state.map { it.link == Link.Connected }.distinctUntilChanged().collect { connected ->
                if (connected) LightsWorker.clearFailure()
                LightsWidget().updateAll(this@EspilceApp)
            }
        }
    }
}

val Context.app: EspilceApp get() = applicationContext as EspilceApp
