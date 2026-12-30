package com.qwenz.treex.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qwenz.treex.AppModel
import com.qwenz.treex.Page
import com.qwenz.treex.RootState
import com.qwenz.treex.fs.Zip
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioBottomToolbar
import io.github.neoruaa.glasmio.ui.GlasmioButton
import java.io.File

/** The bar that replaces the tabs while files are selected. Every button is named. */
@Composable
fun SelectionBar(model: AppModel, modifier: Modifier, show: (Dialog) -> Unit) {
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
    val archive = Zip.isInside(folder)
    val any = model.selection.isNotEmpty()
    GlasmioBottomToolbar(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Action("doc.on.doc", "Копировать", any) { model.take(move = false) }
            if (archive) {
                Action("arrow.up.bin", "Распаковать", any) {
                    val target = File(Zip.archiveOf(folder)).parent ?: return@Action
                    model.extract(model.selectedRoots(), target)
                }
            } else {
                Action("scissors", "Вырезать", any) { model.take(move = true) }
                Action("trash", "Удалить", any, destructive = true) { show(Dialog.Delete(model.selectedRoots())) }
                Action("pencil", "Имя", any) {
                    val roots = model.selectedRoots()
                    show(if (roots.size == 1) Dialog.Rename(roots[0]) else Dialog.RenameMany(roots))
                }
                MoreAction(model, any, show)
            }
        }
    }
}

/** "Ещё" opens a menu right above its button. */
@Composable
private fun RowScope.MoreAction(model: AppModel, enabled: Boolean, show: (Dialog) -> Unit) {
    val context = LocalContext.current
    val menus = LocalMenus.current
    val open = { menus.open(atBottom = true) { close -> MoreMenu(model, context, show, close) } }
    Action("ellipsis", "Ещё", enabled, anchor = if (enabled) Modifier.menuAnchor(open) else Modifier, onClick = open)
}

@Composable
private fun MoreMenu(model: AppModel, context: Context, show: (Dialog) -> Unit, close: () -> Unit) {
    val paths = model.selectedRoots()
    if (paths.isEmpty()) return
    val single = paths.singleOrNull()
    val file = single?.let(::File)?.takeUnless { it.isDirectory }
    val folders = paths.all { File(it).isDirectory }
    val archive = file != null && Zip.canOpen(file.name)
    val favorite = paths.all { it in model.favorites }

    @Composable
    fun item(title: String, icon: String, action: () -> Unit) = MenuRow(title, icon) { close(); action() }

    if (paths.none { File(it).isDirectory }) {
        item("Отправить", "square.and.arrow.up") { shareFiles(context, paths.map(::File)) { model.message = it } }
    }
    if (archive) {
        item("Распаковать", "arrow.up.bin") { file!!.parent?.let { model.extract(listOf(Zip.root(file.path)), it) } }
        item("Открыть как папку", "folder") { model.openFolder(Zip.root(file!!.path)) }
    }
    if (file != null && file.extension.lowercase() == "apk") {
        item("Разобрать APK", "shippingbox") { model.open(Page.Apk(file.path)) }
    }
    if (file != null && file.extension.lowercase() == "sh") {
        item("Запустить скрипт", "play") { model.runScript(file.path) }
    }
    item("Сжать в ZIP", "doc.zipper") { show(Dialog.Compress(paths)) }
    item("Копировать путь", "doc.on.clipboard") {
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("path", paths.joinToString("\n")))
        model.message = "Путь скопирован"
        model.clearSelection()
    }
    if (folders) {
        item(if (favorite) "Убрать из избранного" else "В избранное", if (favorite) "star.slash" else "star") {
            // Only those that are not in the wanted state yet are switched.
            paths.filter { (it in model.favorites) == favorite }.forEach(model::toggleFavorite)
            model.clearSelection()
        }
    }
    if (file != null) item("HEX-просмотр", "number") { model.open(Page.Hex(file.path)) }
    if (single != null && model.rootState is RootState.On) item("Права доступа", "lock") { show(Dialog.Mode(single)) }
    item("Свойства", "info.circle") { show(Dialog.Info(paths)) }
}

@Composable
private fun RowScope.Action(
    icon: String,
    label: String,
    enabled: Boolean,
    destructive: Boolean = false,
    anchor: Modifier = Modifier,
    onClick: () -> Unit,
) = ActionFace(icon, label, enabled, destructive, Modifier.weight(1f).then(anchor), onClick)

@Composable
private fun ActionFace(
    icon: String,
    label: String,
    enabled: Boolean,
    destructive: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = GlasmioTheme.colors
    val color = when {
        !enabled -> colors.tertiaryContent
        destructive -> colors.destructive
        else -> colors.content
    }
    Column(
        modifier.fillMaxHeight().clickable(enabled = enabled, onClick = onClick),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SfIcon(icon, null, tint = color, size = 21.dp)
        Text(label, color = color, style = GlasmioTheme.textStyles.caption2.copy(fontSize = 10.5.sp), maxLines = 1, softWrap = false)
    }
}
