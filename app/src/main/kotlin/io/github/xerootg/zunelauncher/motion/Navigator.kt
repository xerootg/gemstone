package io.github.xerootg.zunelauncher.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class NavEntry<S>(val id: Int, val screen: S, val hero: HeroOrigin?)

/**
 * A back stack whose transitions are driven by one 0..1 clock. Both screens stay composed while
 * the clock runs, and each element decides its own motion through [LocalTransition].
 */
class ZuneNavigator<S>(private val scope: CoroutineScope, root: S) {
    private var nextId = 1
    val stack = mutableStateListOf(NavEntry(0, root, null))

    class Running<S>(val from: NavEntry<S>, val to: NavEntry<S>, val forward: Boolean)

    var running by mutableStateOf<Running<S>?>(null)
        private set
    internal val clock = Animatable(1f)
    private var job: Job? = null

    val top: NavEntry<S> get() = stack.last()
    val atRoot: Boolean get() = stack.size == 1

    fun push(screen: S, hero: HeroOrigin? = null) {
        val from = top
        val to = NavEntry(nextId++, screen, hero)
        stack.add(to)
        start(Running(from, to, forward = true))
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        val from = stack.removeAt(stack.lastIndex)
        start(Running(from, top, forward = false))
        return true
    }

    fun popToRoot() {
        if (stack.size <= 1) return
        val from = top
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        // Only a screen that sits directly on the root can hand its header back to the menu.
        start(Running(from, top, forward = false))
    }

    private fun start(next: Running<S>) {
        job?.cancel()
        running = next
        job = scope.launch {
            clock.snapTo(0f)
            // Let the arriving screen compose and draw once before the clock runs, so the cost
            // of building it is not taken out of the animation.
            repeat(2) { withFrameNanos { } }
            clock.animateTo(1f, tween(ZuneMotion.NavMillis, easing = LinearEasing))
            running = null
        }
    }
}

val LocalBack = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
fun <S> ZuneNavHost(navigator: ZuneNavigator<S>, modifier: Modifier = Modifier, content: @Composable (S) -> Unit) {
    val holder = rememberSaveableStateHolder()
    val run = navigator.running
    val visible = if (run != null) listOf(run.from, run.to) else listOf(navigator.top)
    Box(modifier.fillMaxSize()) {
        for (entry in visible) {
            key(entry.id) {
                val scope = when {
                    run == null -> TransitionScope(Phase.Idle, { 1f })
                    entry === run.from -> TransitionScope(
                        phase = if (run.forward) Phase.ExitForward else Phase.ExitBack,
                        progress = { (navigator.clock.value / ZuneMotion.LeaveEnd).coerceIn(0f, 1f) },
                        hero = if (run.forward) null else run.from.hero,
                        hiddenHeroKey = if (run.forward) run.to.hero?.key else null,
                        clock = { navigator.clock.value },
                    )
                    else -> TransitionScope(
                        phase = if (run.forward) Phase.EnterForward else Phase.EnterBack,
                        progress = {
                            ((navigator.clock.value - ZuneMotion.ArriveStart) / (1f - ZuneMotion.ArriveStart)).coerceIn(0f, 1f)
                        },
                        hero = if (run.forward) run.to.hero else null,
                        hiddenHeroKey = if (run.forward) null else run.from.hero?.key,
                        clock = { navigator.clock.value },
                    )
                }
                CompositionLocalProvider(LocalTransition provides scope) {
                    holder.SaveableStateProvider(entry.id) {
                        Box(Modifier.fillMaxSize()) { content(entry.screen) }
                    }
                }
            }
        }
    }
}
