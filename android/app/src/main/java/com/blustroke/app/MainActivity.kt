package com.blustroke.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.blustroke.app.ui.BlustrokeApp
import com.blustroke.app.ui.BlustrokeTheme
import com.blustroke.app.ui.ThemeController

/**
 * The app's single activity: it owns the [DictationController] and the
 * [ThemeController], seeds the first frame from a synchronous preferences read,
 * and hosts the Compose shell. All behaviour lives in the controller; this is
 * only the lifecycle and permission bridge.
 */
class MainActivity : ComponentActivity() {

    private lateinit var controller: DictationController
    private lateinit var theme: ThemeController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        theme = ThemeController(this)
        controller = DictationController(this)
        setContent {
            BlustrokeTheme(theme) {
                BlustrokeApp(controller, theme)
            }
        }
        controller.refreshModel()
        controller.handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        controller.attach()
    }

    override fun onPause() {
        controller.detach()
        super.onPause()
    }

    override fun onDestroy() {
        controller.shutdown()
        super.onDestroy()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        controller.onRequestPermissionsResult(requestCode, grantResults)
    }
}
