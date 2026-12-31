package com.qwenz.treex.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.entryOf
import com.qwenz.treex.fs.recentFiles
import io.github.neoruaa.glasmio.core.GlasmioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/** The newest files of the main storage, wherever they landed. */
@Composable
fun RecentPage(model: AppModel, frame: Frame) {
    val context = LocalContext.current
    val colors = GlasmioTheme.colors
    val root = model.places.firstOrNull { it.isVolume }?.path ?: return
    val found by produceState<List<Entry>?>(null, root, model.revision) {
        value = withContext(Dispatchers.IO) { recentFiles(File(root), 100) { ensureActive() }.map(::entryOf) }
    }
    ListPage("Недавние", frame) {
        val files = found
        if (files.isNullOrEmpty()) {
            item("note") { Note(if (files == null) "Смотрю, что менялось…" else "Файлов пока нет") }
        } else {
            items(files.size, key = { files[it].path }) { index ->
                val entry = files[index]
                Row(
                    Modifier.fillMaxWidth()
                        .card(index == 0, index == files.lastIndex, colors.elevatedBackground)
                        .clickable { model.openEntry(entry, context) }
                        .padding(start = 12.dp)
                        .height(62.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val folder = File(entry.path).parent.orEmpty().removePrefix(root).removePrefix("/")
                    val where = folder.ifEmpty { model.titleOfPath(root) }
                    EntryBody(entry, false, entry.name, "${formatDate(entry.modified)} · $where")
                }
            }
        }
    }
}
