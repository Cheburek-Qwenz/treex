package com.qwenz.treex.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import com.qwenz.treex.AppModel
import com.qwenz.treex.Page
import com.qwenz.treex.Tab
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.rememberSharedGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.scaffold.GlasmioAdaptiveNavigationDefaults
import io.github.neoruaa.glasmio.scaffold.GlasmioFloatingSearch
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderGroup
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderSpec
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationBackMenu
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationBarWithTrailingItem
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationOperation
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationScaffold
import io.github.neoruaa.glasmio.scaffold.GlasmioPageTitle
import io.github.neoruaa.glasmio.scaffold.glasmioNavigationBarBottomMargin
import io.github.neoruaa.glasmio.scaffold.glasmioNavigationBarStyle
import io.github.neoruaa.glasmio.scaffold.glasmioNavigationScrollHint
import io.github.neoruaa.glasmio.scaffold.navigation.GlasmioDecoratedNavDisplay
import io.github.neoruaa.glasmio.scaffold.navigation.GlasmioNavHeaderMotion
import io.github.neoruaa.glasmio.scaffold.navigation.iosPopTransitionSpec
import io.github.neoruaa.glasmio.scaffold.navigation.iosPredictivePopTransitionSpec
import io.github.neoruaa.glasmio.scaffold.navigation.iosTransitionSpec
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioNavigationScrollState
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioSearchTransition
import io.github.neoruaa.glasmio.ui.GlasmioBottomToolbar
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioProgressView
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import kotlinx.coroutines.delay
import java.io.File

private const val SEARCH = "search"

/** Keys look like "Browse:2:17": tab, depth in its stack, unique number. */
private fun tabOf(key: Any) = key.toString().substringBefore(':')

private fun AnimatedContentTransitionScope<Scene<String>>.changesTab(): Boolean =
    tabOf(initialState.entries.last().contentKey) != tabOf(targetState.entries.last().contentKey)

@Composable
fun TreexApp(model: AppModel) {
    val colors = GlasmioTheme.colors
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current.density
    var dialog by remember { mutableStateOf<Dialog?>(null) }

    val stack = model.stacks.getValue(model.tab)
    val currentKey = model.currentKey
    val page = model.currentPage
    val headers = remember { HashMap<String, HeaderState>() }
    fun header(key: String) = headers.getOrPut(key) { HeaderState() }

    val wallpaper = rememberWallpaper(LocalLook.current.wallpaper)
    var query by remember { mutableStateOf(TextFieldValue()) }
    var searchSource by remember { mutableStateOf<Rect?>(null) }
    val searchTransition = rememberGlasmioSearchTransition(model.searching)
    LaunchedEffect(model.searching) { if (!model.searching) query = TextFieldValue() }

    val scroll = rememberGlasmioNavigationScrollState(scrollState = header(currentKey).list, enabled = !model.searching)

    val backdrop = rememberLayerBackdrop()
    val bottomBackdrop = rememberSharedGlassBackdrop(backdrop, backdrop)
    val barStyle = glasmioNavigationBarStyle()
    val barInsets = WindowInsets.navigationBars
    val barMargin = glasmioNavigationBarBottomMargin(barInsets)
    val bottomSpace = barInsets.asPaddingValues().calculateBottomPadding() + barStyle.surfaceHeight + barMargin

    val motion = remember {
        GlasmioNavHeaderMotion(currentKey) { from, to, pop ->
            if (tabOf(from) != tabOf(to)) GlasmioNavigationOperation.Tab
            else if (pop) GlasmioNavigationOperation.Pop else GlasmioNavigationOperation.Push
        }
    }

    GlasmioFloatingSearch(
        active = model.searching,
        query = query,
        onQueryChange = { query = it; model.search(it.text) },
        onSearch = {},
        onDismiss = { model.closeSearch() },
        placeholder = "Имя файла",
        cancelLabel = "Отмена",
        backdrop = backdrop,
        handleBack = true,
        transition = searchTransition,
        sourceBoundsInWindow = searchSource,
        results = { padding -> if (model.searching) SearchResults(model, padding) },
    ) {
        GlasmioNavigationBackMenu(
            backStack = stack,
            pageTitle = { model.titleOf(model.pageOf(it)) },
            onBackStackChange = { model.pop(it.size) },
            backdrop = backdrop,
            backLabel = "Назад",
        ) { backAction ->
            Box(Modifier.fillMaxSize()) {
                GlasmioNavigationScaffold(
                    contentBackdrop = backdrop,
                    motion = motion,
                    header = { entry ->
                        val key = entry as String
                        val state = header(key)
                        GlasmioHeaderSpec(
                            title = model.titleOf(model.pageOf(key)),
                            leading = if (key.split(':')[1] == "0") emptyList()
                            else listOf(GlasmioHeaderGroup("navigation", listOf(backAction(key)))),
                            trailing = if (state.actions.isEmpty()) emptyList()
                            else listOf(GlasmioHeaderGroup("primary", state.actions)),
                            scrollState = state.scroll,
                        )
                    },
                ) { headerPadding ->
                    val provider: (String) -> NavEntry<String> = { entryKey ->
                        NavEntry(key = entryKey, contentKey = entryKey) {
                            GlasmioBackdropHost(sampledColor = GlasmioTheme.colors.groupedBackground, modifier = Modifier.fillMaxSize()) {
                                Wallpaper(wallpaper.value)
                                Box(
                                    Modifier.fillMaxSize().then(
                                        if (model.currentKey == entryKey) Modifier.nestedScroll(scroll.nestedScrollConnection)
                                        else Modifier,
                                    ),
                                ) {
                                    val frame = Frame(header(entryKey), headerPadding, bottomSpace)
                                    when (val target = model.pageOf(entryKey)) {
                                        Page.Home -> HomePage(model, frame)
                                        Page.Settings -> SettingsPage(model, frame)
                                        is Page.Folder -> FolderPage(model, entryKey, target.path, frame) { dialog = it }
                                        is Page.Console -> ConsolePage(model, frame)
                                        Page.LookSettings -> LookPage(model, frame)
                                        is Page.Usage -> UsagePage(model, target.path, frame) { dialog = it }
                                        Page.Duplicates -> DuplicatesPage(model, frame) { dialog = it }
                                        Page.Bin -> BinPage(model, frame) { dialog = it }
                                        Page.Apps -> AppsPage(model, frame) { dialog = it }
                                    }
                                }
                                GlasmioPageTitle(entryKey)
                            }
                        }
                    }
                    // Every tab decorates its own stack, so a parked page keeps its state.
                    val entries = Tab.entries.associateWith { tab ->
                        key(tab) {
                            rememberDecoratedNavEntries(
                                backStack = model.stacks.getValue(tab),
                                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                                entryProvider = provider,
                            )
                        }
                    }
                    GlasmioDecoratedNavDisplay<String>(
                        motion = motion,
                        entries = if (model.tab == Tab.Browse) entries.getValue(Tab.Browse)
                        else listOf(entries.getValue(Tab.Browse).last()) + entries.getValue(model.tab),
                        modifier = Modifier.fillMaxSize(),
                        retainedTabKeys = Tab.entries.map { model.stacks.getValue(it).first() }.toSet(),
                        // This handler outranks the search's own one, so it closes search and selection first.
                        onBack = {
                            when {
                                model.searching -> model.closeSearch()
                                model.isSelecting -> model.clearSelection()
                                model.stacks.getValue(model.tab).size > 1 -> model.pop()
                                else -> model.selectTab(Tab.Browse)
                            }
                        },
                        swipeBackEnabled = !model.searching && !model.isSelecting,
                        transitionSpec = {
                            if (model.turbo) EnterTransition.None togetherWith ExitTransition.None
                            else if (changesTab()) fadeIn() togetherWith fadeOut()
                            else iosTransitionSpec<String>(direction, density).invoke(this)
                        },
                        popTransitionSpec = {
                            if (model.turbo) EnterTransition.None togetherWith ExitTransition.None
                            else if (changesTab()) fadeIn() togetherWith fadeOut()
                            else iosPopTransitionSpec<String>(direction, density).invoke(this)
                        },
                        predictivePopTransitionSpec = { edge ->
                            if (model.turbo) EnterTransition.None togetherWith ExitTransition.None
                            else if (changesTab()) fadeIn() togetherWith fadeOut()
                            else iosPredictivePopTransitionSpec<String>(direction, density).invoke(this, edge)
                        },
                    )
                    BackHandler(model.isSelecting) { model.clearSelection() }
                }

                val morph = searchTransition.progressState.value.coerceIn(0f, 1f)
                GlasmioBackdropProvider(bottomBackdrop) {
                    Column(
                        Modifier.align(Alignment.BottomCenter).imePadding()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = if (page is Page.Console) 96.dp else bottomSpace + 10.dp)
                            .graphicsLayer { alpha = 1f - morph },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Message(model)
                        TaskCard(model)
                        if (!model.searching) PickBar(model)
                        if (!model.searching) ClipBar(model)
                    }
                    if (page !is Page.Console && !(model.searching && morph >= 1f)) {
                        val bar = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .padding(horizontal = GlasmioAdaptiveNavigationDefaults.PortraitLayoutSideMargin)
                            .padding(bottom = barMargin)
                        if (model.isSelecting) {
                            SelectionBar(model, bar.windowInsetsPadding(barInsets)) { dialog = it }
                        } else {
                            GlasmioNavigationBarWithTrailingItem(
                                items = listOf(
                                    GlasmioTabItem(Tab.Browse.name, "Обзор", SfSymbol.House),
                                    GlasmioTabItem(Tab.Settings.name, "Настройки", SfSymbol.Gearshape),
                                ),
                                trailingItem = GlasmioTabItem(SEARCH, "Поиск", SfSymbol.Search),
                                selectedKey = model.tab.name,
                                onSelected = { if (it == SEARCH) model.openSearch() else model.selectTab(Tab.valueOf(it)) },
                                onReselect = { if (it != SEARCH) model.selectTab(Tab.valueOf(it)) },
                                onExpand = scroll::expand,
                                compactProgress = scroll.compactProgress,
                                style = barStyle,
                                backdrop = bottomBackdrop,
                                onItemBoundsChanged = { item, bounds -> if (item == SEARCH) searchSource = bounds },
                                modifier = bar.graphicsLayer {
                                    alpha = 1f - morph
                                    scaleX = 1f - .08f * morph
                                    scaleY = scaleX
                                    transformOrigin = TransformOrigin(1f, 1f)
                                }.glasmioNavigationScrollHint(scroll.scrollHintProgress).windowInsetsPadding(barInsets),
                            )
                        }
                    }
                    Dialogs(model, dialog, { dialog = it }) { dialog = null }
                }
            }
        }
    }
}

@Composable
private fun SelectionBar(model: AppModel, modifier: Modifier, show: (Dialog) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val folder = (model.currentPage as? Page.Folder)?.path ?: return
    if (model.picker != null) {
        GlasmioBottomToolbar(modifier) {
            Row(Modifier.fillMaxWidth(), Arrangement.Center) {
                GlasmioButton(onClick = { model.pick(model.selectedRoots()) }) {
                    Text("Выбрать (${model.selection.size})", color = GlasmioTheme.colors.accent, style = GlasmioTheme.textStyles.headline)
                }
            }
        }
        return
    }
    val archive = com.qwenz.treex.fs.Zip.isInside(folder)
    val count = model.selection.size
    GlasmioBottomToolbar(modifier) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceAround, Alignment.CenterVertically) {
            ToolbarAction("doc.on.doc", "Копировать", count > 0) { model.take(move = false) }
            if (archive) {
                ToolbarAction("arrow.up.bin", "Распаковать", count > 0) {
                    val target = File(com.qwenz.treex.fs.Zip.archiveOf(folder)).parent ?: return@ToolbarAction
                    model.extract(model.selectedRoots(), target)
                }
            } else {
                ToolbarAction("scissors", "Вырезать", count > 0) { model.take(move = true) }
                ToolbarAction("trash", "Удалить", count > 0, destructive = true) { show(Dialog.Delete(model.selectedRoots())) }
                ToolbarAction("square.and.arrow.up", "Отправить", count > 0) {
                    shareFiles(context, model.selectedRoots().map(::File)) { model.message = it }
                }
                ToolbarAction("pencil", "Имя", count > 0) {
                    val roots = model.selectedRoots()
                    show(if (roots.size == 1) Dialog.Rename(roots[0]) else Dialog.RenameMany(roots))
                }
                ToolbarAction("ellipsis.circle", "Ещё действия", count > 0) { show(Dialog.More(model.selectedRoots())) }
            }
        }
    }
}

@Composable
private fun ToolbarAction(
    icon: String,
    label: String,
    enabled: Boolean,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = GlasmioTheme.colors
    val color = when {
        !enabled -> colors.tertiaryContent
        destructive -> colors.destructive
        else -> colors.content
    }
    Box(Modifier.clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 14.dp)) {
        SfIcon(icon, label, tint = color, size = 22.dp)
    }
}

@Composable
private fun ClipBar(model: AppModel) {
    val clip = model.clip ?: return
    if (model.isSelecting || model.currentFolder == null) return
    val colors = GlasmioTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GlasmioButton(onClick = { model.paste() }) {
            Text("Вставить (${clip.paths.size})", color = colors.accent, style = GlasmioTheme.textStyles.headline)
        }
        GlasmioButton(onClick = { model.dropClip() }) {
            Text("Отмена", color = colors.content, style = GlasmioTheme.textStyles.headline)
        }
    }
}

@Composable
private fun PickBar(model: AppModel) {
    val request = model.picker ?: return
    if (model.isSelecting) return
    val colors = GlasmioTheme.colors
    GlassSurface(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (request.multiple) "Выберите файлы" else "Выберите файл",
                Modifier.weight(1f),
                style = GlasmioTheme.textStyles.headline,
                color = colors.content,
            )
            GlasmioButton(onClick = request.onCancel) { Text("Отмена", color = colors.content) }
        }
    }
}

@Composable
private fun Message(model: AppModel) {
    val text = model.message ?: return
    LaunchedEffect(text) {
        delay(4000)
        model.message = null
    }
    GlassSurface(Modifier.clickable { model.message = null }) {
        Text(
            text,
            Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            style = GlasmioTheme.textStyles.subheadline,
            color = GlasmioTheme.colors.content,
        )
    }
}

@Composable
private fun TaskCard(model: AppModel) {
    val task = model.task ?: return
    val colors = GlasmioTheme.colors
    GlassSurface(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(task.title, style = GlasmioTheme.textStyles.headline, color = colors.content)
                Text(
                    task.item,
                    style = GlasmioTheme.textStyles.caption1,
                    color = colors.secondaryContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                task.progress?.let {
                    GlasmioProgressView(progress = it.coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            GlasmioButton(onClick = { model.cancelTask() }) { Text("Стоп", color = colors.content) }
        }
    }
}
