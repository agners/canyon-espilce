package io.github.agners.espilce.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agners.espilce.EspilceApp
import io.github.agners.espilce.R
import kotlinx.coroutines.launch

private enum class Tab(val label: String, val icon: Int) {
    Bike("Bike", R.drawable.ic_bike),
    Rides("Rides", R.drawable.ic_timeline),
}

@Composable
fun EspilceUi(app: EspilceApp) {
    var welcomed by rememberSaveable { mutableStateOf(false) }
    // Null until it was read from storage, to avoid a flash of the wrong screen.
    val showWelcome by app.settings.showWelcome.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    when {
        welcomed || showWelcome == false -> MainScreen(app)
        showWelcome == true -> WelcomeScreen { dontShowAgain ->
            welcomed = true
            if (dontShowAgain) scope.launch { app.settings.hideWelcome() }
        }
        else -> Surface(Modifier.fillMaxSize()) {}
    }
}

@Composable
private fun MainScreen(app: EspilceApp) {
    var tab by rememberSaveable { mutableStateOf(Tab.Bike) }
    var openRide by rememberSaveable { mutableStateOf<String?>(null) }
    var openBattery by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    BackHandler(tab == Tab.Rides || openBattery) {
        when {
            openBattery -> openBattery = false
            openRide != null -> openRide = null
            else -> tab = Tab.Bike
        }
    }

    Scaffold(
        bottomBar = {
            ShortNavigationBar {
                Tab.entries.forEach {
                    ShortNavigationBarItem(
                        selected = tab == it,
                        onClick = {
                            openRide = null
                            openBattery = false
                            tab = it
                        },
                        icon = { Icon(painterResource(it.icon), null) },
                        label = { Text(it.label) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        AnimatedContent(
            Triple(tab, openRide, openBattery), Modifier.fillMaxSize().padding(padding), label = "screen",
        ) { (tab, ride, battery) ->
            when {
                battery -> BatteryScreen(app, onBack = { openBattery = false })
                tab == Tab.Bike -> BikeScreen(app, snackbar, onOpenBattery = { openBattery = true })
                ride != null -> RideScreen(app, ride, onBack = { openRide = null })
                else -> RidesScreen(app, onOpen = { openRide = it })
            }
        }
    }
}
