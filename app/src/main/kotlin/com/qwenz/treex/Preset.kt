package com.qwenz.treex

/** A whole look in one tap. The wallpaper, the folder colours' hue and vibration stay the user's. */
enum class Preset(
    val title: String,
    val hint: String,
    val appearance: Appearance,
    val accent: Accent,
    val surfaces: Surfaces,
    private val shape: Look,
) {
    Standard(
        "Стекло", "Как из коробки",
        Appearance.System, Accent.Blue, Surfaces(), Look(),
    ),
    Neon(
        "Неон", "Чёрный фон, яркий цвет, цветные папки",
        Appearance.Dark, Accent.Pink,
        Surfaces(opacity = .66f, blur = 22f, lens = 1.6f, stretch = 1.8f, scrim = .5f),
        Look(black = true, colorfulFolders = true),
    ),
    Matte(
        "Матовый", "Спокойно, без преломлений",
        Appearance.System, Accent.Graphite,
        Surfaces(bars = Bars.Frosted, menus = Material.Clear, dialogs = Material.Clear, opacity = .92f, motion = Motion.Smooth, corners = 18f),
        Look(treeLines = false),
    ),
    Terminal(
        "Хакер", "Плотные строки, сплошные панели, без анимаций",
        Appearance.Dark, Accent.Green,
        Surfaces(bars = Bars.Solid, menus = Material.Solid, dialogs = Material.Solid, motion = Motion.None, corners = 8f),
        Look(black = true, density = Density.Compact),
    ),
    Large(
        "Крупный", "Большие плитки, ничего лишнего",
        Appearance.System, Accent.Orange,
        Surfaces(corners = 34f),
        Look(grid = true, density = Density.Large, showDate = false, colorfulFolders = true),
    ),
    ;

    fun look(current: Look): Look =
        shape.copy(hue = current.hue, wallpaper = current.wallpaper, dim = current.dim, vibrate = current.vibrate, lite = current.lite)

    fun matches(appearance: Appearance, accent: Accent, surfaces: Surfaces, look: Look): Boolean =
        this.appearance == appearance && this.accent == accent && this.surfaces == surfaces && look(look) == look
}
