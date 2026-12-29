package com.qwenz.treex.viewer

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qwenz.treex.Accent
import com.qwenz.treex.Appearance
import com.qwenz.treex.Look
import com.qwenz.treex.Surfaces
import com.qwenz.treex.accentColor
import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.Kind
import com.qwenz.treex.ops.Hub
import com.qwenz.treex.ui.TreexTheme
import java.io.File

enum class View { Image, Video, Audio, Pdf, Text }

/** Which built-in viewer shows this file, or null for another app. */
fun viewOf(name: String, mime: String? = null): View? {
    val entry = Entry(name, name, false, 0, 0)
    val extension = name.substringAfterLast('.', "").lowercase()
    return when {
        extension == "pdf" || mime == "application/pdf" -> View.Pdf
        extension == "svg" -> View.Text
        entry.kind == Kind.Image || mime?.startsWith("image/") == true -> View.Image
        entry.kind == Kind.Video || mime?.startsWith("video/") == true -> View.Video
        entry.kind == Kind.Audio || mime?.startsWith("audio/") == true -> View.Audio
        entry.kind == Kind.Text || mime?.startsWith("text/") == true -> View.Text
        mime == "application/json" || mime == "application/xml" -> View.Text
        else -> null
    }
}

/**
 * One thing on screen. [file] is set for files of our own; [rootPath] is the real place of a file
 * that was copied out for reading and has to be saved back through the root server.
 */
data class Item(val uri: Uri, val name: String, val file: File?, val rootPath: String? = null, val writable: Boolean = false)

private const val PATH = "path"
private const val ROOT_PATH = "rootPath"
private const val READ_ONLY = "readOnly"

fun viewerIntent(context: Context, file: File, rootPath: String?, readOnly: Boolean): Intent =
    Intent(context, ViewerActivity::class.java)
        .putExtra(PATH, file.path)
        .putExtra(ROOT_PATH, rootPath)
        .putExtra(READ_ONLY, readOnly)

/** Opened only by Treex itself. */
open class ViewerActivity : ComponentActivity() {
    var foreground by mutableStateOf(true)
        private set

    protected open val external = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val item = if (external) foreignItem() else ownItem()
        val view = item?.let { viewOf(it.name, if (external) contentResolver.getType(it.uri) else null) }
        if (item == null || view == null) {
            finish()
            return
        }
        val preferences = getSharedPreferences("treex", 0)
        val appearance = Appearance.entries.getOrElse(preferences.getInt("appearance", 0)) { Appearance.System }
        val accent = Accent.entries.getOrElse(preferences.getInt("accent", 0)) { Accent.Blue }
        val surfaces = Surfaces.load(preferences).optimized(preferences.getBoolean("turbo", false))
        val look = Look.load(preferences)
        val media = view == View.Image || view == View.Video
        setContent {
            val dark = media || when (appearance) {
                Appearance.System -> isSystemInDarkTheme()
                Appearance.Light -> false
                Appearance.Dark -> true
            }
            val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            TreexTheme(dark, accentColor(accent, look.hue, dark), surfaces, look.copy(wallpaper = 0)) {
                when (view) {
                    View.Image -> ImageViewer(this, siblings(item, view))
                    View.Video -> VideoViewer(this, item)
                    View.Audio -> AudioViewer(this, siblings(item, view))
                    View.Pdf -> PdfViewer(this, item)
                    View.Text -> TextViewer(this, item)
                }
            }
        }
    }

    private fun ownItem(): Item? {
        val file = File(intent.getStringExtra(PATH) ?: return null)
        val rootPath = intent.getStringExtra(ROOT_PATH)
        val writable = !intent.getBooleanExtra(READ_ONLY, false)
        return Item(Uri.fromFile(file), file.name, file, rootPath, writable)
    }

    /** From another app only a content link is taken, and only for reading. */
    private fun foreignItem(): Item? {
        val uri = intent.data?.takeIf { it.scheme == "content" } ?: return null
        val name = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Файл"
        return Item(uri, name, null)
    }

    /** The list to swipe through, with [item] first marked by its index. */
    private fun siblings(item: Item, view: View): Playlist {
        val files = Hub.playlist.filter { viewOf(it.substringAfterLast('/')) == view }.map(::File)
        val index = files.indexOfFirst { it.path == item.file?.path }
        if (external || index < 0) return Playlist(listOf(item), 0)
        return Playlist(files.map { Item(Uri.fromFile(it), it.name, it) }, index)
    }

    override fun onStart() {
        super.onStart()
        foreground = true
    }

    override fun onStop() {
        super.onStop()
        foreground = false
    }
}

data class Playlist(val items: List<Item>, val start: Int)

/** "Open with Treex" from other apps. */
class OpenActivity : ViewerActivity() {
    override val external = true
}
