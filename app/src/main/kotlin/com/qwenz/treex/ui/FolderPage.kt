package com.qwenz.treex.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.Sort
import com.qwenz.treex.fs.Zip
import com.qwenz.treex.fs.flattenTree
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.rememberGlasmioMenuAnchorState
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderAction
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem
import java.io.File

val sortTitles = listOf(
    Sort.Name to "По имени",
    Sort.Newest to "Сначала новые",
    Sort.Largest to "Сначала большие",
    Sort.Type to "По типу",
)

/** Folders open in place, archives as folders, everything else in another app. */
fun AppModel.openEntry(entry: Entry, context: android.content.Context) {
    val extension = entry.name.substringAfterLast('.', "").lowercase()
    when {
        entry.isDirectory -> openFolder(entry.path)
        // An APK is normally installed; "Открыть как архив" is in the selection menu.
        extension in setOf("zip", "jar", "aar") && !Zip.isInside(entry.path) && File(entry.path).canRead() ->
            openFolder(Zip.root(entry.path))
        else -> materialize(entry.path) { file -> openFile(context, file) { message = it } }
    }
}

@Composable
fun FolderPage(model: AppModel, key: String, path: String, frame: Frame, show: (Dialog) -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val archive = Zip.isInside(path)
    LaunchedEffect(path, model.revision) {
        model.load(path)
        model.expanded.filter { it.startsWith(if (path == "/") "/" else "$path/") }.forEach(model::load)
    }
    val rows by remember(path) {
        derivedStateOf { flattenTree(path, model.children, model.expanded, model.showHidden) }
    }
    val state = remember(key) {
        val saved = model.scrolls[key]
        LazyListState(saved?.first ?: 0, saved?.second ?: 0)
    }
    DisposableEffect(key) {
        onDispose { model.scrolls[key] = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
    }

    var creating by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val createAnchor = rememberGlasmioMenuAnchorState()
    val moreAnchor = rememberGlasmioMenuAnchorState()
    val selecting = model.isSelecting && model.currentKey == key
    val actions = remember(selecting, archive, createAnchor, moreAnchor) {
        if (selecting) {
            listOf(
                GlasmioHeaderAction("all", "checkmark.circle", "Выбрать всё", { model.selectAll() }) {
                    SfIcon("checkmark.circle", null)
                },
                GlasmioHeaderAction("done", "checkmark", "Готово", { model.clearSelection() }) {
                    SfIcon("checkmark", null)
                },
            )
        } else {
            listOfNotNull(
                if (archive) null else GlasmioHeaderAction("create", "plus", "Создать", { creating = true }, menuAnchor = createAnchor) {
                    SfIcon("plus", null)
                },
                GlasmioHeaderAction("more", "ellipsis", "Ещё", { more = true }, menuAnchor = moreAnchor) {
                    SfIcon("ellipsis", null)
                },
            )
        }
    }
    SideEffect { frame.header.actions = actions }

    ListPage(model.titleOfPath(path), frame, state) {
        items(rows.size, key = { rows[it].entry.path }, contentType = { "file" }) { index ->
            val row = rows[index]
            val entry = row.entry
            FileRow(
                row = row,
                selected = entry.path in model.selection,
                first = index == 0,
                last = index == rows.lastIndex,
                onClick = {
                    if (model.isSelecting) model.select(entry.path) else model.openEntry(entry, context)
                },
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    model.select(entry.path)
                },
                onToggle = { model.toggle(entry.path) },
                modifier = Modifier.animateItem(),
            )
        }
        if (rows.isEmpty() && path in model.children) {
            item("empty") {
                Note(
                    when {
                        !model.isDenied(path) -> "Здесь пока пусто"
                        archive -> "Не получилось прочитать архив"
                        else -> "Android не даёт открыть эту папку. С root она откроется: включите его в настройках."
                    },
                )
            }
        }
    }

    GlasmioMenu(
        expanded = creating,
        onExpandedChange = { creating = it },
        itemCount = 2,
        menuAnchorState = createAnchor,
        expandFromAnchor = Alignment.End,
        anchor = {},
        // A morphing menu lingers under the dialog that it opens.
        morphFromAnchor = false,
    ) { backdrop, close ->
        GlasmioMenuItem("Новая папка", { close(); show(Dialog.Create(folder = true)) }, systemName = "folder.badge.plus", backdrop = backdrop)
        GlasmioMenuItem("Новый файл", { close(); show(Dialog.Create(folder = false)) }, systemName = "doc.badge.plus", backdrop = backdrop)
    }
    GlasmioMenu(
        expanded = more,
        onExpandedChange = { more = it },
        itemCount = sortTitles.size + 3,
        menuAnchorState = moreAnchor,
        expandFromAnchor = Alignment.End,
        anchor = {},
        // A morphing menu lingers under the dialog that it opens.
        morphFromAnchor = false,
    ) { backdrop, close ->
        GlasmioMenuItem("Выбрать", { close(); model.startSelecting() }, systemName = "checkmark.circle", backdrop = backdrop)
        if (archive) {
            GlasmioMenuItem(
                "Распаковать всё",
                {
                    close()
                    val file = File(Zip.archiveOf(path))
                    file.parent?.let { model.extract(listOf(Zip.root(file.path)), it) }
                },
                systemName = "arrow.up.bin",
                backdrop = backdrop,
            )
        } else {
            GlasmioMenuItem("Консоль здесь", { close(); model.openConsole(path) }, systemName = "terminal", backdrop = backdrop)
        }
        GlasmioMenuItem("Скрытые файлы", { close(); model.chooseHidden(!model.showHidden) }, checked = model.showHidden, backdrop = backdrop)
        for ((sort, title) in sortTitles) {
            GlasmioMenuItem(title, { close(); model.chooseSort(sort) }, checked = model.sort == sort, backdrop = backdrop)
        }
    }
}

@Composable
fun Note(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(40.dp),
        style = GlasmioTheme.textStyles.subheadline,
        color = GlasmioTheme.colors.secondaryContent,
        textAlign = TextAlign.Center,
    )
}
