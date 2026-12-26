package com.qwenz.treex.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.core.glasmioColorScheme

/** Birch paper and pine in the light theme, deep spruce in the dark one. */
@Composable
fun TreexTheme(glass: Boolean, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val accent = if (dark) Color(0xFF63C79B) else Color(0xFF1C7554)
    val ground = if (dark) Color(0xFF0F1614) else Color(0xFFF4F6F3)
    val raised = if (dark) Color(0xFF1A2421) else Color(0xFFFFFFFF)
    val ink = if (dark) Color(0xFFEAF1ED) else Color(0xFF15201B)
    val quiet = if (dark) Color(0xFF93A39B) else Color(0xFF5F6D66)
    val colors = defaultGlassColors(dark, accent).copy(
        content = ink,
        secondaryContent = quiet,
        groupedBackground = ground,
        elevatedBackground = raised,
    )
    GlasmioTheme(
        isDark = dark,
        colorScheme = glasmioColorScheme(dark, accent).copy(
            background = ground,
            surface = raised,
            onBackground = ink,
            onSurface = ink,
        ),
        colors = colors,
        // Without glass the panels are opaque and skip sampling and shaders.
        appearance = GlassAppearance(liquidGlassEnabled = glass, reduceTransparency = !glass),
        content = content,
    )
}
