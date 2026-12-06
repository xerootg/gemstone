package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Numbers requests in the order they are made, so a slow one can tell on finishing whether a
 * newer one came after it. Used from the main thread only.
 */
class Overtaken {
    private val _latest = MutableStateFlow(0L)

    /** The number of the newest request made, so others can tell when a new one is. */
    val latest: StateFlow<Long> = _latest

    /** Makes a request and returns its number. */
    fun ask(): Long = (_latest.value + 1).also { _latest.value = it }

    /** Whether [request] is still the newest one made. */
    fun isLatest(request: Long): Boolean = request == _latest.value
}
