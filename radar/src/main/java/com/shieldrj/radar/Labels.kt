package com.shieldrj.radar

import kotlin.math.hypot

/** A rectangle on the watch. Kept apart from Android's so the tests can use it. */
data class Spot(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun touches(o: Spot, gap: Float = 4f) = left < o.right + gap && o.left < right + gap && top < o.bottom + gap && o.top < bottom + gap
    val corners get() = listOf(left to top, right to top, left to bottom, right to bottom)
}

/** Where the names and the highway signs go. Few of them, big, and never on top of each other. */
class Labels(private val radius: Float, private val floor: Float, private val center: Float = 240f) {
    private val taken = mutableListOf<Spot>()

    private fun fits(s: Spot) = s.bottom <= floor &&
        s.corners.all { (x, y) -> hypot(x - center, y - center) <= radius } && taken.none { it.touches(s) }

    fun keep(s: Spot) { taken += s }

    /** The best free place for a name [w] by [h] beside the dot at [x], [y], or null. */
    fun name(x: Float, y: Float, w: Float, h: Float): Spot? {
        val dot = Spot(x - 4, y - 4, x + 4, y + 4)
        if (!fits(dot)) return null
        return listOf(
            Spot(x - w / 2, y - h - 8, x + w / 2, y - 8), Spot(x - w / 2, y + 8, x + w / 2, y + h + 8),
            Spot(x + 9, y - h / 2, x + 9 + w, y + h / 2), Spot(x - 9 - w, y - h / 2, x - 9, y + h / 2),
            Spot(x - w + 12, y + 8, x + 12, y + h + 8), Spot(x - w + 12, y - h - 8, x + 12, y - 8),
        ).firstOrNull(::fits)?.also { keep(it); keep(dot) }
    }

    /** The point along a highway where its sign has the most room, or null. */
    fun sign(points: List<Pair<Float, Float>>, w: Float, h: Float): Pair<Float, Float>? =
        points.filter { (x, y) -> fits(Spot(x - w / 2, y - h / 2, x + w / 2, y + h / 2)) }.maxByOrNull { (x, y) ->
            val room = taken.minOfOrNull { hypot(x - (it.left + it.right) / 2, y - (it.top + it.bottom) / 2) } ?: 0f
            // Room matters, but a sign by the rim is harder to follow than one near the middle.
            minOf(room, 90f) - hypot(x - center, y - center) * 0.25f
        }?.also { (x, y) -> keep(Spot(x - w / 2, y - h / 2, x + w / 2, y + h / 2)) }
}
