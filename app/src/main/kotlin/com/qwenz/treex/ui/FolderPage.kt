package com.qwenz.treex.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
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
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderAction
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

    val menus = LocalMenus.current
    val selecting = model.isSelecting && model.currentKey == key
    val closing = remember {
        GlasmioHeaderAction("close", "xmark", "Отменить выбор", { model.clearSelection() }) {
            SfIcon("xmark", null)
        }
    }
    val actions = remember(selecting, archive, menus, show) {
        if (selecting) {
            listOf(
                GlasmioHeaderAction("all", "all", "Выбрать всё", { model.selectAll() }) {
                    Text("Все", Modifier.padding(horizontal = 6.dp), style = GlasmioTheme.textStyles.body, color = GlasmioTheme.colors.content)
                },
            )
        } else {
            listOfNotNull(
                if (archive) null else {
                    val open = {
                        menus.open { close ->
                            MenuRow("Новая папка", "folder.badge.plus") { close(); show(Dialog.Create(folder = true)) }
                            MenuRow("Новый файл", "doc.badge.plus") { close(); show(Dialog.Create(folder = false)) }
                        }
                    }
                    GlasmioHeaderAction("create", "plus", "Создать", open) {
                        Box(Modifier.menuAnchor(open)) { SfIcon("plus", null) }
                    }
                },
                run {
                    val open = { menus.open { close -> FolderMenu(model, path, show, close) } }
                    GlasmioHeaderAction("more", "ellipsis", "Ещё", open) {
                        Box(Modifier.menuAnchor(open)) { SfIcon("ellipsis", null) }
                    }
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
    // In a grid one list item is a line of tiles: the column comes from the horizontal position.
    val edgePixels = with(LocalDensity.current) { 22.dp.toPx() }
    val order = remember(rows) { rows.map { it.entry.path } }
    val dragging = Modifier.dragSelect(
        state,
        enabled = model.picker?.multiple != false,
        vibrate = model.look.vibrate,
        order = order,
        selection = model.selection,
        hit = { point, width ->
            val item = state.keyAt(point.y) as? String
            val index = item?.let(order::indexOf) ?: -1
            when {
                index < 0 -> null
                !grid -> item
                else -> {
                    val cell = (width - 2 * edgePixels) / columns
                    val column = ((point.x - edgePixels) / cell).toInt().coerceIn(0, columns - 1)
                    order.getOrNull(minOf(index + column, order.lastIndex))
                }
            }
        },
        onSelect = model::setSelected,
        onActive = { model.dragSelecting = it },
    )

    ListPage(counted ?: model.titleOfPath(path), frame, state, dragging) {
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
                    null,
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
                    onLongClick = null,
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

}

/** Looks and order are folded into two sections that switch in place; the menu stays open. */
@Composable
private fun FolderMenu(model: AppModel, path: String, show: (Dialog) -> Unit, close: () -> Unit) {
    var section by remember { mutableIntStateOf(0) }
    val look = model.look
    val archive = Zip.isInside(path)
    MenuRow("Выбрать", "checkmark.circle") { close(); model.startSelecting() }
    MenuSection("Вид", "square.grid.2x2", if (look.grid) "Сетка" else "Список", section == 1, { section = if (section == 1) 0 else 1 }) {
        val inset = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        Segments(listOf("Список", "Сетка"), if (look.grid) 1 else 0, inset) { model.chooseLook(look.copy(grid = it == 1)) }
        Segments(Density.entries.map { it.title }, look.density.ordinal, inset) { model.chooseLook(look.copy(density = Density.entries[it])) }
        MenuRow("Скрытые файлы", checked = model.showHidden, indent = true) { model.chooseHidden(!model.showHidden) }
        if (!look.grid) MenuRow("Линии дерева", checked = look.treeLines, indent = true) { model.chooseLook(look.copy(treeLines = !look.treeLines)) }
        MenuRow("Цветные папки", checked = look.colorfulFolders, indent = true) {
            model.chooseLook(look.copy(colorfulFolders = !look.colorfulFolders))
        }
    }
    MenuSection(
        "Сортировка",
        "arrow.up.arrow.down",
        sortTitles.first { it.first == model.sort }.second.removePrefix("Сначала ").removePrefix("По "),
        section == 2,
        { section = if (section == 2) 0 else 2 },
    ) {
        for ((sort, title) in sortTitles) {
            MenuRow(title, checked = model.sort == sort, indent = true) { model.chooseSort(sort) }
        }
        MenuRow("В обратном порядке", checked = model.reversed, indent = true) { model.chooseReversed(!model.reversed) }
    }
    if (archive) {
        MenuRow("Распаковать всё", "arrow.up.bin") {
            close()
            val file = File(Zip.archiveOf(path))
            file.parent?.let { model.extract(listOf(Zip.root(file.path)), it) }
        }
    } else {
        MenuRow("Перейти по пути", "arrow.turn.down.right") { close(); show(Dialog.GoTo(path)) }
        MenuRow("Консоль здесь", "terminal") { close(); model.openConsole(path) }
        val favorite = path in model.favorites
        MenuRow(if (favorite) "Убрать из избранного" else "В избранное", if (favorite) "star.slash" else "star") {
            close()
            model.toggleFavorite(path)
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
