package io.github.agners.espilce.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.agners.espilce.Holder
import io.github.agners.espilce.app
import io.github.agners.espilce.ble.BikeException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Tap { Power, Front, Rear }

/** Runs a tap on the widget. Connecting can take longer than a broadcast receiver may run. */
class LightsWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val tap = Tap.valueOf(inputData.getString(TAP) ?: return Result.failure())
        val bike = applicationContext.app.bike
        _failure.value = null
        _running.update { it + tap }
        LightsWidget().updateAll(applicationContext)
        bike.refreshPreconditions()
        // Undoes a manual disconnect in the app: this tap asks for the bike.
        bike.connect()
        bike.hold(Holder.Widget)
        try {
            when (tap) {
                Tap.Power -> bike.togglePower()
                Tap.Front -> bike.toggleFront()
                Tap.Rear -> bike.toggleRear()
            }
        } catch (_: BikeException) {
            _failure.value = tap
            // Outside of this worker, which would otherwise block the next tap on the same button.
            applicationContext.app.scope.launch {
                delay(FAILURE_SHOWN_MS)
                if (_failure.compareAndSet(tap, null)) LightsWidget().updateAll(applicationContext)
            }
        } finally {
            _running.update { it - tap }
            if (_running.value.isEmpty()) bike.release(Holder.Widget)
            LightsWidget().updateAll(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val TAP = "tap"
        private const val FAILURE_SHOWN_MS = 8_000L
        private val _running = MutableStateFlow(emptySet<Tap>())
        private val _failure = MutableStateFlow<Tap?>(null)

        val running: StateFlow<Set<Tap>> = _running.asStateFlow()

        /** The last tap, if it did not get through. */
        val failure: StateFlow<Tap?> = _failure.asStateFlow()

        fun clearFailure() {
            _failure.value = null
        }

        /** Ignores a second tap on the same button while the first is still being worked on. */
        fun enqueue(context: Context, tap: Tap) {
            val request = OneTimeWorkRequestBuilder<LightsWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(workDataOf(TAP to tap.name))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("widget-$tap", ExistingWorkPolicy.KEEP, request)
        }
    }
}
