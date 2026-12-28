package com.qwenz.treex.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import com.qwenz.treex.Look
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.core.glasmioColorScheme

val LocalLook = compositionLocalOf { Look() }

/** Glasmio's own iOS palette, the one its demo uses, with the user's changes on top. */
@Composable
fun TreexTheme(dark: Boolean, color: Color, glass: Boolean, look: Look = Look(), content: @Composable () -> Unit) {
    var colors = defaultGlassColors(dark, color)
    if (dark && look.black) {
        colors = colors.copy(groupedBackground = Color.Black, elevatedBackground = Color(0xFF101012))
    }
    // Over a picture the cards let a little of it through.
    if (look.wallpaper != 0L) colors = colors.copy(elevatedBackground = colors.elevatedBackground.copy(alpha = .84f))
    CompositionLocalProvider(LocalLook provides look) {
        GlasmioTheme(
            isDark = dark,
            colorScheme = glasmioColorScheme(dark, color),
            colors = colors,
            // Without glass the panels are opaque and skip sampling and shaders.
            appearance = GlassAppearance(liquidGlassEnabled = glass, reduceTransparency = !glass),
            content = content,
        )
    }
}
