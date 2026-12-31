package com.shieldrj.radar

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.tan

/** Web Mercator, the flat map every source here speaks. North is up, and [y] grows northward. */
object Mercator {
    private const val R = 6378137.0
    const val WORLD = 2 * PI * R
    fun x(lon: Double) = R * Math.toRadians(lon)
    fun y(lat: Double) = R * ln(tan(PI / 4 + Math.toRadians(lat) / 2))
    fun lon(x: Double) = Math.toDegrees(x / R)
    fun lat(y: Double) = Math.toDegrees(2 * atan(exp(y / R)) - PI / 2)
}

data class Place(val lat: Double, val lon: Double) {
    /** To a tenth of a degree, about 6 miles, so no weather server is told where the watch really is. */
    fun rounded() = Place(Math.round(lat * 10) / 10.0, Math.round(lon * 10) / 10.0)
}

/** A picture of the ground: [place] is drawn at [cx], [cy], and one pixel is [kmPerPixel] on the ground. */
class View(val place: Place, val cx: Float, val cy: Float, val kmPerPixel: Double) {
    private val scale = kmPerPixel * 1000 / cos(Math.toRadians(place.lat))
    private val mx = Mercator.x(place.lon)
    private val my = Mercator.y(place.lat)
    fun worldX(px: Double) = mx + (px - cx) * scale
    fun worldY(py: Double) = my - (py - cy) * scale
    fun pixelX(x: Double) = (cx + (x - mx) / scale).toFloat()
    fun pixelY(y: Double) = (cy - (y - my) / scale).toFloat()
    fun pixel(lat: Double, lon: Double) = pixelX(Mercator.x(lon)) to pixelY(Mercator.y(lat))
}

/** The sun is up. Close enough to choose between a day and a night picture, not for a sunset time. */
fun isDaylight(place: Place, epochSeconds: Long): Boolean {
    val days = epochSeconds / 86400.0 - 10957.5 // since noon on January 1, 2000
    val g = Math.toRadians(357.529 + 0.98560028 * days)
    val l = Math.toRadians(280.459 + 0.98564736 * days + 1.915 * sin(g) + 0.020 * sin(2 * g))
    val tilt = Math.toRadians(23.439)
    val declination = asin(sin(tilt) * sin(l))
    val rightAscension = Math.atan2(cos(tilt) * sin(l), cos(l))
    val hour = Math.toRadians((280.46061837 + 360.98564736629 * days + place.lon) % 360) - rightAscension
    val lat = Math.toRadians(place.lat)
    val height = asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hour))
    return Math.toDegrees(height) > 8
}
