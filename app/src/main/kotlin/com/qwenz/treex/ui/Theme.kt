package com.qwenz.treex.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import com.qwenz.treex.Bars
import com.qwenz.treex.Look
import com.qwenz.treex.Surfaces
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.core.glasmioColorScheme

val LocalLook = compositionLocalOf { Look() }

/** Glasmio's own iOS palette, the one its demo uses, with the user's changes on top. */
@Composable
fun TreexTheme(
    dark: Boolean,
    color: Color,
    surfaces: Surfaces,
    look: Look = Look(),
    content: @Composable () -> Unit,
) {
    var colors = defaultGlassColors(dark, color)
    if (dark && look.black) {
        colors = colors.copy(groupedBackground = Color.Black, elevatedBackground = Color(0xFF101012))
    }
    // Over a picture the cards let a little of it through.
    if (look.wallpaper != 0L) colors = colors.copy(elevatedBackground = colors.elevatedBackground.copy(alpha = .84f))
    CompositionLocalProvider(LocalLook provides look, LocalSurfaces provides surfaces) {
        GlasmioTheme(
            isDark = dark,
            colorScheme = glasmioColorScheme(dark, color),
            colors = colors,
            // This drives Glasmio's own bars and controls; menus and dialogs are Treex's.
            appearance = GlassAppearance(
                liquidGlassEnabled = surfaces.bars == Bars.Glass,
                reduceTransparency = surfaces.bars == Bars.Solid,
            ),
            content = content,
        )
    }
}
