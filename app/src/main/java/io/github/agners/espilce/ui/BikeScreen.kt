package io.github.agners.espilce.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agners.espilce.BikeRepository
import io.github.agners.espilce.BikeState
import io.github.agners.espilce.EspilceApp
import io.github.agners.espilce.Link
import io.github.agners.espilce.R
import io.github.agners.espilce.Snapshot
import io.github.agners.espilce.ble.BikeException
import io.github.agners.espilce.ble.BikeStatus
import io.github.agners.espilce.ble.FoundBike
import io.github.agners.espilce.ble.scanForBikes
import io.github.agners.espilce.recording.RecordingService
import io.github.agners.espilce.widget.LightsWidgetReceiver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Height of everything below the hero at the default font size, including the gaps. */
private val CARDS_HEIGHT = 418.dp

private val INTERVALS = listOf(1, 2, 5, 10, 30, 60)

@Composable
fun BikeScreen(app: EspilceApp, snackbar: SnackbarHostState, onOpenBattery: () -> Unit) {
    val state by app.bike.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var sheet by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLargeEmphasized) },
                subtitle = {
                    Text(stringResource(R.string.app_subtitle), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                actions = {
                    if (state.loaded && state.address != null) StatusPill(state, onClick = { sheet = true })
                },
            )
        },
        // The navigation bar already covers the bottom.
        contentWindowInsets = WindowInsets.statusBars,
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            // Everything fits on one page of a normal phone. The hero takes what the cards leave over.
            val hero = (maxHeight - CARDS_HEIGHT * LocalDensity.current.fontScale).coerceIn(152.dp, 240.dp)
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                    .padding(horizontal = 16.dp).padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when {
                    !state.loaded -> Unit
                    !state.permitted -> PermissionPrompt(app.bike)
                    !state.bluetoothOn -> BluetoothPrompt()
                    state.address == null -> BikePicker(app.bike)
                    else -> Controls(app, state, hero, onOpenBattery) { error ->
                        scope.launch { snackbar.showSnackbar(error) }
                    }
                }
            }
        }
    }

    if (sheet) {
        BikeSheet(
            state = state,
            onDismiss = { sheet = false },
            onDisconnect = app.bike::disconnect,
            onConnect = { app.bike.connect() },
            onAddWidget = {
                scope.launch {
                    GlanceAppWidgetManager(app).requestPinGlanceAppWidget(LightsWidgetReceiver::class.java)
                }
            },
            onForget = {
                RecordingService.stop(app)
                scope.launch { app.bike.forget() }
            },
        )
    }
}

private fun statusText(state: BikeState): String = when {
    !state.bluetoothOn -> "Bluetooth off"
    else -> when (state.link) {
        Link.Idle -> "Not connected"
        Link.Searching -> "Searching…"
        Link.Pairing -> "Pairing…"
        Link.Connected -> "Connected"
    }
}

/** Shows the connection and opens everything that concerns it. */
@Composable
private fun StatusPill(state: BikeState, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val connected = state.link == Link.Connected
    val container by animateColorAsState(
        if (connected) colors.primaryContainer else colors.surfaceContainerHighest, label = "pill",
    )
    val content = if (connected) colors.onPrimaryContainer else colors.onSurfaceVariant
    Surface(
        onClick = onClick,
        modifier = Modifier.padding(end = 12.dp).semantics { role = Role.Button },
        shape = CircleShape,
        color = container,
        contentColor = content,
    ) {
        Row(
            Modifier.height(36.dp).padding(start = 14.dp, end = 8.dp),
            Arrangement.spacedBy(4.dp),
            Alignment.CenterVertically,
        ) {
            Text(statusText(state), style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1)
            Icon(painterResource(R.drawable.ic_expand), "Bike options", Modifier.size(20.dp))
        }
    }
}

@Composable
private fun BikeSheet(
    state: BikeState,
    onDismiss: () -> Unit,
    onDisconnect: () -> Unit,
    onConnect: () -> Unit,
    onAddWidget: () -> Unit,
    onForget: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    fun run(action: () -> Unit) {
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            onDismiss()
            action()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), Arrangement.spacedBy(2.dp)) {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 14.dp)) {
                Text("Your bike", style = MaterialTheme.typography.titleLargeEmphasized)
                Text(
                    listOfNotNull(statusText(state), state.address, state.status?.firmware?.let { "Firmware $it" })
                        .joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (state.link == Link.Idle) {
                SheetAction("Connect", R.drawable.ic_bluetooth, first = true) { run(onConnect) }
            } else {
                SheetAction("Disconnect", R.drawable.ic_bluetooth_off, first = true) { run(onDisconnect) }
            }
            SheetAction("Add widget to home screen", R.drawable.ic_widget) { run(onAddWidget) }
            SheetAction("Use another bike", R.drawable.ic_bike, last = true) { run(onForget) }
        }
    }
}

@Composable
private fun SheetAction(
    text: String,
    icon: Int,
    first: Boolean = false,
    last: Boolean = false,
    onClick: () -> Unit,
) {
    val top = if (first) 24.dp else 6.dp
    val bottom = if (last) 24.dp else 6.dp
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(top, top, bottom, bottom),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Row(
            Modifier.height(60.dp).padding(horizontal = 20.dp),
            Arrangement.spacedBy(16.dp),
            Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.primary)
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
    }
}

// Setup

@Composable
private fun Prompt(icon: Int, title: String, text: String, action: @Composable () -> Unit) {
    Spacer(Modifier.height(24.dp))
    Box(
        Modifier.size(144.dp).clip(MaterialShapes.Cookie9Sided.toShape())
            .background(MaterialTheme.colorScheme.primaryContainer),
        Alignment.Center,
    ) {
        Icon(painterResource(icon), null, Modifier.size(64.dp), MaterialTheme.colorScheme.onPrimaryContainer)
    }
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized)
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    action()
}

@Composable
private fun PermissionPrompt(bike: BikeRepository) {
    val context = LocalContext.current
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        denied = !it.values.all { granted -> granted }
        bike.refreshPreconditions()
    }
    Prompt(
        R.drawable.ic_bluetooth,
        "Allow Nearby devices",
        "The app talks to the bike over Bluetooth. It does not use your location or the internet.",
    ) {
        Button(onClick = { launcher.launch(BikeRepository.PERMISSIONS.toTypedArray()) }) { Text("Allow") }
        if (denied) {
            // Android stops asking after the second refusal.
            TextButton(
                onClick = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ),
                    )
                },
            ) { Text("Open app settings") }
        }
    }
}

@Composable
private fun BluetoothPrompt() {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    Prompt(R.drawable.ic_bluetooth, "Bluetooth is off", "Turn it on to reach your bike.") {
        Button(onClick = { launcher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }) { Text("Turn on") }
    }
}

@Composable
private fun BikePicker(bike: BikeRepository) {
    val context = LocalContext.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val found = remember { mutableStateMapOf<String, FoundBike>() }

    if (searching) {
        val scope = rememberCoroutineScope()
        LifecycleStartEffect(Unit) {
            val scan = scope.launch {
                try {
                    scanForBikes(context).collect { found[it.address] = it }
                } catch (e: BikeException) {
                    error = e.message
                    searching = false
                }
            }
            onStopOrDispose { scan.cancel() }
        }
    }

    Prompt(
        R.drawable.ic_bike,
        "Find your bike",
        "Wake the bike by riding a few meters or by plugging in the charger, and keep the phone close.",
    ) {
        if (searching) {
            LoadingIndicator(Modifier.size(56.dp))
        } else {
            Button(
                onClick = {
                    error = null
                    searching = true
                },
                contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
            ) {
                Icon(painterResource(R.drawable.ic_search), null)
                Spacer(Modifier.width(8.dp))
                Text("Search")
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    found.values.sortedByDescending { it.rssi }.forEach { candidate ->
        Card(
            onClick = { bike.connect(candidate.address) },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.largeIncreased,
            colors = CardDefaults.cardColors(MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_bike), null)
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text("Canyon ECLIPS", style = MaterialTheme.typography.titleMediumEmphasized)
                    Text(candidate.address, style = MaterialTheme.typography.bodyMedium)
                }
                candidate.battery?.let { Text("$it %", style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
    if (found.isNotEmpty()) PairingHint()
}

@Composable
private fun PairingHint() {
    Text(
        "The first time, Android asks for a PIN and waits only 30 seconds. Have it ready: the last six digits " +
            "of the ECLIPS serial number, on the frame and on the Quick Start Guide.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
    )
}

// Controls

@Composable
private fun Controls(
    app: EspilceApp,
    state: BikeState,
    hero: Dp,
    onOpenBattery: () -> Unit,
    onError: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var busy by remember { mutableStateOf(false) }
    // Only the battery level is still of interest without a connection.
    val status = state.status.takeIf { state.link == Link.Connected }
    val enabled = status != null && !busy
    val snapshot by app.settings.snapshot.collectAsStateWithLifecycle(Snapshot())

    fun switch(on: Boolean, action: suspend () -> Unit) {
        haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        busy = true
        scope.launch {
            try {
                action()
            } catch (e: BikeException) {
                onError(e.message ?: "The bike did not answer")
            } finally {
                busy = false
            }
        }
    }

    AnimatedContent(state.link == Link.Connected, label = "hero", contentAlignment = Alignment.Center) { connected ->
        Box(Modifier.fillMaxWidth().heightIn(min = hero), Alignment.Center) {
            if (connected) {
                PowerButton(status, hero, enabled) { on -> switch(on) { app.bike.setLights(on, on) } }
            } else {
                ConnectionStatus(app.bike, state)
            }
        }
    }

    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        LightCard(
            "Front", R.drawable.ic_front_light, status?.front, enabled,
            MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary, Modifier.weight(1f),
        ) { on -> switch(on) { app.bike.setLights(front = on) } }
        LightCard("Rear", R.drawable.ic_rear_light, status?.rear, enabled, RearRed, Color.White, Modifier.weight(1f)) { on ->
            switch(on) { app.bike.setLights(rear = on) }
        }
    }

    BatteryCard(status, snapshot, onOpenBattery)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        ValueCard("Speed", status?.speedKmh?.let { "$it km/h" } ?: "–", R.drawable.ic_speed, Modifier.weight(1f))
        ValueCard("Battery power", formatPower(status?.powerW), R.drawable.ic_bolt, Modifier.weight(1f))
    }
    RecordCard(app, connected = state.link == Link.Connected)
}

/** Takes the place of the power button until there is a connection. */
@Composable
private fun ConnectionStatus(bike: BikeRepository, state: BikeState) {
    val context = LocalContext.current
    Column(Modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        when (state.link) {
            Link.Pairing -> {
                LoadingIndicator(Modifier.size(88.dp))
                PairingHint()
            }
            Link.Idle -> {
                Text(
                    state.error ?: "Not connected",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = { bike.connect() },
                    contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
                ) { Text("Connect") }
            }
            else -> {
                LoadingIndicator(Modifier.size(if (state.error == null) 120.dp else 72.dp))
                if (state.error == null) {
                    Text("Looking for your bike…", style = MaterialTheme.typography.titleMedium)
                } else {
                    Text(
                        "No answer yet. The app connects once the bike is awake and in range. If you are next to " +
                            "it, remove “Canyon Power Supply” in the Bluetooth settings and pair again.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) {
                        Text("Bluetooth settings")
                    }
                }
            }
        }
    }
}

/** Morphs from a calm cookie to a burst of light. */
@Composable
private fun PowerButton(status: BikeStatus?, size: Dp, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    val on = status?.anyLight == true
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val progress by animateFloatAsState(if (on) 1f else 0f, motion.slowSpatialSpec(), label = "shape")
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, motion.fastSpatialSpec(), label = "scale")
    val container by animateColorAsState(
        if (on) colors.primary else colors.surfaceContainerHighest, motion.defaultEffectsSpec(), label = "container",
    )
    val content by animateColorAsState(
        if (on) colors.onPrimary else colors.onSurfaceVariant, motion.defaultEffectsSpec(), label = "content",
    )
    val morph = remember { Morph(MaterialShapes.Cookie9Sided, MaterialShapes.SoftBurst) }

    Box(
        Modifier.size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.6f
            }
            .clip(MaterialTheme.shapes.extraExtraLarge)
            .toggleable(on, interaction, indication = null, enabled = enabled, role = Role.Switch, onValueChange = onToggle)
            .semantics { contentDescription = "All lights" }
            .drawWithCache {
                val path = morph.toPath(progress.coerceIn(0f, 1f)).asComposePath()
                // The shapes are normalized to a square of size 1.
                path.transform(Matrix().apply { scale(this@drawWithCache.size.width, this@drawWithCache.size.height) })
                onDrawBehind { drawPath(path, container) }
            },
        Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_power), null, Modifier.size(size * 0.34f), content)
            Text(
                when {
                    status == null -> "–"
                    status.front == true && status.rear == true -> "Lights on"
                    status.front == true -> "Front on"
                    status.rear == true -> "Rear on"
                    else -> "Lights off"
                },
                color = content,
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
        }
    }
}

@Composable
private fun LightCard(
    name: String,
    icon: Int,
    on: Boolean?,
    enabled: Boolean,
    onColor: Color,
    onContent: Color,
    modifier: Modifier,
    onToggle: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val lit = on == true
    val container by animateColorAsState(
        if (lit) onColor else colors.surfaceContainerHighest, motion.defaultEffectsSpec(), label = "container",
    )
    val content by animateColorAsState(
        if (lit) onContent else colors.onSurfaceVariant, motion.defaultEffectsSpec(), label = "content",
    )
    val corner by animateFloatAsState(if (lit) 20f else 38f, motion.defaultSpatialSpec(), label = "corner")
    Surface(
        checked = lit,
        onCheckedChange = onToggle,
        modifier = modifier.height(76.dp).semantics { contentDescription = "$name light" },
        enabled = enabled,
        shape = RoundedCornerShape(corner.coerceAtLeast(0f).dp),
        color = container,
        contentColor = content,
    ) {
        Row(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(32.dp))
            Column {
                Text(name, style = MaterialTheme.typography.titleMediumEmphasized)
                Text(if (on == null) "–" else if (on) "On" else "Off", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** The card itself is the gauge: it fills from the left with the battery level. */
@Composable
private fun BatteryCard(status: BikeStatus?, last: Snapshot, onClick: () -> Unit) {
    val battery = status?.battery ?: last.battery
    val level by animateFloatAsState((battery ?: 0) / 100f, label = "battery")
    val fill = MaterialTheme.colorScheme.primaryContainer
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        // Drawn once per side of the edge, each in the color that is readable there. No single color is
        // readable on both: in a monochrome dark theme the fill is light and the rest of the card dark.
        BatteryContent(
            status, battery, last.time, MaterialTheme.colorScheme.onSurface,
            Modifier.drawWithContent { clipRect(left = size.width * level.coerceIn(0f, 1f)) { this@drawWithContent.drawContent() } },
        )
        BatteryContent(
            status, battery, last.time, MaterialTheme.colorScheme.onPrimaryContainer,
            Modifier.clearAndSetSemantics {}.drawWithContent {
                clipRect(right = size.width * level.coerceIn(0f, 1f)) {
                    drawRect(fill)
                    this@drawWithContent.drawContent()
                }
            },
        )
    }
}

@Composable
private fun BatteryContent(status: BikeStatus?, battery: Int?, readAt: Long?, color: Color, modifier: Modifier) {
    val (icon, charge) = when {
        status == null -> R.drawable.ic_battery to null
        status.charging == true -> R.drawable.ic_battery_charging to "Charging"
        status.full -> R.drawable.ic_battery to "Fully charged"
        status.charging == false -> R.drawable.ic_battery to "Not charging"
        status.asleep == true -> R.drawable.ic_battery_unknown to "Bike asleep, may be charging"
        else -> R.drawable.ic_battery_unknown to "Charging state unknown"
    }
    Column(modifier.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), color)
            Text(
                "Battery", Modifier.weight(1f).padding(start = 8.dp), color,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(battery?.let { "$it %" } ?: "–", color = color, style = MaterialTheme.typography.titleLargeEmphasized)
            Icon(painterResource(R.drawable.ic_chevron), "History", Modifier.padding(start = 4.dp).size(20.dp), color)
        }
        val details = listOfNotNull(
            readAt?.let { "Updated ${formatTime(LocalContext.current, it)}" }.takeIf { status == null },
            charge,
            status?.voltageMv?.let { formatVoltage(it) },
            status?.currentMa?.let { "$it mA".replace('-', '−') },
        )
        // Always there, so that the layout does not jump when the values arrive.
        Text(details.joinToString(" · ").ifEmpty { "–" }, color = color, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun ValueCard(label: String, value: String, icon: Int?, modifier: Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(painterResource(icon), null, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
                }
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            Text(value, style = MaterialTheme.typography.headlineSmallEmphasized, maxLines = 1)
        }
    }
}

@Composable
private fun RecordCard(app: EspilceApp, connected: Boolean) {
    val scope = rememberCoroutineScope()
    val recording by RecordingService.current.collectAsStateWithLifecycle()
    val interval by app.settings.intervalSeconds.collectAsStateWithLifecycle(5)
    val current = recording
    // The recording works without the notification, so the answer does not matter.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        RecordingService.start(app, interval)
    }

    Surface(
        Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (current == null) {
                        Text("Record ride", style = MaterialTheme.typography.titleMediumEmphasized)
                        Text(
                            "Speed and power",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        ElapsedTime(current.startedMs)
                    }
                }
                Button(
                    onClick = {
                        when {
                            current != null -> RecordingService.stop(app)
                            Build.VERSION.SDK_INT >= 33 -> notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else -> RecordingService.start(app, interval)
                        }
                    },
                    enabled = connected || current != null,
                    colors = if (current == null) {
                        ButtonDefaults.buttonColors()
                    } else {
                        ButtonDefaults.buttonColors(
                            MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer,
                        )
                    },
                ) {
                    Icon(
                        painterResource(if (current == null) R.drawable.ic_record else R.drawable.ic_stop), null,
                        Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (current == null) "Start" else "Stop")
                }
            }
            // The same height in both states, so that nothing moves when a recording starts.
            Box(Modifier.heightIn(min = 48.dp), Alignment.CenterStart) {
                if (current == null) {
                    IntervalPicker(interval) { scope.launch { app.settings.setIntervalSeconds(it) } }
                } else {
                    Text(
                        (if (current.samples == 1) "1 reading" else "${current.samples} readings") +
                            ", one every ${current.intervalSeconds} s" +
                            if (current.missed > 0) ", ${current.missed} missed" else "",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun ElapsedTime(startedMs: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    Text(
        formatDuration((now - startedMs).coerceAtLeast(0)),
        style = MaterialTheme.typography.headlineMediumEmphasized,
    )
}

@Composable
private fun IntervalPicker(selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        INTERVALS.forEachIndexed { index, seconds ->
            ToggleButton(
                checked = seconds == selected,
                onCheckedChange = { onSelect(seconds) },
                modifier = Modifier.weight(1f).semantics { contentDescription = "Every $seconds seconds" },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    INTERVALS.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
                contentPadding = PaddingValues(0.dp),
            ) { Text("$seconds s", maxLines = 1) }
        }
    }
}
