package com.qwenz.treex.ui

import com.qwenz.treex.fs.largest
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Arrangement
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import com.qwenz.treex.Page
import com.qwenz.treex.fs.Node
import com.qwenz.treex.fs.entryOf
import com.qwenz.treex.fs.treemap
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderAction
import java.io.File

private const val BLOCKS = 16
private const val ROWS = 100
private const val BIG = 50

@Composable
private fun RowScope.Mode(title: String, chosen: Boolean, onClick: () -> Unit) {
    val colors = GlasmioTheme.colors
    Box(
        Modifier.weight(1f)
            .clip(CircleShape)
            .background(if (chosen) colors.accent else colors.elevatedBackground)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, style = GlasmioTheme.textStyles.subheadline, color = if (chosen) Color.White else colors.content)
    }
}

/** One colour per block, shared between the map and the list under it. */
private fun colorOf(index: Int): Color = Color.hsv((212f + index * 47f) % 360f, .62f, .74f)

/** What takes the space: a map where area means size, then the same as a list. */
@Composable
fun UsagePage(model: AppModel, path: String, frame: Frame, show: (Dialog) -> Unit) {
    val context = LocalContext.current
    val colors = GlasmioTheme.colors
    LaunchedEffect(path, model.revision) { model.measureUsage(path) }
    val actions = remember(path) {
        listOf(
            GlasmioHeaderAction("rescan", "arrow.clockwise", "Пересчитать", { model.measureUsage(path, again = true) }) {
                SfIcon("arrow.clockwise", null)
            },
        )
    }
    SideEffect { frame.header.actions = actions }

    val root = model.usage
    val node = remember(root, path) { root?.find(path) }
    val children = remember(node) { node?.children.orEmpty().filter { it.size > 0 } }
    val scanning = model.scanning
    var byFile by remember(path) { mutableStateOf(false) }
    val big = remember(node, byFile, model.revision) {
        if (byFile) node?.largest(BIG).orEmpty().filter { it.size > 0 && File(it.path).exists() } else emptyList()
    }
    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)
    fun open(child: Node) {
        if (child.isDirectory) model.open(Page.Usage(child.path)) else model.openEntry(entryOf(File(child.path)), context)
    }

    ListPage(model.titleOf(Page.Usage(path)), frame) {
        if (scanning != null) item("scanning") { Note("Считаю размеры… $scanning") }
        if (node == null) return@ListPage
        item("total") {
            Text(
                "Занято файлами: ${size(node.size)}",
                Modifier.padding(start = 4.dp, bottom = 12.dp),
                style = GlasmioTheme.textStyles.headline,
                color = colors.secondaryContent,
            )
        }
        if (children.isEmpty()) {
            item("empty") { Note("Здесь пусто") }
            return@ListPage
        }
        item("mode") {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
                Mode("Папки", !byFile) { byFile = false }
                Mode("Большие файлы", byFile) { byFile = true }
            }
        }
        if (byFile) {
            items(big.size, key = { big[it].path }) { index ->
                val file = big[index]
                Row(
                    Modifier.card(index == 0, index == big.lastIndex, colors.elevatedBackground)
                        .separator(index > 0, colors.separator, 62.dp)
                        .clickable { open(file) }
                        .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EntryIcon(entryOf(File(file.path)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(file.name, style = GlasmioTheme.textStyles.body, color = colors.content, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        Text(
                            size(file.size) + "  " + File(file.path).parent.orEmpty().removePrefix("/storage/emulated/0"),
                            style = GlasmioTheme.textStyles.caption1,
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(Modifier.clickable { show(Dialog.Delete(listOf(file.path))) }.padding(12.dp)) {
                        SfIcon("trash", "Удалить ${file.name}", tint = colors.destructive, size = 20.dp)
                    }
                }
            }
            return@ListPage
        }
        item("map") {
            val shown = children.take(BLOCKS)
            val rest = children.drop(BLOCKS).sumOf { it.size }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 20.dp).height(320.dp).clip(RoundedCornerShape(22.dp))) {
                val width = maxWidth.value
                // Everything small goes into one last block, kept in size order.
                val sizes = (shown.map { it.size } + rest).filter { it > 0 }.sortedDescending()
                val blocks = treemap(sizes, width, 320f)
                val order = (shown.map { it to it.size } + (null to rest)).filter { it.second > 0 }
                    .sortedByDescending { it.second }
                order.forEachIndexed { index, (child, bytes) ->
                    val block = blocks[index]
                    val color = if (child == null) colors.secondaryContent.copy(alpha = .5f) else colorOf(shown.indexOf(child))
                    val name = child?.name ?: "Остальное"
                    Box(
                        Modifier.offset(block.x.dp, block.y.dp)
                            .size(block.width.dp, block.height.dp)
                            .padding(1.5.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(color)
                            .semantics { contentDescription = "Блок $name" }
                            .clickable(enabled = child != null) { child?.let(::open) },
                    ) {
                        if (block.width > 62 && block.height > 40) {
                            Column(Modifier.padding(7.dp)) {
                                Text(name, style = GlasmioTheme.textStyles.caption1, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(size(bytes), style = GlasmioTheme.textStyles.caption1, color = Color.White.copy(alpha = .8f), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        val listed = children.take(ROWS)
        items(listed.size, key = { listed[it].path }) { index ->
            val child = listed[index]
            Row(
                Modifier.card(index == 0, index == listed.lastIndex, colors.elevatedBackground)
                    .separator(index > 0, colors.separator, 46.dp)
                    .clickable { open(child) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(14.dp).clip(CircleShape).background(if (index < BLOCKS) colorOf(index) else colors.tertiaryContent))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(
                            child.name,
                            Modifier.weight(1f),
                            style = GlasmioTheme.textStyles.body,
                            color = colors.content,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        Text(size(child.size), style = GlasmioTheme.textStyles.subheadline, color = colors.secondaryContent)
                    }
                    // Length against the biggest neighbour.
                    Box(
                        Modifier.padding(top = 6.dp)
                            .fillMaxWidth((child.size.toFloat() / listed[0].size).coerceIn(.01f, 1f))
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(colors.accent),
                    )
                }
                if (child.isDirectory) {
                    Spacer(Modifier.width(8.dp))
                    SfIcon("chevron.right", null, tint = colors.tertiaryContent, size = 14.dp)
                }
            }
        }
    }
}
