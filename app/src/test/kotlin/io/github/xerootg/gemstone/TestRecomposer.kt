package io.github.xerootg.gemstone

import android.os.SystemClock
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import org.junit.rules.ExternalResource

/**
 * A recomposer and frame clock of the test's own, for a test that composes a screen and then
 * needs it to recompose, lay out or animate. Pass [recomposer] to `setContent`, and start
 * anything that animates the screen from outside it with [launch].
 *
 * A screen composed the usual way recomposes and animates on a main-thread dispatcher that
 * Compose keeps for the whole test process. That dispatcher posts one wake-up and one frame
 * callback at a time, and posts no more while it believes they are still coming. Robolectric
 * empties the main thread's queue and the frame callbacks between tests, so once any test ends
 * with that dispatcher's work still queued (any test that composed a screen or wrote Compose
 * state can), screens composed later in the process never recompose again, and whether a test
 * passed depended on which tests ran before it. This recomposer and clock live and die with
 * the test, on the main thread's plain dispatcher, so nothing an earlier test left behind
 * reaches them.
 */
class TestRecomposer(onClock: Boolean = false) : ExternalResource() {
    private val job = Job()
    private val scope = CoroutineScope(Dispatchers.Main) + job + Frames(onClock)

    val recomposer = Recomposer(scope.coroutineContext)

    /** Runs [block] on the main thread with this test's frame clock, as the screen's own animations run. */
    fun launch(block: suspend CoroutineScope.() -> Unit): Job = scope.launch(block = block)

    override fun before() {
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
    }

    override fun after() {
        recomposer.cancel()
        job.cancel()
    }

    /**
     * Frames a sixtieth of a second apart, kept by the main thread's queue, so idling it for a time
     * runs that time's frames. Each frame moves animations on by a sixtieth of a second, so a test
     * can count frames; with [onClock], each is stamped with the main thread's clock instead, so
     * animations keep time with touches, delays and timeouts even when a frame comes late.
     */
    private class Frames(private val onClock: Boolean) : MonotonicFrameClock {
        private var time = 0L

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            delay(16)
            time = if (onClock) maxOf(time + 1, SystemClock.uptimeMillis() * 1_000_000L) else time + 16_666_667L
            return onFrame(time)
        }
    }
}
