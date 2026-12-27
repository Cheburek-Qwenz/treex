package com.qwenz.treex.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.qwenz.treex.Accent
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.core.glasmioColorScheme

/** Glasmio's own iOS palette, the one its demo uses; only the accent is the user's. */
@Composable
fun TreexTheme(dark: Boolean, accent: Accent, glass: Boolean, content: @Composable () -> Unit) {
    val color = Color(if (dark) accent.dark else accent.light)
    GlasmioTheme(
        isDark = dark,
        colorScheme = glasmioColorScheme(dark, color),
        colors = defaultGlassColors(dark, color),
        // Without glass the panels are opaque and skip sampling and shaders.
        appearance = GlassAppearance(liquidGlassEnabled = glass, reduceTransparency = !glass),
        content = content,
    )
}
