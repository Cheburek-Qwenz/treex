package com.qwenz.treex.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qwenz.treex.ExplorerModel
import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.Sort
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioBottomToolbar
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem
import io.github.neoruaa.glasmio.ui.GlasmioProgressView
import io.github.neoruaa.glasmio.ui.GlasmioSearchBar
import kotlinx.coroutines.delay
import java.io.File

private val TopBarHeight = 64.dp
private val BottomBarSpace = 88.dp

@Composable
fun ExplorerScreen(model: ExplorerModel) {
    val colors = GlasmioTheme.colors
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    BackHandler(model.canGoBack) { model.back() }

    GlasmioBackdropHost(
        modifier = Modifier.fillMaxSize(),
        sampledContent = {
            Box(Modifier.fillMaxSize().background(colors.groupedBackground)) {
                if (model.searching) SearchResults(model) else key(model.current) { Folder(model) }
            }
        },
        overlayContent = {
            // Keeps the status bar readable while rows scroll underneath.
            Box(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(colors.groupedBackground, Color.Transparent)))
                    .statusBarsPadding()
                    .height(28.dp),
            )
            TopBar(model, Modifier.align(Alignment.TopCenter))
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, colors.groupedBackground)))
                    .navigationBarsPadding()
                    .height(32.dp),
            )
            Column(
                Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Message(model)
                TaskCard(model)
                if (!model.searching) BottomBar(model) { dialog = it }
            }
            Dialogs(model, dialog) { dialog = null }
        },
    )
}

@Composable
private fun listPadding(): PaddingValues = PaddingValues(
    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TopBarHeight,
    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BottomBarSpace,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Folder(model: ExplorerModel) {
    val colors = GlasmioTheme.colors
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val path = remember { model.current }
    val state = remember {
        val saved = model.scrolls[path]
        LazyListState(saved?.first ?: 0, saved?.second ?: 0)
    }
    DisposableEffect(Unit) {
        onDispose { model.scrolls[path] = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
    }
    var wholeTrunk by remember { mutableStateOf(false) }
    val ancestors = model.ancestors()
    val rows = model.rows
    val selection = model.selection

    LazyColumn(Modifier.fillMaxSize(), state, listPadding()) {
        val folded = !wholeTrunk && ancestors.size > 3
        val shown = if (folded) listOf(ancestors.first()) + ancestors.takeLast(1) else ancestors
        shown.forEachIndexed { level, ancestor ->
            if (folded && level == 1) {
                item("fold") { TrunkRow("Ещё ${ancestors.size - 2}", 1) { wholeTrunk = true } }
            }
            val depth = if (folded && level == 1) 2 else level
            item("trunk:$ancestor") { TrunkRow(model.titleOf(ancestor), depth) { model.enter(ancestor) } }
        }
        item("title") {
            Text(
                model.titleOf(path),
                Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp),
                style = GlasmioTheme.textStyles.largeTitle,
                color = colors.content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        items(rows, key = { it.entry.path }, contentType = { it.entry.isDirectory }) { row ->
            val entry = row.entry
            FileRow(
                row = row,
                selected = entry.path in selection,
                onClick = {
                    when {
                        model.selection.isNotEmpty() -> model.select(entry.path)
                        entry.isDirectory -> model.enter(entry.path)
                        else -> openFile(context, entry) { model.message = it }
                    }
                },
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    model.select(entry.path)
                },
                onToggle = { model.toggle(entry.path) },
                modifier = Modifier.animateItem(),
            )
        }
        if (rows.isEmpty() && !model.isLoading) {
            item("empty") {
                Note(if (model.isDenied) "Android не даёт открыть эту папку" else "Здесь пока пусто. Нажмите «Создать», чтобы добавить папку или файл.")
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(40.dp),
        style = GlasmioTheme.textStyles.subheadline,
        color = GlasmioTheme.colors.secondaryContent,
        textAlign = TextAlign.Center,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchResults(model: ExplorerModel) {
    val context = LocalContext.current
    val root = model.current
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = listPadding()) {
        items(model.results, key = { it.path }) { entry: Entry ->
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        if (entry.isDirectory) model.enter(entry.path)
                        else openFile(context, entry) { model.message = it }
                    }
                    .padding(start = 12.dp)
                    .height(60.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val folder = File(entry.path).parent.orEmpty().removePrefix(root).removePrefix("/")
                EntryBody(entry, false, entry.name, folder.ifEmpty { model.titleOf(root) })
            }
        }
        if (model.results.isEmpty()) {
            item {
                Note(
                    when {
                        model.query.isBlank() -> "Поиск по имени в этой папке и всех вложенных"
                        model.searchRunning -> "Ищу…"
                        else -> "Ничего не найдено. Проверьте написание."
                    },
                )
            }
        }
    }
}

@Composable
private fun TopBar(model: ExplorerModel, modifier: Modifier) {
    val colors = GlasmioTheme.colors
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp).height(TopBarHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (model.searching) {
            val focus = remember { FocusRequester() }
            var text by remember { mutableStateOf(TextFieldValue(model.query)) }
            LaunchedEffect(Unit) { focus.requestFocus() }
            GlasmioSearchBar(
                query = text,
                onQueryChange = { text = it; model.search(it.text) },
                active = true,
                onActiveChange = {},
                onClose = { model.closeSearch() },
                placeholder = "Имя файла",
                closeContentDescription = "Закрыть поиск",
                focusRequester = focus,
                modifier = Modifier.weight(1f),
            )
            return@Row
        }
        if (model.selection.isNotEmpty()) {
            GlasmioIconButton(onClick = { model.clearSelection() }) {
                SfIcon("xmark", "Снять выделение", tint = colors.content, size = 20.dp)
            }
            Text(
                "Выбрано: ${model.selection.size}",
                Modifier.weight(1f),
                style = GlasmioTheme.textStyles.headline,
                color = colors.content,
            )
            GlasmioIconButton(onClick = { model.selectAll() }) {
                SfIcon("checkmark.circle", "Выбрать всё", tint = colors.content, size = 22.dp)
            }
        } else {
            if (model.ancestors().isNotEmpty()) {
                GlasmioIconButton(onClick = { model.back() }) {
                    SfIcon("chevron.left", "Назад", tint = colors.content, size = 20.dp)
                }
            }
            Spacer(Modifier.weight(1f))
            GlasmioIconButton(onClick = { model.openSearch() }) {
                SfIcon("magnifyingglass", "Поиск", tint = colors.content, size = 20.dp)
            }
            ViewMenu(model)
        }
    }
}

@Composable
private fun ViewMenu(model: ExplorerModel) {
    var open by remember { mutableStateOf(false) }
    val sorts = listOf(
        Sort.Name to "По имени",
        Sort.Newest to "Сначала новые",
        Sort.Largest to "Сначала большие",
        Sort.Type to "По типу",
    )
    GlasmioMenu(
        expanded = open,
        morphFromAnchor = false,
        onExpandedChange = { open = it },
        itemCount = sorts.size + 2,
        anchor = { show ->
            GlasmioIconButton(onClick = show) {
                SfIcon("ellipsis", "Вид", tint = GlasmioTheme.colors.content, size = 22.dp)
            }
        },
    ) { backdrop, close ->
        for ((sort, title) in sorts) {
            GlasmioMenuItem(title, { model.chooseSort(sort); close() }, checked = model.sort == sort, backdrop = backdrop)
        }
        GlasmioMenuItem("Скрытые файлы", { model.toggleHidden(); close() }, checked = model.showHidden, backdrop = backdrop)
        GlasmioMenuItem("Стекло", { model.toggleGlass(); close() }, checked = model.glass, backdrop = backdrop)
    }
}

@Composable
private fun BottomBar(model: ExplorerModel, show: (Dialog) -> Unit) {
    val context = LocalContext.current
    val clip = model.clip
    GlasmioBottomToolbar(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            when {
                model.selection.isNotEmpty() -> {
                    Action("doc.on.doc", "Копировать") { model.take(move = false) }
                    Action("scissors", "Вырезать") { model.take(move = true) }
                    Action("trash", "Удалить", destructive = true) { show(Dialog.Delete(model.selectedRoots())) }
                    Action("square.and.arrow.up", "Отправить") {
                        shareFiles(context, model.selectedRoots().map(::File)) { model.message = it }
                    }
                    SelectionMenu(model, show)
                }
                clip != null -> {
                    Action("xmark", "Отмена") { model.dropClip() }
                    Action("doc.on.clipboard", "Вставить (${clip.paths.size})") { model.paste() }
                    CreateMenu(show)
                }
                else -> {
                    PlacesMenu(model)
                    CreateMenu(show)
                }
            }
        }
    }
}

@Composable
private fun Action(icon: String, label: String, destructive: Boolean = false, onClick: () -> Unit) {
    val colors = GlasmioTheme.colors
    val color = if (destructive) colors.destructive else colors.content
    Column(
        Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SfIcon(icon, null, tint = color, size = 21.dp)
        Text(label, style = GlasmioTheme.textStyles.caption2, color = color, maxLines = 1)
    }
}

@Composable
private fun PlacesMenu(model: ExplorerModel) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    GlasmioMenu(
        expanded = open,
        morphFromAnchor = false,
        onExpandedChange = { open = it },
        itemCount = model.places.size,
        anchor = { show -> Action("internaldrive", "Места", onClick = show) },
    ) { backdrop, close ->
        for (place in model.places) {
            val free = if (place.isVolume) freeSpace(context, place.path) else null
            GlasmioMenuItem(
                place.title,
                { model.enter(place.path); close() },
                systemName = place.icon,
                subtitle = free,
                backdrop = backdrop,
            )
        }
    }
}

@Composable
private fun CreateMenu(show: (Dialog) -> Unit) {
    var open by remember { mutableStateOf(false) }
    GlasmioMenu(
        expanded = open,
        morphFromAnchor = false,
        onExpandedChange = { open = it },
        itemCount = 2,
        anchor = { expand -> Action("plus", "Создать", onClick = expand) },
    ) { backdrop, close ->
        GlasmioMenuItem("Папку", { close(); show(Dialog.Create(folder = true)) }, systemName = "folder.badge.plus", backdrop = backdrop)
        GlasmioMenuItem("Файл", { close(); show(Dialog.Create(folder = false)) }, systemName = "doc.badge.plus", backdrop = backdrop)
    }
}

@Composable
private fun SelectionMenu(model: ExplorerModel, show: (Dialog) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val single by remember { derivedStateOf { model.selection.singleOrNull() } }
    GlasmioMenu(
        expanded = open,
        morphFromAnchor = false,
        onExpandedChange = { open = it },
        itemCount = 2,
        anchor = { expand -> Action("ellipsis", "Ещё", onClick = expand) },
    ) { backdrop, close ->
        GlasmioMenuItem("Переименовать", { close(); single?.let { show(Dialog.Rename(it)) } },
            systemName = "pencil", enabled = single != null, backdrop = backdrop)
        GlasmioMenuItem("Свойства", { close(); show(Dialog.Info(model.selectedRoots())) },
            systemName = "info.circle", backdrop = backdrop)
    }
}

@Composable
private fun Message(model: ExplorerModel) {
    val text = model.message ?: return
    LaunchedEffect(text) {
        delay(4000)
        model.message = null
    }
    GlassSurface(Modifier.clickable { model.message = null }) {
        Text(text, Modifier.padding(horizontal = 18.dp, vertical = 12.dp), style = GlasmioTheme.textStyles.subheadline, color = GlasmioTheme.colors.content)
    }
}

@Composable
private fun TaskCard(model: ExplorerModel) {
    val task = model.task ?: return
    val colors = GlasmioTheme.colors
    GlassSurface(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(task.title, style = GlasmioTheme.textStyles.headline, color = colors.content)
                Text(task.item, style = GlasmioTheme.textStyles.caption1, color = colors.secondaryContent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                task.progress?.let {
                    GlasmioProgressView(progress = it.coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            GlasmioButton(onClick = { model.cancelTask() }) { Text("Стоп", color = colors.content) }
        }
    }
}

@Composable
fun PermissionScreen(onGrant: () -> Unit) {
    val colors = GlasmioTheme.colors
    GlasmioBackdropHost(sampledColor = colors.groupedBackground, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.CenterStart).padding(32.dp)) {
            KindIcon(com.qwenz.treex.fs.Kind.Folder, Modifier.width(72.dp).height(72.dp))
            Spacer(Modifier.height(20.dp))
            Text("Откройте Treex доступ к файлам", style = GlasmioTheme.textStyles.title1, color = colors.content)
            Spacer(Modifier.height(8.dp))
            Text(
                "Android покажет настройки. Включите там «Доступ ко всем файлам».",
                style = GlasmioTheme.textStyles.body,
                color = colors.secondaryContent,
            )
            Spacer(Modifier.height(24.dp))
            GlasmioButton(onClick = onGrant) { Text("Открыть настройки", color = colors.content) }
        }
    }
}
