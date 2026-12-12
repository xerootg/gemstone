package io.github.xerootg.gemstone.automation

/**
 * A clock for limits that moves only when a test moves it ([advance]), so a limit never runs out
 * while a slow machine catches up, and runs out exactly where a test says.
 */
class HandTime : ActionTime {
    private class Waiting(val at: Long, val action: () -> Unit)

    private var now = 0L
    private val waiting = ArrayList<Waiting>()

    @Synchronized
    override fun now() = now

    override fun after(millis: Long, action: () -> Unit): AutoCloseable {
        if (millis <= 0) {
            action()
            return AutoCloseable { }
        }
        val one = synchronized(this) { Waiting(now + millis, action).also { waiting += it } }
        return AutoCloseable { synchronized(this) { waiting.remove(one) } }
    }

    /** Moves the clock on by [millis], running what ends meanwhile, earliest first, before it returns. */
    fun advance(millis: Long) {
        val ended = synchronized(this) {
            now += millis
            waiting.filter { it.at <= now }.sortedBy { it.at }.also { waiting.removeAll(it.toSet()) }
        }
        ended.forEach { it.action() }
    }

    /** When the soonest limit still waiting ends, or null when none is. */
    @Synchronized
    fun soonest(): Long? = waiting.minOfOrNull { it.at }
}
