package io.github.xerootg.zunelauncher.apps

/** Which app an entry that hands off to the owner's default app opens. */
sealed interface AppPick {
    /** This app, by package. */
    data class Use(val pkg: String) : AppPick

    /** Several apps and no default: the system's chooser, so the owner picks. */
    data object Chooser : AppPick

    /** No app with a screen to launch. */
    data object None : AppPick
}

/**
 * The app to open among the [handlers] of some kind of address that have a screen to launch.
 * [resolved] is what the system resolves an ordinary address of that kind to: the owner's default
 * when one is set, else the system's own chooser, which is no such app. The default is used when
 * it is one of them; with no default, a sole app is used, and with several the owner is asked.
 */
fun pickDefaultApp(resolved: String?, handlers: List<String>, launchable: Set<String>): AppPick {
    val usable = handlers.filter { it in launchable }
    return when {
        resolved != null && resolved in usable -> AppPick.Use(resolved)
        usable.size == 1 -> AppPick.Use(usable.single())
        usable.isEmpty() -> AppPick.None
        else -> AppPick.Chooser
    }
}
