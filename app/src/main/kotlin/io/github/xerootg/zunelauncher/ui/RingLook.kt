package io.github.xerootg.zunelauncher.ui

/**
 * Where a round button's ring sits in its box, and how its halo lights. [ringAt] is the ring's
 * middle as a share of the box's radius. [halo] is the halo's brightness from its centre out, as
 * pairs of a share of its radius and an opacity: a glowing ring, clear in the middle and
 * brightest just outside the button's own ring.
 */
enum class RingLook(val ringAt: Float, val halo: List<Pair<Float, Float>>) {
    /** Toolbar and most buttons: the ring near the edge of its box. */
    Toolbar(0.9f, listOf(0.19f to 0f, 0.61f to 0.71f, 0.66f to 0.78f, 0.83f to 0.35f, 0.98f to 0f)),

    /** Buttons set into a row or a cover: the ring drawn further in, the halo's brightest part with it. */
    Inset(0.82f, listOf(0.19f to 0f, 0.51f to 0.71f, 0.54f to 0.78f, 0.71f to 0.4f, 0.85f to 0.15f, 0.98f to 0f)),
}

/**
 * The stops of a radial gradient, as shares of [outer], that draw a ring whose middle is
 * [radius] from the centre, solid [half] to either side, softening to nothing over [feather] at
 * each edge.
 */
class RingStops(radius: Float, half: Float, feather: Float) {
    val outer = radius + half + feather
    val inner = ((radius - half - feather) / outer).coerceAtLeast(0f)
    val solidFrom = ((radius - half) / outer).coerceAtLeast(inner)
    val solidTo = (radius + half) / outer
}
