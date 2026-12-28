package io.github.agners.espilce.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.agners.espilce.Holder
import io.github.agners.espilce.MainActivity
import io.github.agners.espilce.R
import io.github.agners.espilce.app
import io.github.agners.espilce.ble.BikeException
import io.github.agners.espilce.ble.BikeStatus
import io.github.agners.espilce.ui.formatPower
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class Recording(
    val startedMs: Long,
    val intervalSeconds: Int,
    val samples: Int = 0,
    /** Readings that were skipped because the bike was not reachable. */
    val missed: Int = 0,
)

/** Records while the app is closed or the screen is off. */
class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
        } else if (job == null) {
            val interval = intent?.getIntExtra(EXTRA_INTERVAL, 5) ?: 5
            try {
                ServiceCompat.startForeground(
                    this, NOTIFICATION_ID, notification(null),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                )
            } catch (e: RuntimeException) {
                // The Bluetooth permission was revoked, or the app is no longer in the foreground.
                Log.e(TAG, "Could not start recording", e)
                stopSelf()
                return START_NOT_STICKY
            }
            start(interval)
        }
        return START_NOT_STICKY
    }

    private fun start(intervalSeconds: Int) {
        app.bike.hold(Holder.Recording)
        // Without it the readings stop as soon as the phone sleeps in a pocket.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "espilce:recording")
            .apply { acquire(MAX_DURATION_MS) }
        _current.value = Recording(System.currentTimeMillis(), intervalSeconds)
        job = scope.launch { record(intervalSeconds * 1000L) }
    }

    private suspend fun record(intervalMs: Long) {
        val file = app.rides.create()
        val end = SystemClock.elapsedRealtime() + MAX_DURATION_MS
        var next = SystemClock.elapsedRealtime()
        while (next < end) {
            val status = try {
                app.bike.readStatus()
            } catch (e: BikeException) {
                Log.w(TAG, "Missed a reading", e)
                null
            }
            if (status != null) app.rides.append(file, status)
            _current.value = _current.value?.let {
                if (status != null) it.copy(samples = it.samples + 1) else it.copy(missed = it.missed + 1)
            }
            val shown = if (status == null) null else app.bike.state.value.status
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(shown))
            next = maxOf(next + intervalMs, SystemClock.elapsedRealtime())
            delay(next - SystemClock.elapsedRealtime())
        }
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (job != null) {
            app.bike.release(Holder.Recording)
            _current.value = null
        }
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private fun notification(status: BikeStatus?): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, RecordingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = if (status == null) {
            "Waiting for the bike"
        } else {
            "${status.speedKmh ?: "–"} km/h · ${formatPower(status.powerW)}"
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Recording ride")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(true)
            .setWhen(_current.value?.startedMs ?: System.currentTimeMillis())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.ic_stop, "Stop", stop)
            .build()
    }

    companion object {
        private const val TAG = "RecordingService"
        private const val CHANNEL = "recording"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "stop"
        private const val EXTRA_INTERVAL = "interval"

        /** Ends a recording that was forgotten. */
        private const val MAX_DURATION_MS = 24 * 60 * 60 * 1000L

        private val _current = MutableStateFlow<Recording?>(null)

        /** The recording in progress, or null. */
        val current: StateFlow<Recording?> = _current.asStateFlow()

        fun start(context: Context, intervalSeconds: Int) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, RecordingService::class.java).putExtra(EXTRA_INTERVAL, intervalSeconds),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RecordingService::class.java))
        }
    }
}
