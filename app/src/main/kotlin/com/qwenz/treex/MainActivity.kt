package com.qwenz.treex

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qwenz.treex.ops.Hub
import com.qwenz.treex.ui.PermissionScreen
import com.qwenz.treex.ui.TreexApp
import com.qwenz.treex.ui.TreexTheme
import com.qwenz.treex.ui.places
import kotlinx.coroutines.delay

open class MainActivity : ComponentActivity() {
    protected val model: AppModel by viewModels()
    private var allowed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val dark = when (model.appearance) {
                Appearance.System -> isSystemInDarkTheme()
                Appearance.Light -> false
                Appearance.Dark -> true
            }
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            TreexTheme(
                dark,
                accentColor(model.accent, model.look.hue, dark),
                model.surfaces.optimized(model.turbo),
                model.look.optimized(model.turbo),
            ) {
                // Without the permission the progress notification is hidden, the work still runs.
                val working = Hub.task != null
                LaunchedEffect(working) {
                    // Ask only when the operation lasts long enough to get a notification.
                    delay(900)
                    if (working && Build.VERSION.SDK_INT >= 33) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                    }
                }
                if (allowed) TreexApp(model) else PermissionScreen(::requestAccess)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.resumed++
        val granted = Environment.isExternalStorageManager()
        if (granted) model.start(places(this))
        allowed = granted
    }

    private fun requestAccess() {
        val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
        runCatching { startActivity(own) }.onFailure {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }
}
