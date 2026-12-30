package com.qwenz.treex

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.Color

enum class Density(val title: String) { Compact("Плотный"), Normal("Обычный"), Large("Крупный") }

/** Everything about how Treex looks beyond theme and accent. */
data class Look(
    val hue: Float = 330f,
    val black: Boolean = false,
    /** When the background picture was chosen; 0 means none. */
    val wallpaper: Long = 0,
    val dim: Float = .35f,
    val grid: Boolean = false,
    val density: Density = Density.Normal,
    val colorfulFolders: Boolean = false,
    val treeLines: Boolean = true,
    val showDate: Boolean = true,
    val showSize: Boolean = true,
    val vibrate: Boolean = true,
    /** Set by the optimization switch, never saved. */
    val lite: Boolean = false,
) {
    fun optimized(on: Boolean) = if (on) copy(wallpaper = 0, lite = true) else this

    fun save(preferences: SharedPreferences) {
        preferences.edit()
            .putFloat("hue", hue).putBoolean("black", black).putLong("wallpaper", wallpaper).putFloat("dim", dim)
            .putBoolean("grid", grid).putInt("density", density.ordinal)
            .putBoolean("colorful", colorfulFolders).putBoolean("lines", treeLines)
            .putBoolean("date", showDate).putBoolean("size", showSize).putBoolean("vibrate", vibrate)
            .apply()
    }

    companion object {
        fun load(preferences: SharedPreferences) = Look(
            preferences.getFloat("hue", 330f),
            preferences.getBoolean("black", false),
            preferences.getLong("wallpaper", 0),
            preferences.getFloat("dim", .35f),
            preferences.getBoolean("grid", false),
            Density.entries.getOrElse(preferences.getInt("density", 1)) { Density.Normal },
            preferences.getBoolean("colorful", false),
            preferences.getBoolean("lines", true),
            preferences.getBoolean("date", true),
            preferences.getBoolean("size", true),
            preferences.getBoolean("vibrate", true),
        )
    }
}

fun accentColor(accent: Accent, hue: Float, dark: Boolean): Color =
    if (accent == Accent.Custom) Color.hsv(hue.coerceIn(0f, 359f), if (dark) .65f else .82f, if (dark) 1f else .82f)
    else Color(if (dark) accent.dark else accent.light)

/** The launcher icons are aliases of the main activity; exactly one is enabled. */
enum class AppIcon(val title: String, val alias: String, val color: Long) {
    Forest("Лес", "IconForest", 0xFF123C2E),
    Night("Ночь", "IconNight", 0xFF2D3470),
    Sunset("Закат", "IconSunset", 0xFFD9572B);

    private fun component(context: Context) = ComponentName(context, "com.qwenz.treex.$alias")

    fun apply(context: Context) {
        val manager = context.packageManager
        // Enable the new one first, so there is never a moment without an icon.
        manager.setComponentEnabledSetting(
            component(context), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP,
        )
        entries.filter { it != this }.forEach {
            manager.setComponentEnabledSetting(
                it.component(context), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP,
            )
        }
    }
}
