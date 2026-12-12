package io.github.xerootg.gemstone.data

/** Which accent colour to use, as one choice on the accent page. */
sealed interface AccentPick {
    /** The accent Android derives from the wallpaper. */
    data object System : AccentPick

    /** One of the launcher's own colours, by its place in the palette. */
    data class Fixed(val index: Int) : AccentPick
}

/**
 * The accent as stored: a fixed colour by its place in the palette, and whether the system's
 * accent stands in for it. The fixed colour is kept while the system's is followed, so it is
 * still there on a phone that cannot give one, and if the owner goes back to it.
 */
data class AccentSetting(val index: Int, val followsSystem: Boolean) {
    /**
     * The choice in use among [count] fixed colours. Where the phone gives no system accent
     * ([systemAvailable] false) the fixed colour stands in, so that is the one in use.
     */
    fun pick(count: Int, systemAvailable: Boolean): AccentPick =
        if (followsSystem && systemAvailable) AccentPick.System else AccentPick.Fixed(fixedIndex(count))

    /** The fixed colour's place among [count]; an index from a palette that was longer wraps round. */
    fun fixedIndex(count: Int): Int = Math.floorMod(index, count)

    fun with(pick: AccentPick): AccentSetting = when (pick) {
        AccentPick.System -> copy(followsSystem = true)
        is AccentPick.Fixed -> AccentSetting(pick.index, followsSystem = false)
    }
}

/**
 * The settings with a page of choices, read from what is stored under their keys. A key that is
 * missing, or holds something this version does not know, reads as the default.
 */
data class SettingValues(
    val theme: String = THEME_SYSTEM,
    val accent: AccentSetting = AccentSetting(0, followsSystem = false),
    val showIcons: Boolean = true,
    val transportAlways: Boolean = true,
    val tilt: Boolean = true,
    /** Whether the YouTube Music catalogue is in the marketplace. Off until the owner turns it on. */
    val ytMusic: Boolean = false,
    /** Whether YouTube videos (subscriptions, channels and search) show in the videos section. Off until the owner turns it on. */
    val ytVideos: Boolean = false,
    /** Whether the owner's own font files draw the launcher's type instead of the bundled typeface. */
    val ownFonts: Boolean = false,
    /** The order of home's quick list parts, top to bottom. */
    val homeOrder: List<HomeSection> = HomeSections.DefaultOrder,
    /** The quick list parts folded to their heading; none until the owner folds one. */
    val homeFolded: Set<HomeSection> = emptySet(),
    /** How the quick list's "new" part shows notifications. */
    val notesView: NotesView = NotesView.NewestPerApp,
) {
    companion object {
        const val THEME_SYSTEM = "system"
        const val THEME_DARK = "dark"
        const val THEME_LIGHT = "light"

        const val KEY_THEME = "theme"
        const val KEY_ACCENT = "accent"
        const val KEY_ACCENT_SYSTEM = "accentSystem"
        const val KEY_SHOW_ICONS = "showIcons"
        const val KEY_TRANSPORT_ALWAYS = "transportAlways"
        const val KEY_TILT = "tilt"
        const val KEY_YT_MUSIC = "ytMusic"
        const val KEY_YT_VIDEOS = "ytVideos"
        const val KEY_OWN_FONTS = "ownFonts"
        const val KEY_HOME_ORDER = "homeOrder"
        const val KEY_HOME_FOLDED = "homeFolded"
        const val KEY_NOTES_VIEW = "notesView"

        /** Reads [stored], everything the preferences hold, by key. */
        fun read(stored: Map<String, *>): SettingValues {
            val defaults = SettingValues()
            fun flag(key: String, default: Boolean) = stored[key] as? Boolean ?: default
            return SettingValues(
                theme = (stored[KEY_THEME] as? String)?.takeIf { it == THEME_DARK || it == THEME_LIGHT } ?: THEME_SYSTEM,
                accent = AccentSetting(
                    stored[KEY_ACCENT] as? Int ?: defaults.accent.index,
                    flag(KEY_ACCENT_SYSTEM, defaults.accent.followsSystem),
                ),
                showIcons = flag(KEY_SHOW_ICONS, defaults.showIcons),
                transportAlways = flag(KEY_TRANSPORT_ALWAYS, defaults.transportAlways),
                tilt = flag(KEY_TILT, defaults.tilt),
                ytMusic = flag(KEY_YT_MUSIC, defaults.ytMusic),
                ytVideos = flag(KEY_YT_VIDEOS, defaults.ytVideos),
                ownFonts = flag(KEY_OWN_FONTS, defaults.ownFonts),
                homeOrder = HomeSections.order(stored[KEY_HOME_ORDER] as? String),
                homeFolded = HomeSections.folded(stored[KEY_HOME_FOLDED] as? String),
                notesView = HomeSections.notesView(stored[KEY_NOTES_VIEW] as? String),
            )
        }
    }
}
