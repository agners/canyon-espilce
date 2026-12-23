package io.github.agners.espilce.ui

import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agners.espilce.EspilceApp
import io.github.agners.espilce.R
import io.github.agners.espilce.recording.RecordingService
import io.github.agners.espilce.recording.Ride
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun speed(value: Number?): String = when (value) {
    null -> "–"
    is Double -> String.format(Locale.getDefault(), "%.1f km/h", value)
    else -> "$value km/h"
}

@Composable
private fun startTime(ride: Ride): String = DateUtils.formatDateTime(
    LocalContext.current,
    ride.startMs,
    DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME,
)

@Composable
fun RidesScreen(app: EspilceApp, onOpen: (String) -> Unit) {
    val recording by RecordingService.current.collectAsStateWithLifecycle()
    // Reloads when a recording starts or stops.
    val rides by produceState<List<Ride>?>(null, recording == null) {
        value = withContext(Dispatchers.IO) { app.rides.list() }
    }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("Rides") },
                subtitle = {
                    Text(
                        when (val count = rides?.size) {
                            null -> ""
                            0 -> "Start a recording on the Bike tab"
                            1 -> "1 recording"
                            else -> "$count recordings"
                        },
                    )
                },
                scrollBehavior = scrollBehavior,
            )
        },
        // The navigation bar already covers the bottom.
        contentWindowInsets = WindowInsets.statusBars,
    ) { padding ->
        val list = rides.orEmpty()
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(list, key = { _, ride -> ride.name }) { index, ride ->
                val top = if (index == 0) 28.dp else 6.dp
                val bottom = if (index == list.lastIndex) 28.dp else 6.dp
                Card(
                    onClick = { onOpen(ride.name) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(top, top, bottom, bottom),
                    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(startTime(ride), style = MaterialTheme.typography.titleMediumEmphasized)
                            Text(
                                "${formatDuration(ride.durationMs)} · ${speed(ride.averageSpeed)} average",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Icon(painterResource(R.drawable.ic_chevron), null)
                    }
                }
            }
        }
    }
}

@Composable
fun RideScreen(app: EspilceApp, name: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val recording by RecordingService.current.collectAsStateWithLifecycle()
    // Follows a recording that is still running.
    val ride by produceState<Ride?>(null, name, recording?.samples) {
        value = withContext(Dispatchers.IO) { app.rides.list().find { it.name == name } }
    }
    var confirmDelete by remember { mutableStateOf(false) }
    val current = ride

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(current?.let { startTime(it) }.orEmpty()) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Back") }
                },
                actions = {
                    if (current != null) {
                        IconButton(
                            onClick = {
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", current.file)
                                val send = Intent(Intent.ACTION_SEND).setType("text/csv")
                                    .putExtra(Intent.EXTRA_STREAM, uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                context.startActivity(Intent.createChooser(send, null))
                            },
                        ) { Icon(painterResource(R.drawable.ic_share), "Share as CSV") }
                        // The newest file is being written to during a recording.
                        val inUse = recording != null && current.startMs >= recording!!.startedMs
                        IconButton(onClick = { confirmDelete = true }, enabled = !inUse) {
                            Icon(painterResource(R.drawable.ic_delete), "Delete")
                        }
                    }
                },
            )
        },
        // The navigation bar already covers the bottom.
        contentWindowInsets = WindowInsets.statusBars,
    ) { padding ->
        if (current != null) {
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                    ValueCard("Duration", formatDuration(current.durationMs), null, Modifier.weight(1f))
                    ValueCard("Average power", formatPower(current.averagePower), null, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                    ValueCard("Average speed", speed(current.averageSpeed), null, Modifier.weight(1f))
                    ValueCard("Top speed", speed(current.maxSpeed), null, Modifier.weight(1f))
                }
                RideChart(
                    "Speed", "", current, MaterialTheme.colorScheme.primary, { it.speedKmh?.toFloat() },
                ) { speed(it.toInt()) }
                RideChart(
                    "Battery power", "Above zero the battery charges, below it drains.", current,
                    MaterialTheme.colorScheme.tertiary, { it.powerW?.toFloat() },
                ) { formatPower(it.toDouble()) }
            }
        }
    }

    if (confirmDelete && current != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(painterResource(R.drawable.ic_delete), null) },
            title = { Text("Delete this ride?") },
            text = { Text("The recording is removed from this phone. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        app.rides.delete(current)
                        onBack()
                    },
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
