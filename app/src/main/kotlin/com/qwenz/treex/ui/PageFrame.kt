package com.qwenz.treex.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.IosPageHorizontalPadding
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderAction
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderScrollState
import io.github.neoruaa.glasmio.scaffold.GlasmioPageBody
import io.github.neoruaa.glasmio.scaffold.glasmioHorizontalContentPadding
import io.github.neoruaa.glasmio.scaffold.glasmioHorizontalEdgeToEdge
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioFlingBehavior
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderCollapseState
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderScrollEdgeState

/** What the shared header needs to know about one page of the back stack. */
class HeaderState {
    var collapse by mutableStateOf<State<Float>?>(null)
    var list by mutableStateOf<ScrollableState?>(null)
    var actions by mutableStateOf(emptyList<GlasmioHeaderAction>())

    /** While files are selected: the header counts them and the back button becomes a cross. */
    var title by mutableStateOf<String?>(null)
    var closing by mutableStateOf<GlasmioHeaderAction?>(null)
    val scroll = GlasmioHeaderScrollState(collapseProgress = { collapse?.value ?: 0f })
}

class Frame(val header: HeaderState, val headerPadding: PaddingValues, val bottomSpace: Dp)

/** A grouped page with a large title that folds into the header, as in Glasmio's demo. */
@Composable
fun ListPage(
    title: String,
    frame: Frame,
    state: LazyListState = rememberLazyListState(),
    listModifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    val header = frame.header
    val collapse = rememberGlasmioHeaderCollapseState(state)
    val edge = rememberGlasmioHeaderScrollEdgeState(state)
    SideEffect { header.collapse = collapse }
    DisposableEffect(header, state) {
        header.list = state
        onDispose { if (header.list === state) header.list = null }
    }
    val body = PaddingValues(
        start = IosPageHorizontalPadding,
        top = frame.headerPadding.calculateTopPadding(),
        end = IosPageHorizontalPadding,
        bottom = frame.bottomSpace + 72.dp,
    )
    GlasmioPageBody(
        contentPadding = body,
        scrollBarState = state,
        // With a wallpaper the picture behind the page shows through.
        backgroundColor = if (LocalLook.current.wallpaper == 0L) GlasmioTheme.colors.groupedBackground else Color.Transparent,
        topBarBlurProgress = { edge.value },
    ) { padding ->
        LazyColumn(
            state = state,
            flingBehavior = rememberGlasmioFlingBehavior(),
            modifier = Modifier.fillMaxSize().glasmioHorizontalEdgeToEdge().consumeWindowInsets(padding).then(listModifier),
            contentPadding = glasmioHorizontalContentPadding(padding),
        ) {
            item("large-title") { LargeTitle(title, collapse) }
            content()
        }
    }
}

@Composable
private fun LargeTitle(title: String, collapse: State<Float>) {
    Text(
        title,
        style = GlasmioTheme.textStyles.largeTitle,
        fontWeight = FontWeight.Bold,
        color = GlasmioTheme.colors.content,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth()
            .graphicsLayer {
                val progress = collapse.value.coerceIn(0f, 1f)
                alpha = 1f - progress
                scaleX = 1f - .04f * progress
                scaleY = scaleX
                transformOrigin = TransformOrigin(0f, .5f)
            }
            .offset(y = (-10).dp)
            .padding(horizontal = 4.dp, vertical = 6.dp),
    )
}
