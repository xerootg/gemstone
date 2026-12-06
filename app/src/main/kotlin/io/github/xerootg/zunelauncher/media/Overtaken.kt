package io.github.xerootg.zunelauncher.media

/**
 * Numbers requests in the order they are made, so a slow one can tell on finishing whether a
 * newer one came after it. Used from the main thread only.
 */
class Overtaken {
    private var latest = 0L

    /** Makes a request and returns its number. */
    fun ask(): Long = ++latest

    /** Whether [request] is still the newest one made. */
    fun isLatest(request: Long): Boolean = request == latest
}
