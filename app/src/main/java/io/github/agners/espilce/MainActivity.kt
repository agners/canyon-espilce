package io.github.agners.espilce

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.agners.espilce.ui.EspilceTheme
import io.github.agners.espilce.ui.EspilceUi

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { EspilceTheme { EspilceUi(app) } }
    }

    override fun onStart() {
        super.onStart()
        app.bike.refreshPreconditions()
        if (visible++ == 0 && !rotating) app.bike.connect()
        rotating = false
        app.bike.hold(Holder.App)
    }

    override fun onStop() {
        rotating = isChangingConfigurations
        if (--visible == 0) app.bike.release(Holder.App)
        super.onStop()
    }

    private companion object {
        /** A new instance can start before the old one stops, so the last one releases the bike. */
        var visible = 0

        /** Rotating the phone must not undo a manual disconnect. */
        var rotating = false
    }
}
