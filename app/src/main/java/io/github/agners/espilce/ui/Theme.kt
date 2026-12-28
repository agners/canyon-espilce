package io.github.agners.espilce.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import java.util.Locale
import kotlin.math.abs

/** The rear light is red in every color scheme. */
val RearRed = Color(0xFFB3261E)

@Composable
fun EspilceTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    MaterialExpressiveTheme(
        colorScheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context),
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

fun formatPower(watts: Double?): String = when {
    watts == null -> "–"
    abs(watts) < 0.05 -> String.format(Locale.getDefault(), "%.1f W", 0.0)
    else -> String.format(Locale.getDefault(), "%+.1f W", watts).replace('-', '−')
}

fun formatVoltage(millivolts: Int): String = String.format(Locale.getDefault(), "%.2f V", millivolts / 1000f)

fun formatDuration(ms: Long): String {
    val seconds = ms / 1000
    return if (seconds >= 3600) {
        String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    } else {
        String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }
}

/** Always with the time, and with the date unless it is today. */
fun formatDateAndTime(context: Context, time: Long): String = DateUtils.formatDateTime(
    context, time,
    DateUtils.FORMAT_SHOW_TIME or if (DateUtils.isToday(time)) {
        0
    } else {
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
    },
)

/** Time for a reading from today, otherwise the date. */
fun formatTime(context: Context, time: Long): String = DateUtils.formatDateTime(
    context, time,
    if (DateUtils.isToday(time)) {
        DateUtils.FORMAT_SHOW_TIME
    } else {
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_NO_YEAR
    },
)
