package io.github.panizzutti.pitstop

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.panizzutti.pitstop.ui.*

class MainActivity : ComponentActivity() {
    private val ui by
        viewModels<GarageUi> {
            viewModelFactory {
                initializer { GarageUi(this@MainActivity.application as GarageApp) }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android applies this only to a visible window. The lock button still works.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Ink.toArgb()),
        )
        if (savedInstanceState == null) destination(intent)
        setContent { PitStopTheme { GarageRoot(ui) } }
    }

    private var startedBefore = false

    override fun onStart() {
        super.onStart()
        ui.updates.onOpen()
        if (startedBefore || ui.photoVisit == 0) ui.app.adapters.onOpen()
        ui.photoVisit++
        if (startedBefore) ui.reviewOnOpen = true
        startedBefore = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        destination(intent)
    }

    private fun destination(intent: Intent) {
        if (intent.action == "WATCH") ui.reviewOnOpen = true
        if (intent.action == "TRIP") {
            ui.demo(false)
            ui.go(Page.TRIP)
        } else if (intent.action == "OBD" || intent.action == "WATCH") {
            ui.demo(false)
            if (intent.action == "OBD") ui.switch(Page.OBD) else ui.go(Page.WATCH)
        }
    }
}
