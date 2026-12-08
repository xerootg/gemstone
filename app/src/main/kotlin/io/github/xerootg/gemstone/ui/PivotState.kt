package io.github.xerootg.gemstone.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.Settle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The arithmetic of a twist that loops: its sections repeat lap after lap along a long row of
 * pages, so swiping on past the last section comes to the first again and back past the first
 * comes to the last. A twist of one section does not repeat, so it has nowhere to go.
 */
internal object PivotLoop {
    /** Laps either side of the middle one; far more than anyone swipes through in one visit. */
    private const val Laps = 1000

    fun pageCount(sections: Int): Int = if (sections <= 1) sections.coerceAtLeast(0) else sections * Laps

    /** The page [section] has in the middle lap, where a twist starts. */
    fun start(section: Int, sections: Int): Int =
        if (sections <= 1) 0 else Laps / 2 * sections + section.coerceIn(0, sections - 1)

    fun sectionOf(page: Int, sections: Int): Int = if (sections <= 1) 0 else page.mod(sections)

    /**
     * The page showing [section] that is nearest [from]: the shortest way round. Halfway round
     * either way (an even number of sections), it goes forward, the way the names read.
     */
    fun nearest(from: Int, section: Int, sections: Int): Int {
        if (sections <= 1) return from
        val ahead = (section.coerceIn(0, sections - 1) - from.mod(sections)).mod(sections)
        return if (ahead * 2 <= sections) from + ahead else from + ahead - sections
    }

    /**
     * The page to move to for [section] from [from]: the nearest one when [from] is well inside
     * the row, otherwise the section's page in the middle lap, so a twist left at an end (from
     * when it had one section) never aims off the row.
     */
    fun target(from: Int, section: Int, sections: Int): Int =
        if (nearMiddle(from, sections)) nearest(from, section, sections) else start(section, sections)

    /**
     * Whether [page] is the one copy of its section that shows that section's content while the
     * pages are at [position] (in pages, with its fraction): the copy within half a lap of it.
     * Every section has exactly one such page wherever the pages are, so a section's content is
     * never composed twice at once; the copies further away stand empty.
     */
    fun holds(page: Int, position: Float, sections: Int): Boolean {
        if (sections <= 1) return true
        val away = page - position
        return away >= -sections / 2f && away < sections / 2f
    }

    /** Whether [page] is near enough the middle that both ways stay open for a long while. */
    fun nearMiddle(page: Int, sections: Int): Boolean =
        sections <= 1 || page in pageCount(sections) / 4..pageCount(sections) * 3 / 4

    /**
     * Where a drag of the names that let go at [position] (in pages, with its fraction) comes to
     * rest: on toward the next section when flung forward (a negative [velocity], the finger
     * moving left) past [fling], back when flung the other way, otherwise the nearer one. A fling
     * let go exactly on a section still carries on to the next one its way.
     */
    fun settle(position: Float, velocity: Float, fling: Float): Int = when {
        velocity < -fling -> floor(position).toInt() + 1
        velocity > fling -> ceil(position).toInt() - 1
        else -> position.roundToInt()
    }

    /**
     * How far, in pager pixels, a finger move of [finger] pixels along the names carries the pages
     * from [position], so the names keep up with the finger: a page's [stride] for each name's
     * width passed. A move that crosses from one name into the next is measured by each name's
     * own width in turn. [step] gives the width each page's name reaches to the next one, or 0
     * where it is not known, and past that the move carries the pages one pixel for one.
     */
    fun dragPixels(position: Float, finger: Float, stride: Float, step: (Int) -> Int): Float {
        if (finger == 0f || stride <= 0f) return -finger
        val on = finger < 0f
        // The name being crossed: the one in view going on, the one before it going back, and
        // how much of it is still to cross.
        var name = if (on) floor(position).toInt() else ceil(position).toInt() - 1
        var rest = if (on) name + 1 - position else position - name
        var left = abs(finger)
        var pixels = 0f
        while (true) {
            val width = step(name)
            if (width <= 0) {
                pixels += left
                break
            }
            val across = rest * width
            if (left <= across) {
                pixels += left / width * stride
                break
            }
            pixels += rest * stride
            left -= across
            name += if (on) 1 else -1
            rest = 1f
        }
        return if (on) pixels else -pixels
    }

    /**
     * How strongly a name at [distance] pages from the one in view shows at the ends of the row:
     * the one more than a lap on fades in over its last place as it nears, so the names to the
     * right are each section once; the second one back fades the same way, out of sight anyway.
     */
    fun edge(distance: Float, sections: Int): Float =
        if (sections <= 1) 1f else minOf((sections - distance).coerceIn(0f, 1f), (distance + 2f).coerceIn(0f, 1f))

    /** The pages whose names the strip lays out while [page] is in view: one lap on and two back. */
    fun stripPages(page: Int, sections: Int): IntRange = if (sections <= 1) page..page else page - 2..page + sections

    /** Whether the name at [distance] pages on is the one place its section is offered to touch and screen readers. */
    fun isOffered(distance: Int, sections: Int): Boolean = distance in 0 until sections
}

/**
 * Which section of a [GemPivot] is in view, and the way to move it. A page that moves to a
 * section by itself (after a choice in another) keeps one of these and passes it to the twist.
 * Sections are counted from 0 in the order the twist names them.
 */
@Stable
class PivotState internal constructor(internal val pager: PagerState, private val count: () -> Int) {
    val sections: Int get() = count()

    /** The section in view, or the one mostly in view during a swipe. */
    val section: Int get() = sectionOf(pager.currentPage)

    /** The section the twist last came to rest on. */
    val settledSection: Int get() = sectionOf(pager.settledPage)

    internal fun sectionOf(page: Int): Int = PivotLoop.sectionOf(page, count())

    /** Straight to [section], with no motion. */
    suspend fun scrollTo(section: Int) {
        pager.scrollToPage(PivotLoop.target(pager.currentPage, section, count()))
    }

    /** To [section] the shortest way round, with the usual change of section. */
    suspend fun animateTo(section: Int) {
        toPage(PivotLoop.target(pager.currentPage, section, count()))
    }

    internal suspend fun toPage(page: Int) {
        pager.animateScrollToPage(page, animationSpec = tween(GemMotion.SectionChange, easing = Settle.Soft))
    }

    /**
     * Keeps the twist on the section in view while the number of sections changes, for as long as
     * it runs. The same page would read as another section against the new count, so the twist
     * moves to that section's nearest page under it, or to its page in the middle lap when the
     * change left it near an end (from one section, which has only the one page). A section that
     * went away leaves the twist on the last one there is.
     */
    internal suspend fun holdSection() {
        // The count last seen, and the section in view against it.
        var before: Pair<Int, Int>? = null
        snapshotFlow { pager.currentPage to count() }.collect { (page, sections) ->
            val was = before
            if (was != null && was.first == sections) {
                before = sections to PivotLoop.sectionOf(page, sections)
                return@collect
            }
            val section = was?.second ?: PivotLoop.sectionOf(page, sections)
            before = sections to section
            val target = PivotLoop.target(page, section, sections)
            if (target != page) pager.scrollToPage(target)
        }
    }
}

/** A [PivotState] that starts on [initialSection] of [sections], which may change while it is kept. */
@Composable
fun rememberPivotState(initialSection: Int = 0, sections: () -> Int): PivotState {
    // The count is read afresh each time, as a caller's list of sections may be rebuilt.
    val latest = rememberUpdatedState(sections)
    val pager = rememberPagerState(PivotLoop.start(initialSection, sections())) { PivotLoop.pageCount(latest.value()) }
    return remember(pager) { PivotState(pager) { latest.value() } }
}
