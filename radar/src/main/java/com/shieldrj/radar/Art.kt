package com.shieldrj.radar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.io.File
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the map and the ring, on the watch's own 480 x 480 screen.
 * The dot is at 240,208 and the dark panel for the time starts at y 302. Both are also in :radarring's
 * watchface.xml, and in the radar-panel and radar-sweep layers of art/faces.html. Change all or none.
 */
object Art {
    const val SIZE = 480
    const val PANEL = 302f
    private const val KM_PER_PIXEL = 0.279
    private const val INK = 0xFFF2F7FA.toInt()
    private const val HERE = 0xFF9FD0FF.toInt()

    /** For the face: the dot sits above the time. */
    fun faceView(place: Place) = View(place, 240f, 208f, KM_PER_PIXEL)
    /** For the full screen. */
    fun wideView(place: Place) = View(place, 240f, 240f, KM_PER_PIXEL)

    fun type(context: Context, bold: Boolean = true): Typeface =
        context.resources.getFont(if (bold) R.font.barlow_semi_bold else R.font.barlow_semi_semibold)

    /** dBZ, red, green, blue, how solid. */
    private val RAIN = arrayOf(
        floatArrayOf(14f, 20f, 150f, 150f, 0f), floatArrayOf(18f, 24f, 160f, 150f, .45f), floatArrayOf(25f, 38f, 190f, 120f, .72f),
        floatArrayOf(31f, 120f, 220f, 90f, .82f), floatArrayOf(36f, 250f, 222f, 70f, .9f), floatArrayOf(41f, 255f, 150f, 40f, .95f),
        floatArrayOf(47f, 240f, 48f, 52f, 1f), floatArrayOf(56f, 235f, 60f, 190f, 1f)
    )
    /** Height in meters, red, green, blue. */
    private val LAND = arrayOf(
        floatArrayOf(0f, 24f, 35f, 48f), floatArrayOf(500f, 32f, 46f, 60f), floatArrayOf(1200f, 52f, 68f, 82f),
        floatArrayOf(2000f, 86f, 104f, 118f), floatArrayOf(3000f, 136f, 152f, 164f)
    )
    private const val SEA = 0xFF092C4A.toInt()
    private const val COAST = 0xFF76C4D8.toInt()

    private fun ramp(steps: Array<FloatArray>, v: Float, out: FloatArray) {
        val i = steps.indexOfFirst { v <= it[0] }
        val (a, b) = when (i) {
            -1 -> steps.last() to steps.last()
            0 -> steps[0] to steps[0]
            else -> steps[i - 1] to steps[i]
        }
        val t = if (a === b) 0f else (v - a[0]) / (b[0] - a[0])
        for (k in out.indices) out[k] = a[k + 1] + (b[k + 1] - a[k + 1]) * t
    }

    /** The colors for 0 to 80 dBZ in tenths, so 230,000 dots need no arithmetic. */
    private val rainColors by lazy {
        val c = FloatArray(4)
        IntArray(800) { ramp(RAIN, it / 10f, c); argb(c[3] * 255, c[0], c[1], c[2]) }
    }

    private fun argb(a: Float, r: Float, g: Float, b: Float) =
        (a.toInt() shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)

    /** Land, sea, highways and names. [dir] keeps what was downloaded, so each area is fetched once. */
    class Ground(val under: Bitmap, val over: Bitmap)

    fun ground(context: Context, view: View, dir: File, cities: List<City>, floorY: Float, radius: Float): Ground {
        val under = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val over = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val land = Terrain.heights(view, dir)
        val px = IntArray(SIZE * SIZE)
        val line = IntArray(SIZE * SIZE)
        val c = FloatArray(3)
        for (y in 0 until SIZE) for (x in 0 until SIZE) {
            val k = y * SIZE + x
            val h = land[k]
            val right = land[y * SIZE + min(x + 1, SIZE - 1)]
            val below = land[min(y + 1, SIZE - 1) * SIZE + x]
            if (h > 0.5f) {
                ramp(LAND, h, c)
                // Lit from the northwest, as on a printed map.
                val slope = (right - land[y * SIZE + max(x - 1, 0)]) + (below - land[max(y - 1, 0) * SIZE + x])
                val light = (1 + slope * 0.0011f).coerceIn(.55f, 1.6f)
                px[k] = argb(255f, c[0] * light, c[1] * light, c[2] * light)
            } else px[k] = SEA
            if ((h > 0.5f) != (right > 0.5f) || (h > 0.5f) != (below > 0.5f)) line[k] = COAST
        }
        under.setPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        over.setPixels(line, 0, SIZE, 0, 0, SIZE, SIZE)
        writeOver(context, Canvas(over), view, Roads.around(view, dir), cities, floorY, radius)
        return Ground(under, over)
    }

    private fun writeOver(context: Context, canvas: Canvas, view: View, roads: List<Road>, cities: List<City>, floorY: Float, radius: Float) {
        val paths = Path()
        val byNumber = LinkedHashMap<Pair<Char, String>, MutableList<Pair<Float, Float>>>()
        for (r in roads) {
            val spots = List(r.points.size / 2) { view.pixel(r.points[it * 2 + 1], r.points[it * 2]) }
            spots.forEachIndexed { i, (x, y) -> if (i == 0) paths.moveTo(x, y) else paths.lineTo(x, y) }
            if (r.number.length <= 3 && r.number.all { it.isDigit() }) byNumber.getOrPut(r.kind to r.number) { mutableListOf() } += spots
        }
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
        canvas.drawPath(paths, pen.apply { color = 0x99050C14.toInt(); strokeWidth = 4.8f })
        canvas.drawPath(paths, pen.apply { color = 0xFFC3D2DC.toInt(); strokeWidth = 2.2f })

        val labels = Labels(radius, floorY)
        labels.keep(Spot(view.cx - 18, view.cy - 18, view.cx + 18, view.cy + 18))
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type(context); strokeJoin = Paint.Join.ROUND }

        fun write(s: String, spot: Spot, size: Float, ink: Int) {
            text.textSize = size
            text.textAlign = Paint.Align.LEFT
            text.style = Paint.Style.STROKE; text.strokeWidth = 6f; text.color = 0xE0050C14.toInt()
            canvas.drawText(s, spot.left, spot.bottom - size * .16f, text)
            text.style = Paint.Style.FILL; text.color = ink
            canvas.drawText(s, spot.left, spot.bottom - size * .16f, text)
        }

        val here = City.nearest(cities, view.place)
        here?.let {
            text.textSize = 25f
            val w = text.measureText(it.name)
            val spot = Spot(view.cx - w / 2, view.cy - 44, view.cx + w / 2, view.cy - 19)
            labels.keep(spot)
            write(it.name, spot, 25f, HERE)
        }
        // The biggest few that have room.
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        var written = 0
        for (city in cities) {
            if (written == 4) break
            if (city === here) continue
            val (x, y) = view.pixel(city.place.lat, city.place.lon)
            if (x < 0 || y < 0 || x > SIZE || y > floorY) continue
            text.textSize = 22f
            val spot = labels.name(x, y, text.measureText(city.name), 22f) ?: continue
            canvas.drawCircle(x, y, 3.5f, dot)
            write(city.name, spot, 22f, INK)
            written++
        }
        // Interstates first, then US highways, then the state's own.
        val sign = Paint(Paint.ANTI_ALIAS_FLAG)
        byNumber.entries.sortedWith(compareBy({ "IUS".indexOf(it.key.first) }, { -it.value.size })).fold(0) { signs, (key, points) ->
            if (signs == 5) return@fold signs
            text.textSize = 17f
            val w = text.measureText(key.second) + 11
            val (x, y) = labels.sign(points, w, 22f) ?: return@fold signs
            val box = RectF(x - w / 2, y - 11, x + w / 2, y + 11)
            canvas.drawRoundRect(box, 6f, 6f, sign.apply { style = Paint.Style.FILL; color = 0xFF0B1A26.toInt() })
            canvas.drawRoundRect(box, 6f, 6f, sign.apply { style = Paint.Style.STROKE; strokeWidth = 1.6f; color = 0xFFB9C9D4.toInt() })
            text.textAlign = Paint.Align.CENTER; text.style = Paint.Style.FILL; text.color = 0xFFE4EDF3.toInt()
            canvas.drawText(key.second, x, y + 6.2f, text)
            signs + 1
        }
    }

    /** Where each dot of [view] falls in a radar or satellite picture around [center]. */
    private inline fun overlay(view: View, center: Place, color: (Float, Float) -> Int): Bitmap {
        val wide = View(center, Web.SQUARES / 2f, Web.SQUARES / 2f, Web.KM / Web.SQUARES)
        val xs = FloatArray(SIZE) { wide.pixelX(view.worldX(it.toDouble())) }
        val ys = FloatArray(SIZE) { wide.pixelY(view.worldY(it.toDouble())) }
        val px = IntArray(SIZE * SIZE) { color(xs[it % SIZE], ys[it / SIZE]) }
        return Bitmap.createBitmap(px, SIZE, SIZE, Bitmap.Config.ARGB_8888)
    }

    fun rainLayer(view: View, center: Place, rain: Rain): Bitmap {
        val soft = rain.smooth()
        return overlay(view, center) { x, y -> rainColors[(soft.at(x, y) * 10).toInt().coerceIn(0, 799)] }
    }

    /** White and gray things in the daylight picture are clouds. Desert and city are neither white enough nor gray enough. */
    fun cloudLayer(view: View, center: Place, satellite: IntArray): Bitmap {
        val thick = Rain(Web.SQUARES, FloatArray(satellite.size) {
            val p = satellite[it]
            val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
            val low = min(r, min(g, b)); val tint = max(r, max(g, b)) - low
            ((low - 85) / 130f).coerceIn(0f, 1f) * (1 - (tint - 22) / 26f).coerceIn(0f, 1f)
        })
        val soft = thick.smooth()
        return overlay(view, center) { x, y -> argb(soft.at(x, y) * 225, 236f, 243f, 248f) }
    }

    /** Whether any of a rain picture is above the time panel, where it can be seen. */
    fun shows(rain: Bitmap): Boolean {
        val px = IntArray(SIZE * PANEL.toInt())
        rain.getPixels(px, 0, SIZE, 0, 0, SIZE, PANEL.toInt())
        return px.count { it ushr 24 > 100 } > 150
    }

    fun map(ground: Ground?, weather: Bitmap?, view: View, note: String?, context: Context): Bitmap {
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (ground == null) c.drawColor(0xFF18232F.toInt()) else c.drawBitmap(ground.under, 0f, 0f, null)
        weather?.let { c.drawBitmap(it, 0f, 0f, null) }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.3f; color = 0x735FD3E8 }
        for (miles in 10..30 step 10) c.drawCircle(view.cx, view.cy, (miles * 1.609 / view.kmPerPixel).toFloat(), ring)
        ground?.let { c.drawBitmap(it.over, 0f, 0f, null) }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawCircle(view.cx, view.cy, 16f, dot.apply { color = 0x593C96FF })
        c.drawCircle(view.cx, view.cy, 9f, dot.apply { color = 0xFF2F8DFF.toInt() })
        c.drawCircle(view.cx, view.cy, 9f, dot.apply { style = Paint.Style.STROKE; strokeWidth = 3.5f; color = -1 })
        note?.let { pill(context, c, it, 70f) }
        return out
    }

    /** Words on a dark pill, for when the picture is old or missing. */
    fun pill(context: Context, c: Canvas, words: String, y: Float, size: Float = 24f) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type(context); textSize = size; textAlign = Paint.Align.CENTER }
        val w = p.measureText(words) / 2 + 14
        p.color = 0xF0071019.toInt()
        c.drawRoundRect(RectF(240 - w, y - size * .72f, 240 + w, y + size * .72f), size * .72f, size * .72f, p)
        p.color = 0xFFFFCF4D.toInt()
        c.drawText(words, 240f, y + size * .35f, p)
    }

    private const val BED = 0xFF1D2F3E.toInt()

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun part(shift: Int) = (a shr shift and 255) * (1 - t) + (b shr shift and 255) * t
        return argb(255f, part(16), part(8), part(0))
    }

    /** The next hour around the rim. Each minute's color is where the minute hand will be then, fainter as it gets less sure. */
    fun ring(minuteNow: Int, next: FloatArray): Bitmap {
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 19f }
        val box = RectF(15f, 15f, 465f, 465f)
        for (i in 0 until 60) {
            val minute = (minuteNow + i) % 60
            val v = next.getOrElse(i) { 0f }
            p.color = if (v.isNaN() || Forecast.level(v) == 0) BED else blend(BED, rainColors[(v * 10).toInt().coerceIn(180, 799)], Forecast.sureness(i))
            // A wider gap every 5 minutes, so it reads as a clock.
            val gap = if (minute % 5 == 4) 1.5f else 0f
            c.drawArc(box, minute * 6f - 90 + if (minute % 5 == 0) 1.5f else 0f, 6f - gap - (if (minute % 5 == 0) 1.5f else 0f) + .1f, false, p)
        }
        return out
    }
}

/** Ground heights from public elevation tiles. */
object Terrain {
    private const val Z = 9
    private const val TILES = 1 shl Z

    fun heights(view: View, dir: File): FloatArray {
        val size = Art.SIZE
        val tile = Mercator.WORLD / TILES
        fun col(px: Double) = (view.worldX(px) + Mercator.WORLD / 2) / tile
        fun row(py: Double) = (Mercator.WORLD / 2 - view.worldY(py)) / tile
        val x0 = floor(col(0.0)).toInt(); val x1 = floor(col(size + 1.0)).toInt()
        val y0 = floor(row(0.0)).toInt(); val y1 = floor(row(size + 1.0)).toInt()
        val across = (x1 - x0 + 1) * 256
        val down = (y1 - y0 + 1) * 256
        val all = FloatArray(across * down)
        val wanted = (y0..y1).flatMap { y -> (x0..x1).map { it to y } }
        val px = IntArray(256 * 256)
        for ((x, y) in wanted) {
            val bytes = Keep.file(dir, "land-$x-$y.png") { Web.bytes(Web.terrain(Z, Math.floorMod(x, TILES), y)) }
            val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            b.getPixels(px, 0, 256, 0, 0, 256, 256)
            b.recycle()
            for (j in 0 until 256) for (i in 0 until 256) {
                val p = px[j * 256 + i]
                all[((y - y0) * 256 + j) * across + (x - x0) * 256 + i] =
                    (p shr 16 and 255) * 256f + (p shr 8 and 255) + (p and 255) / 256f - 32768f
            }
        }
        return FloatArray(size * size) { k ->
            val u = ((col((k % size).toDouble()) - x0) * 256 - .5).coerceIn(0.0, across - 1.01)
            val v = ((row((k / size).toDouble()) - y0) * 256 - .5).coerceIn(0.0, down - 1.01)
            val i = u.toInt(); val j = v.toInt()
            val f = (u - i).toFloat(); val g = (v - j).toFloat()
            val n = j * across + i
            (all[n] * (1 - f) + all[n + 1] * f) * (1 - g) + (all[n + across] * (1 - f) + all[n + across + 1] * f) * g
        }
    }
}

object Roads {
    fun around(view: View, dir: File): List<Road> {
        val s = Art.SIZE.toDouble()
        val west = floor(Mercator.lon(view.worldX(0.0))).toInt(); val east = floor(Mercator.lon(view.worldX(s))).toInt()
        val south = floor(Mercator.lat(view.worldY(s))).toInt(); val north = floor(Mercator.lat(view.worldY(0.0))).toInt()
        return (south..north).flatMap { lat ->
            (west..east).flatMap { lon ->
                Road.parse(Keep.file(dir, "roads-$lat-$lon.json") { Web.bytes(Web.roads(lat, lon)).also { Road.parse(String(it)) } }.decodeToString())
            }
        }
    }
}

/** Downloads that never change, kept on the watch. The oldest go first when there are too many. */
object Keep {
    private const val MOST = 90

    fun file(dir: File, name: String, fetch: () -> ByteArray): ByteArray {
        val f = File(dir, name)
        if (f.exists() && f.length() > 0) {
            f.setLastModified(System.currentTimeMillis())
            return f.readBytes()
        }
        val bytes = fetch()
        dir.mkdirs()
        // Written aside first, so a stop halfway cannot leave half a file behind.
        val part = File(dir, "$name.part")
        part.writeBytes(bytes)
        part.renameTo(f)
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(MOST)?.forEach { it.delete() }
        return bytes
    }
}
