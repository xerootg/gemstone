package io.github.xerootg.zunelauncher.motion

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * What one screen on the back stack keeps while screens above it cover it. The navigator
 * composes only the screens in view, so what a screen holds in plain remember is gone by the time
 * it comes back, and a list it had read would come back empty, scrolled to the top. What it
 * keeps here lasts until its entry leaves the stack, and work started in [scope] runs until then
 * too, rather than stopping when the screen is covered.
 *
 * Used from composition only, so on the main thread.
 */
class EntryKeep {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val kept = HashMap<String, Pair<List<Any?>, Any?>>()

    /** The value kept under [key]: made with [make] the first time, and made afresh whenever [inputs] differ from the last. */
    @Suppress("UNCHECKED_CAST")
    fun <T> keep(key: String, inputs: List<Any?>, make: () -> T): T {
        val held = kept[key]
        if (held != null && held.first == inputs) return held.second as T
        return make().also { kept[key] = inputs to it }
    }

    internal fun close() {
        scope.cancel()
        kept.clear()
    }
}

/** The keep of the navigation entry being composed. */
val LocalEntryKeep = staticCompositionLocalOf<EntryKeep> { error("composed outside a navigation entry") }
