package com.blustroke.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.blustroke.app.ui.BlustrokeApp
import com.blustroke.app.ui.BlustrokeTheme
import com.blustroke.app.ui.ThemeController
import com.blustroke.app.ui.settings.LanguagePrefs
import java.util.Locale

/** The app's single activity: it owns the [DictationController] and [ThemeController] and hosts the Compose shell. */
class MainActivity : ComponentActivity() {
    private lateinit var controller: DictationController
    private lateinit var theme: ThemeController

    override fun attachBaseContext(newBase: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val tag = LanguagePrefs(newBase).load()
            if (tag.isNotEmpty()) {
                val locale = Locale.forLanguageTag(tag)
                val configuration = Configuration(newBase.resources.configuration)
                configuration.setLocale(locale)
                configuration.setLocales(LocaleList(locale))
                super.attachBaseContext(newBase.createConfigurationContext(configuration))
                return
            }
        }
        super.attachBaseContext(newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        theme = ThemeController(this)
        controller = DictationController(this)
        setContent {
            BlustrokeTheme(theme) {
                BlustrokeApp(controller, theme)
            }
        }
        controller.refreshModel()
        controller.handleDebugIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        controller.attach()
    }

    override fun onPause() {
        controller.detach()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        controller.handleDebugIntent(intent)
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
