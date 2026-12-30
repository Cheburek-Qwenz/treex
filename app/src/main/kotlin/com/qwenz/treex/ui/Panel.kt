package com.qwenz.treex.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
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

/** The rows of the open menu that a sliding finger can choose between. */
class Slide {
    class Target {
        var coordinates: LayoutCoordinates? = null
        var action: () -> Unit = {}
    }

    val targets = mutableListOf<Target>()
    var hovered by mutableStateOf<Target?>(null)

    /** The row at a point of the window. */
    fun at(point: Offset): Target? =
        targets.firstOrNull { it.coordinates?.takeIf { row -> row.isAttached }?.boundsInRoot()?.contains(point) == true }
}

private val LocalSlide = compositionLocalOf<Slide?> { null }

/** Makes this a row of the menu: it lights up under the finger and can be chosen by lifting there. */
@Composable
private fun Modifier.slideTarget(action: () -> Unit): Modifier {
    val slide = LocalSlide.current ?: return this
    val target = remember { Slide.Target() }
    target.action = action
    DisposableEffect(slide) {
        slide.targets += target
        onDispose {
            slide.targets -= target
            if (slide.hovered === target) slide.hovered = null
        }
    }
    val lit = GlasmioTheme.colors.content.copy(alpha = .09f)
    return onGloballyPositioned { target.coordinates = it }
        .drawBehind { if (slide.hovered === target) drawRoundRect(lit, cornerRadius = CornerRadius(12.dp.toPx())) }
}

/**
 * Hold a finger on the menu and slide: the row under it lights up, lifting chooses it.
 * A plain tap is left to the row itself. A menu that has to scroll keeps the drag for that.
 */
@Composable
private fun Modifier.slideToChoose(slide: Slide, scroll: ScrollState): Modifier {
    val haptics = LocalHapticFeedback.current
    val buzz by rememberUpdatedState(LocalLook.current.vibrate)
    val panel = remember { Slide.Target() }
    return onGloballyPositioned { panel.coordinates = it }.pointerInput(slide) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (scroll.maxValue > 0) return@awaitEachGesture
            fun under(position: Offset): Slide.Target? =
                panel.coordinates?.takeIf { it.isAttached }?.localToRoot(position)?.let(slide::at)
            var slid = false
            slide.hovered = under(down.position)
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) slid = true
                    val row = under(change.position)
                    if (change.pressed) {
                        if (row !== slide.hovered) {
                            slide.hovered = row
                            if (row != null && buzz) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    } else {
                        if (slid) {
                            // The row the finger started on must not take this lift as its own tap.
                            change.consume()
                            row?.action?.invoke()
                        }
                        break
                    }
                }
            } finally {
                slide.hovered = null
            }
        }
    }
}

/** The one menu that can be open. It is drawn above everything by [MenuHost]. */
class Menus {
    /** A button that opens a menu when held, so one motion can open it and choose in it. */
    class Anchor {
        var coordinates: LayoutCoordinates? = null
        var open: () -> Unit = {}
    }

    val slide = Slide()
    val anchors = mutableListOf<Anchor>()

    /** Lifting after a held choice must not count as a tap on the button, which would open it again. */
    var ignoreOpeningUntil = 0L

    class Spec(val atBottom: Boolean, val content: @Composable ColumnScope.(close: () -> Unit) -> Unit)

    var current by mutableStateOf<Spec?>(null)
        private set

    fun open(atBottom: Boolean = false, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
        if (SystemClock.uptimeMillis() < ignoreOpeningUntil) return
        slide.hovered = null
        current = Spec(atBottom, content)
    }

    fun close() {
        current = null
    }
}

val LocalMenus = compositionLocalOf { Menus() }

/** Marks a button that [holdToOpen] may open by holding it or by dragging off it. */
@Composable
fun Modifier.menuAnchor(open: () -> Unit): Modifier {
    val menus = LocalMenus.current
    val anchor = remember { Menus.Anchor() }
    anchor.open = open
    DisposableEffect(menus) {
        menus.anchors += anchor
        onDispose { menus.anchors -= anchor }
    }
    return onGloballyPositioned { anchor.coordinates = it }
}

/**
 * Put around everything. Holding a menu button, or dragging off it, opens its menu while the finger
 * is still down; sliding then lights the rows up and lifting chooses one. A quick tap stays a tap.
 */
@Composable
fun Modifier.holdToOpen(menus: Menus): Modifier {
    val haptics = LocalHapticFeedback.current
    val buzz by rememberUpdatedState(LocalLook.current.vibrate)
    val area = remember { Slide.Target() }
    return onGloballyPositioned { area.coordinates = it }.pointerInput(menus) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            fun inRoot(position: Offset) = area.coordinates?.takeIf { it.isAttached }?.localToRoot(position)
            if (menus.current != null) return@awaitEachGesture
            val point = inRoot(down.position) ?: return@awaitEachGesture
            // The mark is the icon or label; the button around it is larger.
            val slack = 14.dp.toPx()
            val anchor = menus.anchors.lastOrNull {
                it.coordinates?.takeIf { mark -> mark.isAttached }?.boundsInRoot()?.inflate(slack)?.contains(point) == true
            } ?: return@awaitEachGesture
            var lifted = false
            withTimeoutOrNull(250) {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) {
                        lifted = true
                        break
                    }
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
            }
            if (lifted) return@awaitEachGesture
            menus.ignoreOpeningUntil = 0L
            anchor.open()
            if (buzz) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    // Taken here so that neither the button nor anything under the finger reacts.
                    change.consume()
                    val row = inRoot(change.position)?.let(menus.slide::at)
                    if (change.pressed) {
                        if (row !== menus.slide.hovered) {
                            menus.slide.hovered = row
                            if (row != null && buzz) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    } else {
                        menus.ignoreOpeningUntil = SystemClock.uptimeMillis() + 300
                        row?.action?.invoke()
                        break
                    }
                }
            } finally {
                menus.slide.hovered = null
            }
        }
    }
}

/** Under the header's buttons, or over the toolbar's last one. */
@Composable
fun MenuHost(menus: Menus) {
    val spec = menus.current ?: return
    BackHandler { menus.close() }
    val slide = menus.slide
    val scroll = rememberScrollState()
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
                .slideToChoose(slide, scroll)
                .verticalScroll(scroll, enabled = scroll.maxValue > 0)
                .padding(vertical = 8.dp),
        ) {
            CompositionLocalProvider(LocalSlide provides slide) { spec.content(this, menus::close) }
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
        Modifier.fillMaxWidth().slideTarget(onClick).clickable(onClick = onClick).heightIn(min = 46.dp)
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
                    .slideTarget { onSelect(index) }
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
