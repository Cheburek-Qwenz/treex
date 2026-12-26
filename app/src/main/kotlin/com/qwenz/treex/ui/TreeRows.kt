package com.qwenz.treex.ui

import android.text.format.Formatter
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
private val Edge = 8.dp
private val dates = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.forLanguageTag("ru"))

fun formatDate(millis: Long): String =
    if (millis <= 0) "" else dates.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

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
    onLongClick: () -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GlasmioTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .branches(row, colors.accent.copy(alpha = .38f))
            .padding(horizontal = Edge)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.accent.copy(alpha = .14f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = Indent * row.depth)
            .heightIn(min = 54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.entry.isDirectory) {
            val angle by animateFloatAsState(if (row.expanded) 90f else 0f, label = "branch")
            val action = if (row.expanded) "Свернуть" else "Развернуть"
            Box(
                Modifier.size(Toggle, 54.dp).clickable(onClick = onToggle),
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
        EntryBody(row.entry, selected, row.entry.name, if (row.entry.isDirectory) null else formatDate(row.entry.modified))
    }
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
    if (selected) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            SfIcon("checkmark.circle.fill", "Выбрано", tint = colors.accent, size = 26.dp)
        }
    } else {
        EntryIcon(entry)
    }
    Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp)) {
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
    if (!entry.isDirectory) {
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

/** One step of the path from the storage root down to the open folder. */
@Composable
fun TrunkRow(title: String, level: Int, onClick: () -> Unit) {
    val colors = GlasmioTheme.colors
    val step: Dp = 18.dp
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                if (level == 0) return@drawBehind
                val x = (26.dp + step * (level - 1)).toPx()
                val middle = size.height / 2
                val line = colors.accent.copy(alpha = .55f)
                drawLine(line, Offset(x, 0f), Offset(x, middle), 1.5.dp.toPx())
                drawLine(line, Offset(x, middle), Offset(x + 10.dp.toPx(), middle), 1.5.dp.toPx())
            }
            .clickable(onClick = onClick)
            .padding(start = 20.dp + step * level, end = 20.dp)
            .height(38.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = GlasmioTheme.textStyles.subheadline, color = colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
