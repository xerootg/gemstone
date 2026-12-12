package io.github.xerootg.gemstone.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.GemRelease
import io.github.xerootg.gemstone.motion.RubberBand
import io.github.xerootg.gemstone.motion.SectionMoves
import io.github.xerootg.gemstone.motion.SectionPull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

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

    /**
     * What [section]'s content is kept under: its name in [tabs], with how many sections before
     * it share that name, so two of the same name never share one keeping. A section with no
     * name (the twist's sections counted apart from its names) is kept by its place.
     */
    fun keepKey(tabs: List<String>, section: Int): String {
        val name = tabs.getOrNull(section) ?: return "#$section"
        // The count goes first and ends at the colon, so no name can make two keys alike.
        return "=${occurrence(tabs, section)}:$name"
    }

    /** How many sections before [section] in [tabs] share its name. */
    fun occurrence(tabs: List<String>, section: Int): Int {
        val name = tabs.getOrNull(section) ?: return 0
        return (0 until section).count { tabs[it] == name }
    }

    /**
     * The section in [tabs] named [name] with [occurrence] of that name before it, or null when
     * there is no such one, so a held section is found again among others of its name.
     */
    fun find(tabs: List<String>, name: String?, occurrence: Int): Int? {
        if (name == null) return null
        var seen = 0
        tabs.forEachIndexed { index, tab ->
            if (tab == name) {
                if (seen == occurrence) return index
                seen++
            }
        }
        return null
    }
}

/**
 * Which section of a [GemPivot] is in view, and the way to move it. A page that moves to a
 * section by itself (after a choice in another) keeps one of these and passes it to the twist.
 * Sections are counted from 0 in the order the twist names them.
 *
 * It is the one owner of section changes: every change, however it started, is the timed move
 * of [toPage] (see [SectionMoves]), and a finger on the content only pulls the section in view
 * until it is let go (see [SectionPull]).
 */
@Stable
class PivotState internal constructor(
    internal val pager: PagerState,
    private val kept: HeldSection = HeldSection(),
    private val count: () -> Int,
) {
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

    /**
     * The section a timed change moving on is bringing in from the right, while it runs, so that
     * section can arrive on its own curve; and where it stood when that change was cut short.
     */
    internal var arrival by mutableStateOf<Arrival?>(null)
        private set

    // Counts timed changes, so only the latest one settles [arrival] when it ends.
    private var changes = 0

    /**
     * The one timed change of section, to [page]. Only a change that starts from rest brings a
     * section in on its own curve: one started part way (a strip let go mid-drag, or a change
     * taking over from another) would make that section jump to the other curve, so it keeps
     * the curves already in use and the new section comes in on the change's own. A change cut
     * short (the strip grabbed) leaves its section where it stood, handing it over to the
     * change's curve from there on, and the next change that comes to rest ends the arrival.
     * Rest means exactly on a page with nothing moving: an arrival a hair short of its place is
     * still drawn on its own curve, which can stand well apart from the change's there.
     */
    internal suspend fun toPage(page: Int) {
        val change = ++changes
        arrival = Arrival.starting(arrival, page, pager.currentPage, pager.currentPageOffsetFraction, pager.isScrollInProgress)
        try {
            pager.animateScrollToPage(page, animationSpec = SectionMoves.change())
        } finally {
            if (change == changes) arrival = arrival?.let { it.cut(placeOf(it.page)) }
        }
    }

    /** Where [page] stands, in pages from the place in view. */
    private fun placeOf(page: Int): Float = page - pager.currentPage - pager.currentPageOffsetFraction

    /** How far a finger holds the content of [heldPage] off its place, in pixels, negative to the left. */
    internal var held by mutableFloatStateOf(0f)
        private set

    internal var heldPage by mutableIntStateOf(0)
        private set

    // How far the content of each page a pull sent away still stands off its place, by page, as
    // it eases out on its own clock, apart from whatever a finger or the pages do meanwhile.
    private val leaves = mutableStateMapOf<Int, Float>()
    private val leaveRuns = HashMap<Int, Leave>()

    /** How far the content of [page] still stands off its place from pulls that sent it away. */
    internal fun leaving(page: Int): Float = leaves[page] ?: 0f

    /** Whether any page is still easing back from a pull that sent it away. */
    internal val anyLeaving: Boolean get() = leaves.isNotEmpty()

    /**
     * Lets the pull of [offset] pixels on [page] ease out on its own, on top of whatever that page
     * still had easing out, so nothing it shows jumps when the finger's pull moves to another page.
     */
    private fun leave(page: Int, offset: Float) {
        if (offset == 0f) return
        val from = leaving(page) + offset
        leaves[page] = from
        leaveRuns[page] = Leave(from)
    }

    /**
     * Eases out every page's leftover pull over a section change, each from when it was sent
     * away. It runs for as long as the twist is shown; leftovers wait while it is not, and go on
     * from where they stood when it is shown again.
     */
    internal suspend fun easeLeaves() {
        // Leftovers that waited while the twist was not shown go on from where they stand, on a
        // fresh clock, so none ends at once on the time that passed meanwhile.
        for (page in leaveRuns.keys.toList()) leaveRuns[page] = Leave(leaving(page))
        while (true) {
            snapshotFlow { leaves.isNotEmpty() }.first { it }
            while (leaveRuns.isNotEmpty()) {
                withFrameNanos { now ->
                    val done = mutableListOf<Int>()
                    for ((page, run) in leaveRuns) {
                        if (run.start < 0L) run.start = now
                        val through = (now - run.start) / (GemMotion.SectionChange * 1_000_000f)
                        if (through >= 1f) done += page else leaves[page] = run.from * (1f - SectionMoves.Ease.transform(through))
                    }
                    done.forEach {
                        leaveRuns.remove(it)
                        leaves.remove(it)
                    }
                }
            }
        }
    }

    // A finger takes the pull from a settle still running, and a settle waits for no finger.
    private val pull = MutatorMutex()

    /**
     * Runs [block] while it holds the pull, with [priority] against what holds it already. A
     * finger's pull is on the section the twist is in or on its way to, so one put down while a
     * change runs takes hold of the section arriving, never the one fading out.
     */
    internal suspend fun pulling(priority: MutatePriority, block: suspend () -> Unit) {
        pull.mutate(priority) {
            if (priority == MutatePriority.UserInput) anchor()
            block()
        }
    }

    /**
     * Puts the pull on the section in view or arriving. A pull still settling on another page
     * (the strip moved the twist under it) eases out on its own as that page leaves view.
     */
    private fun anchor() {
        val page = pager.targetPage
        if (page != heldPage) {
            leave(heldPage, held)
            held = 0f
            heldPage = page
        }
    }

    /**
     * A finger moving [delta] pixels along the content: the section in view gives way on the
     * edge's curve toward [reach] pixels. A pull caught on its way back goes on from where it is.
     * If the twist sets off for another section under the finger (a name tapped meanwhile), the
     * finger goes on to pull that one from its place, and the pull on the section left behind
     * eases out as it leaves.
     */
    internal fun pullBy(delta: Float, reach: Float) {
        anchor()
        held = RubberBand.offset(RubberBand.pull(held, reach) + delta, reach)
    }

    /**
     * A move of [delta] pixels from outside a drag (an accessibility service, say): it pulls only
     * while nothing else holds the pull, so it never writes over a settle or a finger's drag.
     */
    internal fun pullOutside(delta: Float, reach: Float) {
        pull.tryMutate { pullBy(delta, reach) }
    }

    /**
     * The finger let go, moving at [velocity] pixels a second: on to the next or back to the one
     * before with the timed change when the pull reached [breakPx] or the release was a flick
     * past [fling], otherwise back into place. With one section there is nowhere to go. The step
     * is taken from the section in view or already arriving, so flicks quicker than a change each
     * go one further. A change already running is not stopped by a pull: the pull rides on the
     * section arriving, and only a let-go that steps again retargets the change from where it is.
     *
     * The pull is first put on that section, as a finger put down meanwhile would: if the twist
     * set off for another section since the finger last moved (a name tapped), the pull left on
     * the section it is leaving eases out, and the step comes from the arriving section's pull,
     * which is none yet, so the twist goes where it was sent and no further.
     */
    internal suspend fun letGo(velocity: Float, breakPx: Float, fling: Float) {
        var target: Int? = null
        pull.mutate(MutatePriority.Default) {
            anchor()
            val step = if (count() > 1) SectionPull.step(held, velocity, breakPx, fling) else 0
            if (step == 0) {
                animate(held, 0f, animationSpec = GemRelease.settle()) { value, _ -> held = value }
                return@mutate
            }
            val to = pager.targetPage + step
            // The pull goes with the section it sends away and eases out as it leaves, on top of
            // any pull still easing out of a section sent away before, so the hand-over from
            // finger to change is unbroken for every section in view and the next finger starts
            // clean.
            leave(heldPage, held)
            held = 0f
            heldPage = to
            target = to
        }
        target?.let { toPage(it) }
    }

    /** To the section [by] sections on from the one in view or arriving, with the timed change. */
    internal suspend fun stepBy(by: Int) {
        if (count() > 1) toPage(pager.targetPage + by)
    }

    /**
     * Puts a twist that comes back with a section it held before (from saved state, or a kept
     * twist shown again) on that section by its name in [names], before the pages are next laid
     * out, so the saved page is never shown first as whatever section it reads as now.
     */
    internal fun comeBack(names: List<String>) {
        if (!kept.ever) return
        val sections = count()
        val section = (PivotLoop.find(names, kept.name, kept.occurrence) ?: kept.section).coerceIn(0, (sections - 1).coerceAtLeast(0))
        val target = PivotLoop.target(pager.currentPage, section, sections)
        if (target != pager.currentPage) pager.requestScrollToPage(target)
    }

    /**
     * Keeps the twist on the section in view while its sections change, for as long as it runs.
     * The section is held by its name in [names]: one added or taken away before it moves it
     * along with it. A section whose name has gone leaves the twist on the same place in the
     * list, or the last one there is. The same page would read as another section against a new
     * count, so the twist moves to the held section's nearest page, or to its page in the middle
     * lap when the change left it near an end (from one section, which has only the one page).
     * A finger already moving the twist wins over the move, and the sections are still held after.
     *
     * The held section is kept with the twist's saved state, so a twist brought back after the
     * screen was away (or the launcher was closed and opened again) comes back on it by name in
     * the same way, rather than on the saved page, which may read as another section by then.
     */
    internal suspend fun holdSection(names: () -> List<String>) {
        var before: Held? = null
        snapshotFlow { Held(names(), count(), pager.currentPage) }.collect { now ->
            val was = before
            val sections = now.sections
            if (was != null && was.names == now.names && was.sections == sections) {
                val shown = PivotLoop.sectionOf(now.page, sections)
                before = now.copy(section = shown)
                kept.keep(now.names, shown)
                return@collect
            }
            val section = when {
                was != null -> PivotLoop.find(now.names, was.names.getOrNull(was.section), PivotLoop.occurrence(was.names, was.section))
                    ?: was.section
                kept.ever -> PivotLoop.find(now.names, kept.name, kept.occurrence) ?: kept.section
                else -> PivotLoop.sectionOf(now.page, sections)
            }.coerceIn(0, (sections - 1).coerceAtLeast(0))
            before = now.copy(section = section)
            kept.keep(now.names, section)
            val target = PivotLoop.target(now.page, section, sections)
            if (target != now.page) {
                try {
                    pager.scrollToPage(target)
                } catch (cancelled: CancellationException) {
                    // A drag holds the pager: let it decide, unless this itself is ending, and
                    // hold what it shows from here.
                    currentCoroutineContext().ensureActive()
                    val shown = PivotLoop.sectionOf(now.page, sections)
                    before = now.copy(section = shown)
                    kept.keep(now.names, shown)
                }
            }
        }
    }

    /**
     * The section a timed change is bringing in from the right on its own curve, at [page], and
     * where it stood ([cutAt], in pages from the place in view) if that change was cut short.
     */
    internal data class Arrival(val page: Int, val cutAt: Float? = null) {
        /**
         * This arrival once its change stops with the section [away] pages from view: it holds
         * the first place it was cut at, so its placement never moves when it is cut again. One
         * no longer on its way in (exactly in view, gone past, or not yet started), where every
         * curve draws it alike, has nothing to hand over and ends.
         */
        fun cut(away: Float): Arrival? = when {
            away <= 0f || away >= 1f -> null
            cutAt != null -> this
            else -> copy(cutAt = away)
        }

        companion object {
            /**
             * The arrival a change to [page] starts with, from [current] and its [fraction] while
             * the pages are [moving] or not, given the one [now]. Only from rest, exactly on a
             * page with nothing moving, does the section coming in from the right take its own
             * curve; from anywhere else every section keeps the curve it is drawn on, an arrival
             * a hair short of its place included.
             */
            fun starting(now: Arrival?, page: Int, current: Int, fraction: Float, moving: Boolean): Arrival? = when {
                moving || fraction != 0f -> now
                page > current -> Arrival(page)
                else -> null
            }
        }
    }

    /** A pull easing out from [from] pixels, from the first frame after it was sent away. */
    private class Leave(val from: Float) {
        var start = -1L
    }

    /** The sections' names and count, the page in view, and the section held against them. */
    private data class Held(val names: List<String>, val sections: Int, val page: Int, val section: Int = 0)
}

/**
 * The section a twist last held, by name (with how many sections before it share that name) and
 * place in the list, as saved with the twist. Before the twist has held anything (it has never
 * been shown) [ever] is false, and the page it starts on says the section. The place in the list
 * is for a name that has gone meanwhile, as the same place is what a twist on screen keeps then,
 * and for a section with no name, which is held by its place alone.
 */
internal class HeldSection(ever: Boolean = false, name: String? = null, section: Int = 0, occurrence: Int = 0) {
    var ever: Boolean = ever
        private set
    var name: String? = name
        private set
    var section: Int = section
        private set
    var occurrence: Int = occurrence
        private set

    fun keep(names: List<String>, section: Int) {
        ever = true
        // A section with no name drops the last one held, so it is never found by that name.
        name = names.getOrNull(section)
        occurrence = PivotLoop.occurrence(names, section)
        this.section = section
    }

    companion object {
        // A twist that has never held a section saves nothing (an empty list is not kept), and
        // starts again with a fresh one.
        val Saver: Saver<HeldSection, Any> = listSaver(
            save = { if (it.ever) listOfNotNull(it.section, it.occurrence, it.name) else emptyList() },
            restore = { HeldSection(true, it.getOrNull(2) as String?, it[0] as Int, it[1] as Int) },
        )
    }
}

/** A [PivotState] that starts on [initialSection] of [sections], which may change while it is kept. */
@Composable
fun rememberPivotState(initialSection: Int = 0, sections: () -> Int): PivotState {
    // The count is read afresh each time, as a caller's list of sections may be rebuilt.
    val latest = rememberUpdatedState(sections)
    val pager = rememberPagerState(PivotLoop.start(initialSection, sections())) { PivotLoop.pageCount(latest.value()) }
    val held = rememberSaveable(saver = HeldSection.Saver) { HeldSection() }
    return remember(pager, held) { PivotState(pager, held) { latest.value() } }
}
