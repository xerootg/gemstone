package io.github.xerootg.zunelauncher.motion

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Goes back from a page once work started there has finished. The work starts once only, as a
 * second tap would go back a page further; and the page goes back only while [inFront] says it
 * is still the top of the stack, as a system back pressed meanwhile has already taken it away,
 * and going back again would take the page under it too.
 */
class BackWhenDone(private val inFront: () -> Boolean, private val back: () -> Unit) {
    /** Whether the work has started, so the page can stop offering what would clash with it. */
    var leaving by mutableStateOf(false)
        private set

    /** Whether the work may start now: true the first time only. */
    fun start(): Boolean {
        if (leaving) return false
        leaving = true
        return true
    }

    /** The work has finished. */
    fun done() {
        if (inFront()) back()
    }
}
