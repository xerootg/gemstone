package io.github.xerootg.zunelauncher.earbuds

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

/** The earbuds scan hears the launcher on show from started, whether or not it is ever resumed. */
class FrontObserverTest {
    private val heard = mutableListOf<Boolean>()

    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    init {
        owner.registry.addObserver(FrontObserver { heard += it })
    }

    @Test
    fun startedButNeverResumedIsOnShow() {
        // As on a display without focus: the page is drawn, the activity never resumed.
        owner.registry.currentState = Lifecycle.State.STARTED
        assertEquals(listOf(true), heard)
        owner.registry.currentState = Lifecycle.State.CREATED
        assertEquals(listOf(true, false), heard)
    }

    @Test
    fun resumingAndPausingChangeNothing() {
        owner.registry.currentState = Lifecycle.State.RESUMED
        owner.registry.currentState = Lifecycle.State.STARTED
        owner.registry.currentState = Lifecycle.State.RESUMED
        assertEquals(listOf(true), heard)
        owner.registry.currentState = Lifecycle.State.CREATED
        assertEquals(listOf(true, false), heard)
    }
}
