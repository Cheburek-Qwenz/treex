package com.qwenz.treex.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.format.Formatter
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import io.github.neoruaa.glasmio.core.GlasmioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class InstalledApp(
    val label: String,
    val packageName: String,
    val version: String,
    /** The base APK first, then the splits. */
    val files: List<String>,
    val size: Long,
    val system: Boolean,
)

private fun installedApps(context: Context): List<InstalledApp> {
    val manager = context.packageManager
    val launchers = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return manager.queryIntentActivities(launchers, 0).map { it.activityInfo.packageName }.distinct().mapNotNull { name ->
        runCatching {
            val info = manager.getPackageInfo(name, 0)
            val application = info.applicationInfo!!
            val files = listOf(application.sourceDir) + application.splitSourceDirs.orEmpty()
            InstalledApp(
                application.loadLabel(manager).toString(),
                name,
                info.versionName.orEmpty(),
                files,
                files.sumOf { File(it).length() },
                application.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            )
        }.getOrNull()
    }.sortedWith(compareBy<InstalledApp> { it.system }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label })
}

private val icons = LruCache<String, ImageBitmap>(120)

@Composable
private fun AppIconImage(packageName: String) {
    val context = LocalContext.current
    val bitmap by produceState(icons.get(packageName), packageName) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val drawable = context.packageManager.getApplicationIcon(packageName)
                    val picture = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
                    drawable.setBounds(0, 0, 120, 120)
                    drawable.draw(Canvas(picture))
                    picture.asImageBitmap().also { icons.put(packageName, it) }
                }.getOrNull()
            }
        }
    }
    Box(Modifier.size(40.dp)) { bitmap?.let { Image(it, null, Modifier.size(40.dp)) } }
}

/** Everything with a launcher icon: save the APK, look at it in settings or remove it. */
@Composable
fun AppsPage(model: AppModel, frame: Frame, show: (Dialog) -> Unit) {
    val context = LocalContext.current
    val colors = GlasmioTheme.colors
    val apps by produceState<List<InstalledApp>?>(null, model.resumed) {
        value = withContext(Dispatchers.IO) { installedApps(context) }
    }
    val list = apps

    ListPage("Приложения", frame) {
        if (list == null) {
            item("loading") { Note("Читаю список…") }
            return@ListPage
        }
        for ((title, part) in listOf("Установленные" to list.filterNot { it.system }, "Системные" to list.filter { it.system })) {
            if (part.isEmpty()) continue
            item("title-$title") {
                Text(
                    "$title: ${part.size}",
                    Modifier.padding(start = 16.dp, top = 4.dp, bottom = 8.dp),
                    style = GlasmioTheme.textStyles.footnote,
                    color = colors.secondaryContent,
                )
            }
            items(part.size, key = { part[it].packageName }) { index ->
                val app = part[index]
                Row(
                    Modifier.card(index == 0, index == part.lastIndex, colors.elevatedBackground)
                        .separator(index > 0, colors.separator, 68.dp)
                        .clickable { show(Dialog.App(app)) }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIconImage(app.packageName)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(app.label, style = GlasmioTheme.textStyles.body, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${app.version}  ${Formatter.formatShortFileSize(context, app.size)}",
                            style = GlasmioTheme.textStyles.caption1,
                            color = colors.secondaryContent,
                            maxLines = 1,
                        )
                    }
                }
            }
            item("gap-$title") { Spacer(Modifier.padding(bottom = 16.dp)) }
        }
    }
}
