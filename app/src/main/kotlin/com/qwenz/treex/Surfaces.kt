package com.qwenz.treex

import android.content.SharedPreferences

enum class Bars(val title: String) { Glass("Жидкое стекло"), Frosted("Матовые"), Solid("Сплошные") }

enum class Material(val title: String) { Glass("Стекло с блюром"), Clear("Прозрачные"), Solid("Сплошные") }

/** How the things floating over the files are drawn; each kind is chosen on its own. */
data class Surfaces(
    val bars: Bars = Bars.Glass,
    val menus: Material = Material.Glass,
    val dialogs: Material = Material.Glass,
    /** How solid the panels are when they are not plain opaque. */
    val opacity: Float = .82f,
    val outline: Boolean = true,
    val animations: Boolean = true,
) {
    /** What the optimization switch leaves: nothing to sample, blend or animate. */
    fun optimized(on: Boolean) =
        if (on) Surfaces(Bars.Solid, Material.Solid, Material.Solid, 1f, outline, animations = false) else this

    fun save(preferences: SharedPreferences) {
        preferences.edit()
            .putInt("bars", bars.ordinal).putInt("menus", menus.ordinal).putInt("dialogs", dialogs.ordinal)
            .putFloat("opacity", opacity).putBoolean("outline", outline).putBoolean("animations", animations)
            .apply()
    }

    companion object {
        fun load(preferences: SharedPreferences): Surfaces {
            // Versions before 0.7 had one switch for all glass.
            val glass = preferences.getBoolean("glass", true)
            fun material(key: String) = Material.entries.getOrElse(preferences.getInt(key, if (glass) 0 else 2)) { Material.Glass }
            return Surfaces(
                Bars.entries.getOrElse(preferences.getInt("bars", if (glass) 0 else 2)) { Bars.Glass },
                material("menus"),
                material("dialogs"),
                preferences.getFloat("opacity", .82f),
                preferences.getBoolean("outline", true),
                preferences.getBoolean("animations", true),
            )
        }
    }
}
