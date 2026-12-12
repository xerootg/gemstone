package io.github.xerootg.gemstone.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The icons' shapes as plain geometry, so they can be checked without a screen.
 *
 * A glyph is a set of closed outlines filled together with the even-odd rule, in units of the
 * glyph's radius from its middle, y down. Every glyph is made so that no outline crosses itself
 * or another, and outlines keep apart: a line that would cross another (shuffle's two strands)
 * breaks around it, and an arrowhead is one outline with its shaft rather than strokes laid over
 * it. Filled as one path, a glyph is coloured once wherever it is, so a dimmed icon is evenly dim.
 */
class GlyphPoint(val x: Float, val y: Float) {
    operator fun plus(o: GlyphPoint) = GlyphPoint(x + o.x, y + o.y)
    operator fun minus(o: GlyphPoint) = GlyphPoint(x - o.x, y - o.y)
    operator fun times(k: Float) = GlyphPoint(x * k, y * k)
    infix fun dot(o: GlyphPoint) = x * o.x + y * o.y
    infix fun cross(o: GlyphPoint) = x * o.y - y * o.x
    val length get() = sqrt(x * x + y * y)
    fun unit() = this * (1f / length)

    /** At a right angle to this direction. */
    fun normal() = GlyphPoint(-y, x)

    override fun toString() = "(%.3f, %.3f)".format(java.util.Locale.ROOT, x, y)
}

private fun pt(x: Float, y: Float) = GlyphPoint(x, y)

/** One closed outline of a glyph. */
typealias GlyphOutline = List<GlyphPoint>

/** The outlines of one icon; see [GlyphPoint]. */
class Glyph(val outlines: List<GlyphOutline>)

object Glyphs {
    /** Half the thickness of an icon's lines, in glyph units: lines are 0.05 of the icon's box. */
    const val Half = 0.025f / 0.17f

    // How many straight pieces stand for a curve, or for a half turn of a line's round end.
    private const val CurveSteps = 24
    private const val CapSteps = 8

    /** The outlines of [icon]. */
    fun of(icon: GemIcon): Glyph = cache.getOrPut(icon) { make(icon) }

    private val cache = HashMap<GemIcon, Glyph>()

    private fun make(icon: GemIcon): Glyph = when (icon) {
        GemIcon.Play -> Glyph(listOf(listOf(pt(-0.7f, -1f), pt(1f, 0f), pt(-0.7f, 1f))))
        GemIcon.Pause -> Glyph(listOf(rect(-0.8f, -1f, -0.25f, 1f), rect(0.25f, -1f, 0.8f, 1f)))
        GemIcon.Add, GemIcon.VolumeUp, GemIcon.ZoomIn -> Glyph(listOf(plus(1f, Half)))
        GemIcon.VolumeDown, GemIcon.ZoomOut -> Glyph(band(listOf(pt(-1f, 0f), pt(1f, 0f)), Half))
        // An arrow pointing left, and one pointing right: its head and shaft one outline.
        GemIcon.Back -> Glyph(listOf(arrow(listOf(pt(1f, 0f), pt(-1f, 0f)), back = 0.7f, spread = 0.7f, half = Half)))
        GemIcon.Forward -> Glyph(listOf(arrow(listOf(pt(-1f, 0f), pt(1f, 0f)), back = 0.7f, spread = 0.7f, half = Half)))
        GemIcon.Shuffle -> shuffle()
        GemIcon.Repeat -> repeat()
        GemIcon.Previous -> next().mirrored()
        GemIcon.Next -> next()
        // A bar, then a play triangle clear of it: play from the very start.
        GemIcon.FromStart -> Glyph(listOf(rect(-1f, -1f, -0.7f, 1f), listOf(pt(-0.45f, -1f), pt(1f, 0f), pt(-0.45f, 1f))))
        GemIcon.JumpAhead -> jumpAhead()
        GemIcon.JumpBack -> jumpAhead().mirrored()
        // An arrow down, clear of the line it points at: put it on the phone.
        GemIcon.Install -> Glyph(
            listOf(arrow(listOf(pt(0f, -1f), pt(0f, 0.5f)), back = 0.5f, spread = 0.5f, half = Half)) +
                band(listOf(pt(-1f, 1f), pt(1f, 1f)), Half),
        )
        // An arrow up, leaving the line it stood on: take it off the phone.
        GemIcon.Remove -> Glyph(
            listOf(arrow(listOf(pt(0f, 0.5f), pt(0f, -1f)), back = 0.5f, spread = 0.5f, half = Half)) +
                band(listOf(pt(-1f, 1f), pt(1f, 1f)), Half),
        )
        // A box open at its upper right, and an arrow leaving through the gap: go into the app.
        GemIcon.Open -> Glyph(
            band(listOf(pt(0.05f, -1f), pt(-1f, -1f), pt(-1f, 1f), pt(1f, 1f), pt(1f, 0.05f)), Half) +
                listOf(arrow(listOf(pt(-0.1f, 0.1f), pt(1f, -1f)), back = 0.39f, spread = 0.39f, half = Half)),
        )
        // A chevron pointing down: there is more below.
        GemIcon.More -> Glyph(band(listOf(pt(-1f, -0.35f), pt(0f, 0.45f), pt(1f, -0.35f)), Half))
        // A tick: a change kept, where nothing new is added.
        GemIcon.Done -> Glyph(band(listOf(pt(-1f, 0.05f), pt(-0.35f, 0.7f), pt(1f, -0.65f)), Half))
        // A paper dart pointing right, its tail notched.
        GemIcon.Send -> Glyph(listOf(listOf(pt(-1f, -1f), pt(1f, 0f), pt(-1f, 1f), pt(-0.5f, 0f))))
        // The rating's three looks: an outline for no rating, filled for liked, and the outline
        // cracked for disliked, the crack standing clear inside it.
        GemIcon.Heart -> Glyph(band(heartLine(), Half, closed = true))
        GemIcon.HeartFull -> Glyph(listOf(heartLine()))
        GemIcon.HeartBroken -> Glyph(
            band(heartLine(), Half, closed = true) +
                band(listOf(pt(0.05f, 0f), pt(-0.13f, 0.18f), pt(0.1f, 0.32f), pt(0f, 0.44f)), Half * 0.75f),
        )
        GemIcon.Mix -> mix()
        GemIcon.NoiseOff -> noiseOff()
        // The listener walled in by a closed ring: sound kept out.
        GemIcon.NoiseCancelling -> Glyph(listOf(listener()) + band(arc(pt(0f, 0f), NoiseRing, 0f, 360f).dropLast(1), Half, closed = true))
        // The ring broken all round, so sound passes through.
        GemIcon.NoiseTransparency -> Glyph(listOf(listener()) + dashes((0 until 8).map { 22.5f + 45f * it }))
        // Half of each: closed on the left, broken on the right, as the mode moves between the two.
        GemIcon.NoiseAdaptive -> Glyph(listOf(listener()) + band(arc(pt(0f, 0f), NoiseRing, 90f, 270f), Half) + dashes(listOf(-45f, 0f, 45f)))
    }

    // Noise control's four icons share one picture: a dot for the listener inside a ring for what
    // stands between them and the world, its radius [NoiseRing]. The ring is broken into dashes of
    // [DashSpan] degrees each where sound comes through.
    private const val NoiseRing = 1f
    private const val DashSpan = 18f

    private fun listener(): GlyphOutline = arc(pt(0f, 0f), 0.32f, 0f, 360f).dropLast(1)

    /** Short pieces of the noise ring, one centred on each of [centres] degrees. */
    private fun dashes(centres: List<Float>): List<GlyphOutline> =
        centres.flatMap { c -> band(arc(pt(0f, 0f), NoiseRing, c - DashSpan / 2f, c + DashSpan / 2f, steps = 8), Half) }

    /**
     * Off: the ring struck through by a slash from upper left to lower right, with no listener
     * inside. The ring stops short either side of the slash, so no line lies over another.
     */
    private fun noiseOff(): Glyph {
        val gap = 30f
        val reach = 1.15f
        val d = reach / sqrt(2f)
        return Glyph(
            band(arc(pt(0f, 0f), NoiseRing, 45f + gap, 225f - gap), Half) +
                band(arc(pt(0f, 0f), NoiseRing, 225f + gap, 405f - gap), Half) +
                band(listOf(pt(-d, -d), pt(d, d)), Half),
        )
    }

    /**
     * A dot with two arcs either side of it, spreading out like a signal: music that keeps
     * coming. Each arc is its own line, clear of the dot and of the other.
     */
    private fun mix(): Glyph {
        val dot = arc(pt(0f, 0f), 0.26f, 0f, 360f).dropLast(1)
        val arcs = listOf(0.66f, 1.12f).flatMap { r ->
            band(arc(pt(0f, 0f), r, -MixSpread, MixSpread), Half) + band(arc(pt(0f, 0f), r, 180f - MixSpread, 180f + MixSpread), Half)
        }
        return Glyph(listOf(dot) + arcs)
    }

    // How far above and below the level each arc of the mix icon reaches, in degrees.
    private const val MixSpread = 42f

    /** A triangle pointing right with a bar beyond its point, clear of it. */
    private fun next() = Glyph(listOf(listOf(pt(-0.7f, -1f), pt(0.42f, 0f), pt(-0.7f, 1f)), rect(0.55f, -1f, 0.85f, 1f)))

    /**
     * Two strands crossing, each ending in an arrowhead at the right. The strand from the lower
     * left passes under the other: it stops short either side of the crossing, so no line lies
     * over another.
     */
    private fun shuffle(): Glyph {
        val over = cubic(pt(-1f, -0.6f), pt(0f, -0.6f), pt(0f, 0.6f), pt(1f, 0.6f))
        val under = cubic(pt(-1f, 0.6f), pt(0f, 0.6f), pt(0f, -0.6f), pt(1f, -0.6f))
        val before = under.takeWhile { it.x < -ShuffleGap }
        val after = under.dropWhile { it.x <= ShuffleGap }
        return Glyph(
            listOf(arrow(over, back = 0.35f, spread = 0.35f, half = Half)) +
                band(before, Half) +
                listOf(arrow(after, back = 0.35f, spread = 0.35f, half = Half)),
        )
    }

    // How far either side of the middle the lower strand of shuffle stops.
    private const val ShuffleGap = 0.42f

    /**
     * A loop with rounded corners, travelled from the top round the left, the bottom and the
     * right, and back along the top to an arrowhead that stops short of where it began.
     */
    private fun repeat(): Glyph {
        val w = 1.1f
        val h = 0.65f
        val bend = 0.45f
        val loop = buildList {
            add(pt(-0.5f, -h))
            addAll(arc(pt(-w + bend, -h + bend), bend, 270f, 180f))
            addAll(arc(pt(-w + bend, h - bend), bend, 180f, 90f))
            addAll(arc(pt(w - bend, h - bend), bend, 90f, 0f))
            addAll(arc(pt(w - bend, -h + bend), bend, 0f, -90f))
            add(pt(0f, -h))
        }
        return Glyph(listOf(arrow(loop, back = 0.32f, spread = 0.32f, half = Half)))
    }

    /** Three quarters of a circle from its right, round the bottom and up to an arrowhead at the top pointing right. */
    private fun jumpAhead(): Glyph {
        val line = arc(pt(0f, 0f), 1.25f, 0f, 270f)
        return Glyph(listOf(arrow(line, back = 0.32f, spread = 0.36f, half = Half)))
    }

    /** The middle line of a heart about one unit across each way, its point at the bottom, as one closed run. */
    private fun heartLine(): GlyphOutline {
        val left = cubic(pt(0f, 0.9f), pt(-1.6f, -0.1f), pt(-0.8f, -1.3f), pt(0f, -0.45f))
        val right = cubic(pt(0f, -0.45f), pt(0.8f, -1.3f), pt(1.6f, -0.1f), pt(0f, 0.9f))
        return left + right.drop(1).dropLast(1)
    }

    private fun Glyph.mirrored() = Glyph(outlines.map { o -> o.map { pt(-it.x, it.y) }.reversed() })

    private fun rect(left: Float, top: Float, right: Float, bottom: Float) =
        listOf(pt(left, top), pt(right, top), pt(right, bottom), pt(left, bottom))

    /** A plus whose arms reach [reach] from the middle, [half] thick to either side, with round ends: one outline. */
    private fun plus(reach: Float, half: Float): GlyphOutline = buildList {
        add(pt(-half, -half))
        addAll(arc(pt(0f, -reach), half, 180f, 360f))
        add(pt(half, -half))
        addAll(arc(pt(reach, 0f), half, 270f, 450f))
        add(pt(half, half))
        addAll(arc(pt(0f, reach), half, 0f, 180f))
        add(pt(-half, half))
        addAll(arc(pt(-reach, 0f), half, 90f, 270f))
    }

    /** Points along a circle about [centre] from [from] to [to] degrees (y down, so increasing turns clockwise). */
    fun arc(centre: GlyphPoint, radius: Float, from: Float, to: Float, steps: Int = CurveSteps): List<GlyphPoint> {
        val n = maxOf(2, (steps * abs(to - from) / 90f).toInt())
        return (0..n).map { i ->
            val a = (from + (to - from) * i / n) * PI.toFloat() / 180f
            pt(centre.x + radius * cos(a), centre.y + radius * sin(a))
        }
    }

    /** Points along a cubic curve. */
    fun cubic(a: GlyphPoint, b: GlyphPoint, c: GlyphPoint, d: GlyphPoint, steps: Int = CurveSteps): List<GlyphPoint> =
        (0..steps).map { i ->
            val t = i.toFloat() / steps
            val u = 1f - t
            a * (u * u * u) + b * (3f * u * u * t) + c * (3f * u * t * t) + d * (t * t * t)
        }

    /**
     * Where the line beside [line], [side] times [half] away from it, runs: one point at each end
     * and one at each corner, where the two sides' offsets meet. On the outside of a sharp corner
     * that meeting point would stand far out, so there the corner is cut across instead.
     */
    private fun offset(line: List<GlyphPoint>, half: Float, side: Float, closed: Boolean): List<GlyphPoint> {
        val n = line.size
        val out = ArrayList<GlyphPoint>()
        for (i in 0 until n) {
            val prev = if (i > 0) line[i - 1] else if (closed) line[n - 1] else null
            val next = if (i < n - 1) line[i + 1] else if (closed) line[0] else null
            val p = line[i]
            val nIn = prev?.let { (p - it).unit().normal() }
            val nOut = next?.let { (it - p).unit().normal() }
            when {
                nIn == null -> out += p + nOut!! * (side * half)
                nOut == null -> out += p + nIn * (side * half)
                else -> {
                    val cosTurn = nIn dot nOut
                    val dOut = (next!! - p).unit()
                    val convex = (nIn * side) dot dOut < 0f
                    val miter = (nIn + nOut) * (side * half / (1f + cosTurn))
                    if (convex && miter.length > MiterLimit * half) {
                        out += p + nIn * (side * half)
                        out += p + nOut * (side * half)
                    } else {
                        out += p + miter
                    }
                }
            }
        }
        return out
    }

    private const val MiterLimit = 2.5f

    /** The round end of a line at [end], heading [heading], from its [side] edge round to the other. */
    private fun cap(end: GlyphPoint, heading: GlyphPoint, half: Float, side: Float): List<GlyphPoint> {
        val n = heading.normal() * side
        return (1 until CapSteps).map { i ->
            val t = PI.toFloat() * i / CapSteps
            end + (n * cos(t) + heading * sin(t)) * half
        }
    }

    /**
     * A line through [line], [half] thick to either side. Open, it is one outline with round
     * ends; [closed], it is a ring: the outline outside and the one inside.
     */
    fun band(line: List<GlyphPoint>, half: Float, closed: Boolean = false): List<GlyphOutline> {
        val left = offset(line, half, 1f, closed)
        val right = offset(line, half, -1f, closed)
        if (closed) return listOf(left, right.reversed())
        val endHeading = (line.last() - line[line.size - 2]).unit()
        val startHeading = (line.first() - line[1]).unit()
        return listOf(left + cap(line.last(), endHeading, half, 1f) + right.reversed() + cap(line.first(), startHeading, half, 1f))
    }

    /**
     * A line through [shaft] ending in an arrowhead at its last point, as one outline: the head's
     * two arms reach [back] behind the point and [spread] to either side, as thick as the line.
     */
    fun arrow(shaft: List<GlyphPoint>, back: Float, spread: Float, half: Float): GlyphOutline {
        val tip = shaft.last()
        val heading = (tip - shaft[shaft.size - 2]).unit()
        val n = heading.normal()
        val left = offset(shaft, half, 1f, false)
        val right = offset(shaft, half, -1f, false)
        // Each arm, from the point back to its end; its outer edge faces forward.
        fun arm(side: Float): Arm {
            val end = tip - heading * back + n * (side * spread)
            val along = (end - tip).unit()
            var outward = along.normal()
            if ((outward dot heading) < 0f) outward = outward * -1f
            return Arm(end, along, outward)
        }
        val armLeft = arm(1f)
        val armRight = arm(-1f)
        // The two arms' outer edges meet ahead of the point.
        val point = meet(tip + armLeft.outward * half, armLeft.along, tip + armRight.outward * half, armRight.along)
        // Each arm's inner edge runs back from its end to where it meets the shaft's edge on its side.
        val joinLeft = joinShaft(armLeft, tip, half, left)
        val joinRight = joinShaft(armRight, tip, half, right)
        val startHeading = (shaft.first() - shaft[1]).unit()
        return buildList {
            add(point)
            add(armLeft.end + armLeft.outward * half)
            addAll(cap(armLeft.end, armLeft.along, half, sideOf(armLeft)))
            add(armLeft.end - armLeft.outward * half)
            add(joinLeft.at)
            addAll(left.subList(0, joinLeft.index + 1).reversed())
            // Round the tail from the left edge to the right one.
            addAll(cap(shaft.first(), startHeading, half, -1f))
            addAll(right.subList(0, joinRight.index + 1))
            add(joinRight.at)
            add(armRight.end - armRight.outward * half)
            addAll(cap(armRight.end, armRight.along, half, -sideOf(armRight)))
            add(armRight.end + armRight.outward * half)
        }
    }

    private class Arm(val end: GlyphPoint, val along: GlyphPoint, val outward: GlyphPoint)

    // Which way round an arm's cap turns to go from its outer edge to its inner one.
    private fun sideOf(arm: Arm): Float = if ((arm.along.normal() dot arm.outward) > 0f) 1f else -1f

    private class Join(val at: GlyphPoint, val index: Int)

    /** Where the inner edge of [arm] meets [edge], the shaft's edge on its side: the meeting point and the edge point before it. */
    private fun joinShaft(arm: Arm, tip: GlyphPoint, half: Float, edge: List<GlyphPoint>): Join {
        val from = arm.end - arm.outward * half
        val to = tip - arm.outward * half
        for (i in edge.size - 2 downTo 0) {
            crossing(from, to, edge[i], edge[i + 1], extend = i == edge.size - 2)?.let { return Join(it, i) }
        }
        error("an arrowhead's arm never meets its shaft")
    }

    /** Where lines through [a] heading [da] and through [b] heading [db] meet. */
    private fun meet(a: GlyphPoint, da: GlyphPoint, b: GlyphPoint, db: GlyphPoint): GlyphPoint {
        val t = ((b - a) cross db) / (da cross db)
        return a + da * t
    }

    /**
     * Where segment [a]..[b] crosses segment [c]..[d], or null. With [extend], the first segment
     * runs on past [b] and the second past [d], as an arm's edge and the shaft's last edge do
     * where they meet just beyond the point.
     */
    private fun crossing(a: GlyphPoint, b: GlyphPoint, c: GlyphPoint, d: GlyphPoint, extend: Boolean): GlyphPoint? {
        val r = b - a
        val s = d - c
        val denom = r cross s
        if (abs(denom) < 1e-9f) return null
        val t = ((c - a) cross s) / denom
        val u = ((c - a) cross r) / denom
        val tEnd = if (extend) 2f else 1f
        val uEnd = if (extend) 2f else 1f
        return if (t in 0f..tEnd && u in 0f..uEnd) a + r * t else null
    }
}
