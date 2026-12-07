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

/**
 * The app's single activity: it owns the [DictationController] and the
 * [ThemeController], seeds the first frame from a synchronous preferences read,
 * and hosts the Compose shell. All behaviour lives in the controller; this is
 * only the lifecycle and permission bridge.
 */
class MainActivity : ComponentActivity() {
    private lateinit var controller: DictationController
    private lateinit var theme: ThemeController

    /**
     * Applies the stored per-app language on Android 12 and below, where there
     * is no framework `LocaleManager`; Android 13+ handles it in the platform
     * and must not be overridden here.
     */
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
        // Android 15 enforces edge-to-edge for targetSdk 35+ (AOSP compat
        // change 309578419, Android 16 removes the opt-out); opting in below 35
        // keeps the shell's inset handling one path instead of a version
        // split. The bar icons follow the app's own scheme, which BlustrokeTheme
        // sets on every recomposition; auto here only covers the first frame.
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

    /**
     * Re-fires the launch extras while the activity stays on top, so an adb
     * `--ez autolisten true` / `--es sendchord …` / `--ez selftest true` no
     * longer needs a force-stop. Requires `singleTop` in the manifest.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        controller.handleIntent(intent)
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
