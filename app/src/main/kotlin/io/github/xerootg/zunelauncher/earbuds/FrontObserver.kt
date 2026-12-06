package io.github.xerootg.zunelauncher.earbuds

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Tells [inFront] whether the launcher is on show, for the earbuds scan: from started until
 * stopped. Not from resumed: the earbuds page and its direct connection are up from started, and
 * a launcher started but not resumed (on a display without focus, or under a window that took the
 * focus) still shows the page, which with the scan waiting for resumed would show no battery.
 */
class FrontObserver(private val inFront: (Boolean) -> Unit) : DefaultLifecycleObserver {
    override fun onStart(owner: LifecycleOwner) = inFront(true)

    override fun onStop(owner: LifecycleOwner) = inFront(false)
}
