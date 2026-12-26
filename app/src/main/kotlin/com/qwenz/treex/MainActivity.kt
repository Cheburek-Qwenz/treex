package com.qwenz.treex

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qwenz.treex.ui.ExplorerScreen
import com.qwenz.treex.ui.PermissionScreen
import com.qwenz.treex.ui.TreexTheme
import com.qwenz.treex.ui.places

class MainActivity : ComponentActivity() {
    private val model: ExplorerModel by viewModels()
    private var allowed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TreexTheme(model.glass) {
                if (allowed) ExplorerScreen(model) else PermissionScreen(::requestAccess)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        allowed = Environment.isExternalStorageManager()
        if (allowed) model.start(places(this))
    }

    private fun requestAccess() {
        val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
        runCatching { startActivity(own) }.onFailure {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }
}
