package com.qwenz.treex

import android.content.SharedPreferences

enum class Bars(val title: String) { Glass("Жидкое стекло"), Frosted("Матовые"), Solid("Сплошные") }

enum class Material(val title: String) { Glass("Стекло с блюром"), Clear("Прозрачные"), Solid("Сплошные") }

enum class Motion(val title: String) { Spring("Пружина"), Smooth("Плавно"), None("Без") }

/** How the things floating over the files are drawn; each kind is chosen on its own. */
data class Surfaces(
    val bars: Bars = Bars.Glass,
    val menus: Material = Material.Glass,
    val dialogs: Material = Material.Glass,
    /** How solid the panels are when they are not plain opaque. */
    val opacity: Float = .82f,
    val outline: Boolean = true,
    val motion: Motion = Motion.Spring,
    /** How far menus and windows stretch after the finger; 0 keeps them still. */
    val stretch: Float = 1f,
    /** Blur radius of the glass menus and windows, in dp. */
    val blur: Float = 14f,
    /** Strength of the refraction at the edges of that glass. */
    val lens: Float = 1f,
    /** Corner radius of menus, windows and lists, in dp. */
    val corners: Float = 26f,
    /** How much a window darkens what is under it. */
    val scrim: Float = .3f,
) {
    /** What the optimization switch leaves: nothing to sample, blend or animate. */
    fun optimized(on: Boolean) =
        if (on) copy(bars = Bars.Solid, menus = Material.Solid, dialogs = Material.Solid, opacity = 1f, motion = Motion.None, stretch = 0f)
        else this

    fun save(preferences: SharedPreferences) {
        preferences.edit()
            .putInt("bars", bars.ordinal).putInt("menus", menus.ordinal).putInt("dialogs", dialogs.ordinal)
            .putFloat("opacity", opacity).putBoolean("outline", outline).putInt("motion", motion.ordinal)
            .putFloat("stretch", stretch).putFloat("blur", blur).putFloat("lens", lens)
            .putFloat("corners", corners).putFloat("scrim", scrim)
            .apply()
    }

    companion object {
        /** Glass unless chosen otherwise here; the single "glass" switch of old versions is not carried over. */
        fun load(preferences: SharedPreferences): Surfaces {
            fun material(key: String) = Material.entries.getOrElse(preferences.getInt(key, 0)) { Material.Glass }
            return Surfaces(
                Bars.entries.getOrElse(preferences.getInt("bars", 0)) { Bars.Glass },
                material("menus"),
                material("dialogs"),
                preferences.getFloat("opacity", .82f),
                preferences.getBoolean("outline", true),
                Motion.entries.getOrElse(preferences.getInt("motion", 0)) { Motion.Spring },
                preferences.getFloat("stretch", 1f),
                preferences.getFloat("blur", 14f),
                preferences.getFloat("lens", 1f),
                preferences.getFloat("corners", 26f),
                preferences.getFloat("scrim", .3f),
            )
        }
    }
}
