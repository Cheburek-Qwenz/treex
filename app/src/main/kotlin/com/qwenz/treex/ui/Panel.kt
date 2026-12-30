package com.qwenz.treex.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qwenz.treex.Material
import com.qwenz.treex.Motion
import com.qwenz.treex.Surfaces
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.InteractiveHighlight
import io.github.neoruaa.glasmio.glass.applyGlassDragScale
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import io.github.neoruaa.glasmio.glass.render.drawBackdrop
import io.github.neoruaa.glasmio.glass.render.effects.blur
import io.github.neoruaa.glasmio.glass.render.effects.lens
import io.github.neoruaa.glasmio.glass.render.effects.vibrancy
import io.github.neoruaa.glasmio.glass.render.highlight.Highlight
import io.github.neoruaa.glasmio.icons.SfIcon

val LocalSurfaces = compositionLocalOf { Surfaces() }

/** What lies under the menus and dialogs, for the ones that blur it. */
val LocalPanelBackdrop = compositionLocalOf<Backdrop> { emptyBackdrop() }

/**
 * The background of a floating panel. Only the glass kind looks at what is behind it.
 * The panel follows a dragging finger the way Glasmio's own windows do: it stretches, glows
 * under the touch and springs back.
 */
@Composable
private fun Modifier.elasticPanel(material: Material): Modifier {
    val surfaces = LocalSurfaces.current
    val scope = rememberCoroutineScope()
    val press = remember(scope) { InteractiveHighlight(animationScope = scope) }
    val strength = surfaces.stretch
    if (strength <= 0f) return panel(material, null)
    val stretch: GraphicsLayerScope.() -> Unit = {
        applyGlassDragScale(press.pressProgress * strength, press.offset * strength, allowPressOvershoot = true)
    }
    return panel(material, stretch)
        .clip(RoundedCornerShape(surfaces.corners.dp))
        .then(press.modifier)
        .then(press.gestureModifier)
}

@Composable
private fun Modifier.panel(material: Material, layer: (GraphicsLayerScope.() -> Unit)?): Modifier {
    val surfaces = LocalSurfaces.current
    val colors = GlasmioTheme.colors
    val base = colors.elevatedBackground.copy(alpha = 1f)
    val shape = RoundedCornerShape(surfaces.corners.dp)
    val edge = if (colors.isDark) Color.White.copy(alpha = .16f) else Color.Black.copy(alpha = .10f)
    fun Modifier.outlined() = if (surfaces.outline) border(1.dp, edge, shape) else this
    val moved = if (layer != null && material != Material.Glass) graphicsLayer(layer) else this
    return when (material) {
        Material.Glass -> drawBackdrop(
            backdrop = LocalPanelBackdrop.current,
            shape = { shape },
            layerBlock = layer,
            effects = {
                vibrancy()
                if (surfaces.blur > 0f) blur(surfaces.blur.dp.toPx())
                if (surfaces.lens > 0f) lens(16.dp.toPx() * surfaces.lens, 32.dp.toPx() * surfaces.lens)
            },
            highlight = if (surfaces.outline) ({ Highlight.Default }) else null,
            onDrawSurface = { drawRect(base.copy(alpha = surfaces.opacity * .78f)) },
        )
        Material.Clear -> moved.clip(shape).background(base.copy(alpha = surfaces.opacity)).outlined()
        Material.Solid -> moved.shadow(18.dp, shape).clip(shape).background(base).outlined()
    }
}

/** Grows a panel in once: a menu unfolds from its button, a window settles from slightly larger. */
@Composable
private fun Modifier.appear(origin: TransformOrigin, from: Float): Modifier {
    val motion = LocalSurfaces.current.motion
    if (motion == Motion.None) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, if (motion == Motion.Spring) spring(dampingRatio = .66f, stiffness = 420f) else tween(180))
    }
    // The smooth kind travels a third of the way, the springy one all of it.
    val start = if (motion == Motion.Spring) from else 1f + (from - 1f) * .3f
    return graphicsLayer {
        alpha = (progress.value * 2.5f).coerceIn(0f, 1f)
        scaleX = start + (1f - start) * progress.value
        scaleY = scaleX
        transformOrigin = origin
    }
}

/**
 * Scrolls only when the content does not fit. A scroll that is always on takes every vertical
 * drag for itself, and the panel could no longer be pulled.
 */
@Composable
private fun Modifier.scrollWhenNeeded(): Modifier {
    val state = rememberScrollState()
    return verticalScroll(state, enabled = state.maxValue > 0)
}

/** The one menu that can be open. It is drawn above everything by [MenuHost]. */
class Menus {
    class Spec(val atBottom: Boolean, val content: @Composable ColumnScope.(close: () -> Unit) -> Unit)

    var current by mutableStateOf<Spec?>(null)
        private set

    fun open(atBottom: Boolean = false, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
        current = Spec(atBottom, content)
    }

    fun close() {
        current = null
    }
}

val LocalMenus = compositionLocalOf { Menus() }

/** Under the header's buttons, or over the toolbar's last one. */
@Composable
fun MenuHost(menus: Menus) {
    val spec = menus.current ?: return
    BackHandler { menus.close() }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { menus.close() })
        Column(
            Modifier
                .align(if (spec.atBottom) Alignment.BottomEnd else Alignment.TopEnd)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(top = 52.dp, bottom = 78.dp)
                .appear(TransformOrigin(1f, if (spec.atBottom) 1f else 0f), from = .3f)
                .width(268.dp)
                .elasticPanel(LocalSurfaces.current.menus)
                .scrollWhenNeeded()
                .padding(vertical = 8.dp),
        ) {
            spec.content(this, menus::close)
        }
    }
}

@Composable
fun MenuRow(
    title: String,
    icon: String? = null,
    checked: Boolean = false,
    value: String? = null,
    trailing: String? = null,
    indent: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = GlasmioTheme.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 46.dp)
            .padding(start = if (indent) 30.dp else 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (checked) SfIcon("checkmark", "Выбрано", tint = colors.accent, size = 16.dp)
            else if (icon != null) SfIcon(icon, null, tint = colors.content, size = 19.dp)
        }
        Text(
            title,
            Modifier.weight(1f).padding(start = 12.dp),
            style = GlasmioTheme.textStyles.body,
            color = colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (value != null) Text(value, style = GlasmioTheme.textStyles.footnote, color = colors.secondaryContent, maxLines = 1)
        if (trailing != null) {
            Spacer(Modifier.width(6.dp))
            SfIcon(trailing, null, tint = colors.secondaryContent, size = 12.dp)
        }
    }
}

/** A row that opens into a group of rows right inside the menu. */
@Composable
fun MenuSection(title: String, icon: String, value: String, open: Boolean, onToggle: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = GlasmioTheme.colors
    MenuRow(title, icon, value = value, trailing = if (open) "chevron.down" else "chevron.right", onClick = onToggle)
    if (open) {
        Column(Modifier.fillMaxWidth().background(colors.content.copy(alpha = .05f)).padding(vertical = 4.dp), content = content)
    }
}

/** A row of equal choices for switching with one tap. */
@Composable
fun Segments(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val colors = GlasmioTheme.colors
    Row(
        modifier.fillMaxWidth().clip(CircleShape).background(colors.content.copy(alpha = .08f)).padding(3.dp),
        Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { index, title ->
            Box(
                Modifier.weight(1f).clip(CircleShape)
                    .background(if (index == selected) colors.accent else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    title,
                    style = GlasmioTheme.textStyles.footnote,
                    color = if (index == selected) Color.White else colors.content,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A centred window over a dimmed screen. */
@Composable
fun TreexDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    message: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!visible) return
    val colors = GlasmioTheme.colors
    BackHandler(onBack = onDismissRequest)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = LocalSurfaces.current.scrim))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismissRequest),
        )
        Column(
            Modifier.align(Alignment.Center)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(24.dp)
                .appear(TransformOrigin.Center, from = 1.18f)
                .width(320.dp)
                .elasticPanel(LocalSurfaces.current.dialogs)
                // Taps inside the window must not reach the dimmed area under it.
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .scrollWhenNeeded()
                .padding(18.dp),
        ) {
            Text(title, Modifier.padding(horizontal = 4.dp), style = GlasmioTheme.textStyles.headline, color = colors.content)
            if (message != null) {
                Text(
                    message,
                    Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
                    style = GlasmioTheme.textStyles.subheadline,
                    color = colors.content,
                )
            }
            Spacer(Modifier.size(12.dp))
            content()
        }
    }
}
