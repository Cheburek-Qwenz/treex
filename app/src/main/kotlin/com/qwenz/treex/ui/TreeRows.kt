package com.qwenz.treex.ui

import android.text.format.Formatter
import android.util.LruCache
import androidx.compose.runtime.produceState
import com.qwenz.treex.fs.Zip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qwenz.treex.Density
import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.TreeRow
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Indent = 20.dp
private val Toggle = 36.dp
private val Edge = 6.dp
private val dates = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.forLanguageTag("ru"))

fun formatDate(millis: Long): String =
    if (millis <= 0) "" else dates.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/** One slice of an inset grouped list, so a lazy list still looks like a single card. */
@Composable
fun Modifier.card(first: Boolean, last: Boolean, color: Color): Modifier {
    val radius = (LocalSurfaces.current.corners - 2f).coerceAtLeast(0f).dp
    val top = if (first) radius else 0.dp
    val bottom = if (last) radius else 0.dp
    return clip(RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
        .background(color)
}

fun Modifier.separator(shown: Boolean, color: Color, inset: Dp = 58.dp) = if (!shown) this else drawBehind {
    val start = inset.toPx()
    drawLine(color, Offset(start, size.height - .5f), Offset(size.width - 16.dp.toPx(), size.height - .5f), 1f)
}

/** Branch lines: a trunk per open ancestor level and an elbow into this row. */
private fun Modifier.branches(row: TreeRow, color: Color) = if (row.depth == 0) this else drawBehind {
    val stroke = 1.5.dp.toPx()
    fun x(level: Int) = (Edge + Indent * level + Toggle / 2).toPx()
    for (level in 0 until row.depth - 1) {
        if (row.guides and (1L shl level) != 0L) {
            drawLine(color, Offset(x(level), 0f), Offset(x(level), size.height), stroke)
        }
    }
    val own = x(row.depth - 1)
    val middle = size.height / 2
    drawLine(color, Offset(own, 0f), Offset(own, if (row.isLast) middle else size.height), stroke)
    val reach = if (row.entry.isDirectory) 8.dp.toPx() else 24.dp.toPx()
    drawLine(color, Offset(own, middle), Offset(own + reach, middle), stroke)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRow(
    row: TreeRow,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onToggle: () -> Unit,
    first: Boolean,
    last: Boolean,
    modifier: Modifier = Modifier,
    showHidden: Boolean = false,
) {
    val colors = GlasmioTheme.colors
    val look = LocalLook.current
    val height = when (look.density) {
        Density.Compact -> 44.dp
        Density.Normal -> 54.dp
        Density.Large -> 68.dp
    }
    Row(
        modifier
            .fillMaxWidth()
            .card(first, last, if (selected) colors.accent.copy(alpha = .14f) else colors.elevatedBackground)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .branches(row, if (look.treeLines) colors.accent.copy(alpha = .38f) else Color.Transparent)
            .separator(!last, colors.separator)
            .padding(start = Indent * row.depth)
            .heightIn(min = height),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.entry.isDirectory) {
            val angle by animateFloatAsState(if (row.expanded) 90f else 0f, label = "branch")
            val action = if (row.expanded) "Свернуть" else "Развернуть"
            Box(
                Modifier.size(Toggle, height).clickable(onClick = onToggle),
                contentAlignment = Alignment.Center,
            ) {
                SfIcon(
                    "chevron.right",
                    "$action ${row.entry.name}",
                    Modifier.rotate(angle),
                    tint = colors.secondaryContent,
                    size = 14.dp,
                )
            }
        } else {
            Spacer(Modifier.width(Toggle))
        }
        val detail = when {
            look.density == Density.Compact -> null
            !row.entry.isDirectory -> if (look.showDate) formatDate(row.entry.modified) else null
            else -> folderDetail(row.entry, showHidden, counting = !look.lite, dated = look.showDate)
        }
        EntryBody(row.entry, selected, row.entry.name, detail)
        if (row.entry.isDirectory) {
            SfIcon("chevron.forward", null, Modifier.padding(end = 14.dp), tint = colors.tertiaryContent, size = 13.dp)
        }
    }
}

/** Visible and all names inside a folder; reading them again only if the folder changed. */
private val counts = LruCache<String, Pair<Int, Int>>(4000)

fun objects(count: Int): String {
    val word = when {
        count % 10 == 1 && count % 100 != 11 -> "объект"
        count % 10 in 2..4 && count % 100 !in 12..14 -> "объекта"
        else -> "объектов"
    }
    return "$count $word"
}

@Composable
private fun folderDetail(entry: Entry, showHidden: Boolean, counting: Boolean, dated: Boolean): String {
    val key = "${entry.path}:${entry.modified}"
    val count by produceState<Pair<Int, Int>?>(counts.get(key), key, counting) {
        if (value == null && counting && !Zip.isInside(entry.path)) {
            value = withContext(Dispatchers.IO) {
                File(entry.path).list()?.let { names -> names.count { !it.startsWith(".") } to names.size }
            }?.also { counts.put(key, it) }
        }
    }
    val inside = count?.let { objects(if (showHidden) it.second else it.first) }
    return listOfNotNull(inside, formatDate(entry.modified).takeIf { dated && it.isNotEmpty() }).joinToString(", ")
}

@Composable
fun androidx.compose.foundation.layout.RowScope.EntryBody(
    entry: Entry,
    selected: Boolean,
    title: String,
    detail: String?,
) {
    val colors = GlasmioTheme.colors
    val context = LocalContext.current
    val density = LocalLook.current.density
    val icon = when (density) {
        Density.Compact -> 28.dp
        Density.Normal -> 34.dp
        Density.Large -> 44.dp
    }
    if (selected) {
        Box(Modifier.size(icon), contentAlignment = Alignment.Center) {
            SfIcon("checkmark.circle.fill", "Выбрано", tint = colors.accent, size = 26.dp)
        }
    } else {
        EntryIcon(entry, size = icon)
    }
    Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = if (density == Density.Compact) 2.dp else 6.dp)) {
        Text(
            title,
            style = GlasmioTheme.textStyles.body,
            color = if (entry.isHidden) colors.secondaryContent else colors.content,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!detail.isNullOrEmpty()) {
            Text(
                detail,
                style = GlasmioTheme.textStyles.caption1,
                color = colors.secondaryContent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (!entry.isDirectory && LocalLook.current.showSize) {
        val size = remember(entry.size) { Formatter.formatShortFileSize(context, entry.size) }
        Text(
            size,
            Modifier.padding(end = 12.dp),
            style = GlasmioTheme.textStyles.footnote.copy(fontFeatureSettings = "tnum"),
            color = colors.secondaryContent,
            maxLines = 1,
        )
    }
}

