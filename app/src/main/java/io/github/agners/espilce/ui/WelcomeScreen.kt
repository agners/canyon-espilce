package io.github.agners.espilce.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.agners.espilce.R

/** What to expect from the app. Shown on every start until the user opts out. */
@Composable
fun WelcomeScreen(onContinue: (dontShowAgain: Boolean) -> Unit) {
    var dontShowAgain by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        bottomBar = {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 16.dp),
                Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
                        .toggleable(dontShowAgain, role = Role.Checkbox) { dontShowAgain = it }
                        .heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    Arrangement.spacedBy(12.dp),
                    Alignment.CenterVertically,
                ) {
                    Checkbox(dontShowAgain, onCheckedChange = null)
                    Text("Don't show again", style = MaterialTheme.typography.bodyLarge)
                }
                Button(onClick = { onContinue(dontShowAgain) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text("Continue", style = MaterialTheme.typography.titleMedium)
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Before you start", Modifier.padding(start = 8.dp, bottom = 12.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineLargeEmphasized,
            )
            Note(
                R.drawable.ic_bike, "Unofficial app",
                "ESPILCE is an independent project, provided on a best-effort basis and without any warranty. " +
                    "It is not affiliated with, endorsed or supported by Canyon Bicycles.",
            )
            Note(
                R.drawable.ic_speed, "Values can be wrong",
                "The app shows data that the bike's firmware seems to provide for engineering rather than for riders. " +
                    "Its accuracy varies greatly. Speed is especially unreliable and can be far off. " +
                    "Take battery level, voltage, current and power as rough indications too.",
            )
            Note(
                R.drawable.ic_front_light, "Check your lights",
                "Do not rely on the app for your safety. Look at the bike itself to make sure that the lights are on.",
            )
        }
    }
}

@Composable
private fun Note(icon: Int, title: String, text: String) {
    Surface(
        Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge,
    ) {
        Row(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp)) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), MaterialTheme.colorScheme.primary)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
