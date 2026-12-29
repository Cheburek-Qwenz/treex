package com.qwenz.treex.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import com.qwenz.treex.Density
import com.qwenz.treex.fs.Apks
import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.Kind
import com.qwenz.treex.fs.Sort
import com.qwenz.treex.fs.Zip
import com.qwenz.treex.fs.flattenTree
import com.qwenz.treex.ops.Hub
import com.qwenz.treex.viewer.View
import com.qwenz.treex.viewer.viewOf
import com.qwenz.treex.viewer.viewerIntent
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

/** Folders open in place, archives as folders, media and text here, everything else in another app. */
fun AppModel.openEntry(entry: Entry, context: android.content.Context) {
    val extension = entry.name.substringAfterLast('.', "").lowercase()
    val inside = Zip.isInside(entry.path)
    val view = viewOf(entry.name) ?: View.Text.takeIf { !entry.isDirectory && looksLikeText(entry) }
    when {
        entry.isDirectory -> openFolder(entry.path)
        picker != null -> pick(listOf(entry.path))
        // An APK is installed; "Ещё" or the install window open it as a folder.
        Apks.isInstallable(entry.name) && !inside -> materialize(entry.path) { installRequest = it.path }
        extension in setOf("zip", "jar", "aar") && !inside && File(entry.path).canRead() -> openFolder(Zip.root(entry.path))
        view != null -> {
            // The neighbours to swipe through, in the order on screen.
            Hub.playlist = children[File(entry.path).parent].orEmpty().filter { !it.isDirectory }.map { it.path }
            materialize(entry.path) { file ->
                val copied = file.path != entry.path
                context.startActivity(
                    viewerIntent(context, file, entry.path.takeIf { copied && !inside }, readOnly = inside),
                )
            }
        }
        else -> materialize(entry.path) { file -> openFile(context, file) { message = it } }
    }
}

/** A small file without a telling extension that holds no zero bytes, like a system config. */
private fun looksLikeText(entry: Entry): Boolean {
    if (entry.kind != Kind.Other || entry.size > 256 * 1024 || Zip.isInside(entry.path)) return false
    val file = File(entry.path)
    // Root-only files cannot be sniffed here: take the ones without an extension on trust.
    if (!file.canRead()) return '.' !in entry.name
    return runCatching {
        file.inputStream().use { input ->
            val head = ByteArray(2048)
            val read = input.read(head)
            (0 until read).none { head[it] == 0.toByte() }
        }
    }.getOrDefault(false)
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
    val grid = model.look.grid
    val columns = when (model.look.density) {
        Density.Compact -> 5
        Density.Normal -> 4
        Density.Large -> 3
    }
    // The grid shows one folder at a time, so nothing is expanded in it.
    val rows by remember(path, grid) {
        derivedStateOf { flattenTree(path, model.children, if (grid) emptySet() else model.expanded, model.showHidden) }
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
    val closing = remember {
        GlasmioHeaderAction("close", "xmark", "Отменить выбор", { model.clearSelection() }) {
            SfIcon("xmark", null)
        }
    }
    val actions = remember(selecting, archive, createAnchor, moreAnchor) {
        if (selecting) {
            listOf(
                GlasmioHeaderAction("all", "all", "Выбрать всё", { model.selectAll() }) {
                    Text("Все", Modifier.padding(horizontal = 6.dp), style = GlasmioTheme.textStyles.body, color = GlasmioTheme.colors.content)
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
    val counted = if (selecting) "Выбрано: ${model.selection.size}" else null
    SideEffect {
        frame.header.actions = actions
        frame.header.title = counted
        frame.header.closing = closing.takeIf { selecting }
    }

    fun dimmed(entry: Entry) = if (entry.isDirectory || model.picker?.accepts?.invoke(entry.path) != false) 1f else .4f
    fun tap(entry: Entry) {
        if (model.isSelecting) model.select(entry.path) else model.openEntry(entry, context)
    }
    fun hold(entry: Entry) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (model.picker?.multiple != false) model.select(entry.path)
    }

    ListPage(counted ?: model.titleOfPath(path), frame, state) {
        item("crumbs") { Crumbs(model.crumbs(path), model::goTo) }
        if (grid) {
            val lines = rows.chunked(columns)
            items(lines.size, key = { lines[it][0].entry.path }, contentType = { "tiles" }) { index ->
                Tiles(
                    lines[index].map { it.entry },
                    columns,
                    model.selection,
                    ::dimmed,
                    ::tap,
                    ::hold,
                    Modifier.card(index == 0, index == lines.lastIndex, GlasmioTheme.colors.elevatedBackground),
                )
            }
        } else {
            items(rows.size, key = { rows[it].entry.path }, contentType = { "file" }) { index ->
                val row = rows[index]
                val entry = row.entry
                FileRow(
                    row = row,
                    selected = entry.path in model.selection,
                    first = index == 0,
                    last = index == rows.lastIndex,
                    onClick = { tap(entry) },
                    onLongClick = { hold(entry) },
                    onToggle = { model.toggle(entry.path) },
                    showHidden = model.showHidden,
                    modifier = (if (model.turbo) Modifier else Modifier.animateItem()).alpha(dimmed(entry)),
                )
            }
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
        itemCount = sortTitles.size + if (archive) 4 else 6,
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
            GlasmioMenuItem("Перейти по пути", { close(); show(Dialog.GoTo(path)) }, systemName = "arrow.turn.down.right", backdrop = backdrop)
            GlasmioMenuItem("Консоль здесь", { close(); model.openConsole(path) }, systemName = "terminal", backdrop = backdrop)
            GlasmioMenuItem(
                "В избранном",
                { close(); model.toggleFavorite(path) },
                checked = path in model.favorites,
                backdrop = backdrop,
            )
        }
        GlasmioMenuItem("Сеткой", { close(); model.chooseLook(model.look.copy(grid = !grid)) }, checked = grid, backdrop = backdrop)
        GlasmioMenuItem("Скрытые файлы", { close(); model.chooseHidden(!model.showHidden) }, checked = model.showHidden, backdrop = backdrop)
        for ((sort, title) in sortTitles) {
            GlasmioMenuItem(title, { close(); model.chooseSort(sort) }, checked = model.sort == sort, backdrop = backdrop)
        }
    }
}

/** Where this folder is; any step goes back there. */
@Composable
private fun Crumbs(steps: List<Pair<String, String>>, onOpen: (String) -> Unit) {
    val colors = GlasmioTheme.colors
    val scroll = rememberScrollState()
    // The end of a long path is what matters.
    LaunchedEffect(steps, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(scroll).padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        steps.forEachIndexed { index, (path, name) ->
            val last = index == steps.lastIndex
            if (index > 0) SfIcon("chevron.forward", null, tint = colors.tertiaryContent, size = 10.dp)
            Text(
                name,
                Modifier.clickable(enabled = !last) { onOpen(path) }.padding(horizontal = 6.dp, vertical = 6.dp),
                style = GlasmioTheme.textStyles.footnote,
                color = if (last) colors.content else colors.accent,
                maxLines = 1,
            )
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
