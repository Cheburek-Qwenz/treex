package com.qwenz.treex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import io.github.neoruaa.glasmio.core.GlasmioTheme
import java.io.File

@Composable
fun SearchResults(model: AppModel, padding: PaddingValues) {
    val context = LocalContext.current
    val colors = GlasmioTheme.colors
    val root = model.searchRoot
    val results = model.results
    Box(Modifier.fillMaxSize().background(colors.groupedBackground)) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = padding) {
            if (model.canSearchInside) item("inside") {
                Segments(listOf("По именам", "Внутри файлов"), if (model.insideFiles) 1 else 0, Modifier.padding(bottom = 10.dp)) {
                    model.chooseInsideFiles(it == 1)
                }
            }
            items(results.size, key = { results[it].path }) { index ->
                val entry = results[index]
                Row(
                    Modifier.fillMaxWidth()
                        .card(index == 0, index == results.lastIndex, colors.elevatedBackground)
                        .clickable {
                            model.openEntry(entry, context)
                            model.closeSearch()
                        }
                        .padding(start = 12.dp)
                        .height(62.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val folder = File(entry.path).parent.orEmpty().removePrefix(root).removePrefix("/")
                    EntryBody(entry, false, entry.name, model.foundLines[entry.path] ?: folder.ifEmpty { model.titleOfPath(root) })
                }
            }
            if (results.isEmpty()) {
                item {
                    Note(
                        when {
                            model.query.isBlank() -> "Ищу в папке «${model.titleOfPath(root)}» и во всех вложенных"
                            model.searchRunning -> "Ищу…"
                            else -> "Ничего не найдено. Проверьте написание."
                        },
                    )
                }
            }
        }
    }
}
