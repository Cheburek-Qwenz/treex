package com.qwenz.treex.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import com.qwenz.treex.fs.Trashed
import com.qwenz.treex.fs.entryOf
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import java.io.File

@Composable
fun BinPage(model: AppModel, frame: Frame, show: (Dialog) -> Unit) {
    val context = LocalContext.current
    val colors = GlasmioTheme.colors
    val contents by produceState<List<Trashed>?>(null, model.revision, model.resumed) { value = model.binContents() }
    val items = contents

    ListPage("Корзина", frame) {
        if (items == null) return@ListPage
        if (items.isEmpty()) {
            item("empty") { Note("Корзина пуста") }
            return@ListPage
        }
        item("clear") {
            Group(footer = "Нажмите на файл, чтобы восстановить его или удалить навсегда.") {
                GlasmioListRow(
                    "Очистить корзину",
                    systemName = "trash",
                    showTopSeparator = false,
                    showDisclosure = false,
                    onClick = { show(Dialog.EmptyBin(items)) },
                )
            }
        }
        items(items.size, key = { items[it].item.path }) { index ->
            val trashed = items[index]
            Row(
                Modifier.card(index == 0, index == items.lastIndex, colors.elevatedBackground)
                    .separator(index > 0, colors.separator, 62.dp)
                    .clickable { show(Dialog.Binned(trashed)) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EntryIcon(entryOf(trashed.item))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(trashed.item.name, style = GlasmioTheme.textStyles.body, color = colors.content, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    Text(
                        "Удалён ${formatDate(trashed.deleted)}" +
                            if (trashed.item.isDirectory) "" else " · " + Formatter.formatShortFileSize(context, trashed.item.length()),
                        style = GlasmioTheme.textStyles.caption1,
                        color = colors.secondaryContent,
                        maxLines = 1,
                    )
                    Text(
                        File(trashed.original).parent.orEmpty().removePrefix("/storage/emulated/0"),
                        style = GlasmioTheme.textStyles.caption1,
                        color = colors.tertiaryContent,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis,
                    )
                }
            }
        }
    }
}
