package com.qwenz.treex.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import com.qwenz.treex.fs.entryOf
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioListRow

private const val GROUPS = 100

/** Files with identical contents; tick the extra ones and remove them together. */
@Composable
fun DuplicatesPage(model: AppModel, frame: Frame, show: (Dialog) -> Unit) {
    val context = LocalContext.current
    val colors = GlasmioTheme.colors
    LaunchedEffect(Unit) { if (model.duplicates == null && model.duplicateSearch == null) model.findDuplicates() }
    val groups = model.duplicates
    val search = model.duplicateSearch
    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)

    ListPage("Дубликаты", frame) {
        if (search != null) {
            item("searching") { Note("Сравниваю файлы… $search") }
            item("stop") { Group { GlasmioListRow("Остановить", showTopSeparator = false, showDisclosure = false, onClick = { model.stopDuplicates() }) } }
            return@ListPage
        }
        if (groups == null || groups.isEmpty()) {
            item("empty") { Note(if (groups == null) "Поиск остановлен" else "Одинаковых файлов не нашлось") }
            item("again") { Group { GlasmioListRow("Искать снова", systemName = "arrow.clockwise", showTopSeparator = false, showDisclosure = false, onClick = { model.findDuplicates() }) } }
            return@ListPage
        }
        item("actions") {
            val spare = groups.sumOf { it.size * (it.files.size - 1) }
            Group(footer = "Лишние копии занимают ${size(spare)}. Проверьте отмеченное перед удалением.") {
                GlasmioListRow(
                    "Отметить лишние",
                    subtitle = "По одной копии в каждой группе останется",
                    systemName = "checkmark.circle",
                    showTopSeparator = false,
                    showDisclosure = false,
                    onClick = { model.markAllExtras() },
                )
                if (model.extras.isNotEmpty()) {
                    GlasmioListRow(
                        "Удалить отмеченные: ${model.extras.size}",
                        systemName = "trash",
                        showDisclosure = false,
                        onClick = { show(Dialog.Extras(model.extras.toList())) },
                    )
                }
                GlasmioListRow("Искать снова", systemName = "arrow.clockwise", showDisclosure = false, onClick = { model.findDuplicates() })
            }
        }
        for ((number, group) in groups.take(GROUPS).withIndex()) {
            item("group-$number-${group.files[0].path}") {
                Group("${group.files.size} по ${size(group.size)}") {
                    group.files.forEachIndexed { index, file ->
                        val marked = file.path in model.extras
                        Row(
                            Modifier.separator(index > 0, colors.separator, 62.dp)
                                .clickable { model.markExtra(file.path) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SfIcon(
                                if (marked) "checkmark.circle.fill" else "circle",
                                if (marked) "Отмечен" else "Не отмечен",
                                tint = if (marked) colors.accent else colors.tertiaryContent,
                                size = 22.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            EntryIcon(entryOf(file))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(file.name, style = GlasmioTheme.textStyles.body, color = colors.content, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                                Text(
                                    file.parent.orEmpty().removePrefix("/storage/emulated/0"),
                                    style = GlasmioTheme.textStyles.caption1,
                                    color = colors.secondaryContent,
                                    maxLines = 1,
                                    overflow = TextOverflow.StartEllipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (groups.size > GROUPS) item("more") { Note("Показаны самые крупные $GROUPS групп из ${groups.size}") }
    }
}
