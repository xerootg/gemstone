package io.github.xerootg.zunelauncher.motion

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    private class Kept(val inputs: List<Any?>, val value: Any?, val job: Job)

    private val kept = HashMap<String, Kept>()

    /**
     * The value kept under [key]: made with [make] the first time, and made afresh whenever
     * [inputs] differ from the last. [make] runs in a scope of the value's own, so work it starts
     * for a value that has been replaced (a section showing a different genre, say) stops then,
     * not only when the entry leaves the stack.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T> keep(key: String, inputs: List<Any?>, make: CoroutineScope.() -> T): T {
        val held = kept[key]
        if (held != null && held.inputs == inputs) return held.value as T
        held?.job?.cancel()
        val job = SupervisorJob(scope.coroutineContext[Job])
        return CoroutineScope(scope.coroutineContext + job).make().also { kept[key] = Kept(inputs, it, job) }
    }

    internal fun close() {
        scope.cancel()
        kept.clear()
    }
}

/** The keep of the navigation entry being composed. */
val LocalEntryKeep = staticCompositionLocalOf<EntryKeep> { error("composed outside a navigation entry") }
