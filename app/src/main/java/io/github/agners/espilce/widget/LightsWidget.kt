package io.github.agners.espilce.widget

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import io.github.agners.espilce.BikeState
import io.github.agners.espilce.Link
import io.github.agners.espilce.MainActivity
import io.github.agners.espilce.R
import io.github.agners.espilce.Snapshot
import io.github.agners.espilce.app
import io.github.agners.espilce.ui.RearRed
import io.github.agners.espilce.ui.formatTime
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class LightsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = LightsWidget()
}

/** From this width on the text has room for more than the bare minimum. */
private val MEDIUM = 210.dp

/** From this width on there is room for all three buttons in one row. */
private val WIDE = 300.dp

/** From this height on, with at least [MEDIUM] width, there is a second row. */
private val TALL = 130.dp

private val PADDING = 8.dp
private val GAP = 8.dp
private val BUTTON = 52.dp

/**
 * Battery and power button, with front and rear light if there is room.
 *
 * Whether a light is on is only known while connected. Otherwise the widget shows the battery level with
 * the time of the last reading, and neutral buttons.
 */
class LightsWidget : GlanceAppWidget() {
    /** The battery card needs its own width to know where the filled part ends. */
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val settings = context.app.settings
        val bike = context.app.bike.state
        val initial = settings.snapshot.first()
        val initialLights = liveLights(bike.value)
        val lightsFlow = bike.map(::liveLights).distinctUntilChanged()
        provideContent {
            val snapshot by settings.snapshot.collectAsState(initial)
            val lights by lightsFlow.collectAsState(initialLights)
            val running by LightsWorker.running.collectAsState()
            val failure by LightsWorker.failure.collectAsState()
            GlanceTheme {
                if (snapshot.paired) Content(snapshot, lights, running, failure) else Setup()
            }
        }
    }
}

private data class Lights(val front: Boolean, val rear: Boolean)

/** Null unless connected. */
private fun liveLights(state: BikeState): Lights? =
    state.status?.takeIf { state.link == Link.Connected }?.let { Lights(it.front == true, it.rear == true) }

@Composable
private fun frame(): GlanceModifier = GlanceModifier.fillMaxSize().appWidgetBackground()
    .background(GlanceTheme.colors.widgetBackground).cornerRadius(28.dp)
    .clickable(actionStartActivity<MainActivity>())

@Composable
private fun Setup() {
    Row(frame().padding(16.dp), Alignment.CenterHorizontally, Alignment.CenterVertically) {
        Icon(R.drawable.ic_bike, GlanceTheme.colors.primary)
        Spacer(GlanceModifier.width(10.dp))
        Text("Set up your bike", style = TextStyle(GlanceTheme.colors.onSurface, 14.sp, FontWeight.Medium))
    }
}

@Composable
private fun Content(snapshot: Snapshot, lights: Lights?, running: Set<Tap>, failure: Tap?) {
    val size = LocalSize.current
    val colors = GlanceTheme.colors
    val line = statusLine(snapshot, lights, running, failure)
    // The battery card draws its texts twice, so a screen reader gets them from here instead.
    val frame = frame().padding(PADDING).semantics { contentDescription = "Battery ${percent(snapshot)}, $line" }
    val power = @Composable {
        RoundButton(
            Tap.Power, R.drawable.ic_power, "All lights", lights?.let { it.front || it.rear },
            // Stands out in either state: this is the button most taps are for.
            idle = colors.tertiaryContainer, onIdle = colors.onTertiaryContainer, running,
        )
    }
    if (size.height >= TALL && size.width >= MEDIUM) {
        Column(frame) {
            Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                BatteryCard(snapshot, line, size.width - PADDING * 2 - GAP - BUTTON, if (size.height >= 170.dp) 34 else 24)
                Spacer(GlanceModifier.width(GAP))
                power()
            }
            Spacer(GlanceModifier.height(GAP))
            Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                WideButton(Tap.Front, "Front", lights?.front, running, GlanceModifier.defaultWeight())
                Spacer(GlanceModifier.width(GAP))
                WideButton(Tap.Rear, "Rear", lights?.rear, running, GlanceModifier.defaultWeight())
            }
        }
    } else {
        val wide = size.width >= WIDE
        val buttons = if (wide) 3 else 1
        Row(frame, verticalAlignment = Alignment.CenterVertically) {
            BatteryCard(
                snapshot, line, size.width - PADDING * 2 - (GAP + BUTTON) * buttons, if (size.width >= MEDIUM) 24 else 20,
            )
            Spacer(GlanceModifier.width(GAP))
            if (wide) {
                RoundButton(
                    Tap.Front, R.drawable.ic_front_light, "Front light", lights?.front,
                    colors.secondaryContainer, colors.onSecondaryContainer, running,
                )
                Spacer(GlanceModifier.width(GAP))
                RoundButton(
                    Tap.Rear, R.drawable.ic_rear_light, "Rear light", lights?.rear,
                    colors.secondaryContainer, colors.onSecondaryContainer, running,
                )
                Spacer(GlanceModifier.width(GAP))
            }
            power()
        }
    }
}

private fun percent(snapshot: Snapshot) = snapshot.battery?.let { "$it %" } ?: "–"

@Composable
private fun statusLine(snapshot: Snapshot, lights: Lights?, running: Set<Tap>, failure: Tap?): String {
    val narrow = LocalSize.current.width < MEDIUM
    val updated = snapshot.time?.let { formatTime(LocalContext.current, it) }
    return when {
        running.isNotEmpty() && lights == null -> if (narrow) "Wait…" else "Connecting…"
        failure != null -> if (narrow) "No reply" else "Not reachable"
        lights != null -> when {
            lights.front && lights.rear -> "Lights on"
            lights.front -> "Front on"
            lights.rear -> "Rear on"
            else -> "Lights off"
        }
        updated == null -> "No reading"
        narrow -> updated
        else -> "Updated $updated"
    }
}

/**
 * Fills from the left with the battery level, like the card in the app. The texts are there once per side
 * of the edge, each in the color that is readable there. The filled part cuts off its copy.
 */
@Composable
private fun BatteryCard(snapshot: Snapshot, line: String, width: Dp, textSize: Int) {
    Box(
        GlanceModifier.width(width).fillMaxHeight().background(R.color.widget_battery_rest).cornerRadius(20.dp),
        Alignment.CenterStart,
    ) {
        BatteryText(snapshot, line, width, textSize, R.color.widget_battery_on_rest)
        Box(
            GlanceModifier.width(width * ((snapshot.battery ?: 0) / 100f)).fillMaxHeight()
                .background(R.color.widget_battery_fill),
            Alignment.CenterStart,
        ) { BatteryText(snapshot, line, width, textSize, R.color.widget_battery_on_fill) }
    }
}

@SuppressLint("RestrictedApi") // Glance has no public way to give a text a color that follows the system theme.
@Composable
private fun BatteryText(snapshot: Snapshot, line: String, width: Dp, textSize: Int, @ColorRes colorRes: Int) {
    val color = ColorProvider(colorRes)
    val padding = if (LocalSize.current.width < MEDIUM) 10.dp else 16.dp
    Column(
        GlanceModifier.width(width).fillMaxHeight().padding(horizontal = padding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(percent(snapshot), maxLines = 1, style = TextStyle(color, textSize.sp, FontWeight.Bold))
        Text(line, maxLines = 1, style = TextStyle(color, 12.sp, FontWeight.Medium))
    }
}

private fun description(name: String, on: Boolean?) = when (on) {
    true -> "$name, on"
    false -> "$name, off"
    null -> "Switch ${name.replaceFirstChar(Char::lowercase)}"
}

private fun tapAction(tap: Tap) = actionRunCallback<TapAction>(actionParametersOf(TapAction.TAP to tap.name))

@Composable
private fun onColors(tap: Tap): Pair<ColorProvider, ColorProvider> = when (tap) {
    Tap.Rear -> ColorProvider(RearRed) to ColorProvider(Color.White)
    else -> GlanceTheme.colors.primary to GlanceTheme.colors.onPrimary
}

/** Round, or a cookie for the power button. */
@Composable
private fun RoundButton(
    tap: Tap,
    @DrawableRes icon: Int,
    name: String,
    on: Boolean?,
    idle: ColorProvider,
    onIdle: ColorProvider,
    running: Set<Tap>,
) {
    val (background, foreground) = if (on == true) onColors(tap) else idle to onIdle
    val shape = if (tap == Tap.Power) {
        GlanceModifier.background(ImageProvider(R.drawable.widget_cookie), colorFilter = ColorFilter.tint(background))
    } else {
        GlanceModifier.background(background)
    }
    Box(
        GlanceModifier.size(BUTTON).then(shape).cornerRadius(BUTTON / 2)
            .semantics { contentDescription = description(name, on) }
            .clickable(tapAction(tap)),
        Alignment.Center,
    ) { IconOrProgress(icon, foreground, tap in running) }
}

@Composable
private fun WideButton(tap: Tap, name: String, on: Boolean?, running: Set<Tap>, modifier: GlanceModifier) {
    val (background, foreground) = if (on == true) {
        onColors(tap)
    } else {
        GlanceTheme.colors.secondaryContainer to GlanceTheme.colors.onSecondaryContainer
    }
    Row(
        modifier.fillMaxHeight().background(background).cornerRadius(if (on == true) 16.dp else 24.dp)
            .semantics { contentDescription = description("$name light", on) }
            .clickable(tapAction(tap)),
        Alignment.CenterHorizontally,
        Alignment.CenterVertically,
    ) {
        IconOrProgress(
            if (tap == Tap.Front) R.drawable.ic_front_light else R.drawable.ic_rear_light, foreground, tap in running,
        )
        Spacer(GlanceModifier.width(8.dp))
        Text(name, maxLines = 1, style = TextStyle(foreground, 14.sp, FontWeight.Medium))
    }
}

@Composable
private fun IconOrProgress(@DrawableRes icon: Int, color: ColorProvider, busy: Boolean) {
    if (busy) CircularProgressIndicator(GlanceModifier.size(24.dp), color) else Icon(icon, color)
}

@Composable
private fun Icon(@DrawableRes icon: Int, color: ColorProvider) {
    Image(ImageProvider(icon), null, GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(color))
}

class TapAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        LightsWorker.enqueue(context, Tap.valueOf(parameters[TAP] ?: return))
    }

    companion object {
        val TAP = ActionParameters.Key<String>("tap")
    }
}
