package com.qwenz.treex.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qwenz.treex.Density
import com.qwenz.treex.fs.Entry
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon

/** One line of the grid view. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tiles(
    entries: List<Entry>,
    columns: Int,
    selection: Set<String>,
    opacity: (Entry) -> Float,
    onClick: (Entry) -> Unit,
    onLongClick: ((Entry) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = GlasmioTheme.colors
    val icon = when (LocalLook.current.density) {
        Density.Compact -> 44.dp
        Density.Normal -> 52.dp
        Density.Large -> 72.dp
    }
    Row(modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        for (entry in entries) {
            val selected = entry.path in selection
            Column(
                Modifier.weight(1f)
                    .alpha(opacity(entry))
                    .padding(2.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) colors.accent.copy(alpha = .18f) else Color.Transparent)
                    .combinedClickable(onClick = { onClick(entry) }, onLongClick = onLongClick?.let { held -> { held(entry) } })
                    .padding(horizontal = 2.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    EntryIcon(entry, size = icon)
                    if (selected) {
                        Box(Modifier.clip(CircleShape).background(colors.accent).padding(4.dp)) {
                            SfIcon("checkmark", "Выбрано", tint = Color.White, size = 12.dp)
                        }
                    }
                }
                Text(
                    entry.name,
                    Modifier.padding(top = 6.dp),
                    style = GlasmioTheme.textStyles.caption1,
                    color = colors.content,
                    textAlign = TextAlign.Center,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        repeat(columns - entries.size) { Spacer(Modifier.weight(1f)) }
    }
}
