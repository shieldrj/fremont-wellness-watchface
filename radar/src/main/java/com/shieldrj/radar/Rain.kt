package com.shieldrj.radar

import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One radar picture as rain strength in dBZ, the radar's own scale. 0 is no rain. */
class Rain(val size: Int, val dbz: FloatArray) {

    /** Smoothly between the squares. Outside the picture is no rain. */
    fun at(x: Float, y: Float): Float {
        val i = Math.floor(x.toDouble()).toInt()
        val j = Math.floor(y.toDouble()).toInt()
        if (i < 0 || j < 0 || i >= size - 1 || j >= size - 1) return 0f
        val f = x - i
        val g = y - j
        val k = j * size + i
        return (dbz[k] * (1 - f) + dbz[k + 1] * f) * (1 - g) + (dbz[k + size] * (1 - f) + dbz[k + size + 1] * f) * g
    }

    /** The average within about [r] squares. */
    fun near(x: Float, y: Float, r: Float): Float {
        var sum = 0f
        for (b in -2..2) for (a in -2..2) sum += at(x + a * r / 2, y + b * r / 2)
        return sum / 25
    }

    fun shrunk(by: Int): Rain {
        val n = size / by
        val out = FloatArray(n * n)
        for (j in 0 until n) for (i in 0 until n) {
            var sum = 0f
            for (b in 0 until by) for (a in 0 until by) sum += dbz[(j * by + b) * size + i * by + a]
            out[j * n + i] = sum / (by * by)
        }
        return Rain(n, out)
    }

    /** Softer edges, for drawing only: NOAA's squares are a kilometer wide and look like bricks. */
    fun smooth(times: Int = 2): Rain {
        var from = dbz
        repeat(times) {
            for (step in intArrayOf(1, size)) {
                val to = from.copyOf()
                for (k in step until from.size - step) to[k] = (from[k - step] + 2 * from[k] + from[k + step]) / 4
                from = to
            }
        }
        return Rain(size, from)
    }

    companion object {
        /** NOAA's color key, every 1.2 dBZ from -1.4. */
        private val KEY = ("8992b2 7d8aaf 7181ac 6578a8 5d71a6 556ba4 4d66a2 46609f 4669a5 4d7cb1 538fbc 5aa1c8 5cb1ca 59babf " +
            "57c4b5 54ceaa 4ed699 3dd677 2dd655 1dd633 0ed414 0dc112 0caf11 0b9c10 0b890f 0a7e0d 0a740c 096a0a 096009 357507 " +
            "709505 abb503 e6d401 fcdb06 f7d011 f2c41c edb927 ecb229 f1b21e f6b113 fbb108 f90001 e30405 cc0809 b60c0d a20f10 " +
            "a60b0c a90808 ad0404 b00000 f8e0fe f2bffd eb9dfc e47cfc e874fc ee74fd f574fe fc74fe a000f6 8c00ec 7800e2 6400d7")
            .split(" ").map { it.toInt(16) }

        /** Below the start of the key: haze, birds and bugs. */
        private val HAZE = listOf(0x9c9c9c, 0xc8c8a0, 0xa0a078, 0xb4b4b4)

        fun strength(argb: Int): Float {
            if (argb ushr 24 < 40) return 0f
            fun gap(c: Int): Int {
                val r = (argb shr 16 and 255) - (c shr 16 and 255)
                val g = (argb shr 8 and 255) - (c shr 8 and 255)
                val b = (argb and 255) - (c and 255)
                return r * r + g * g + b * b
            }
            val best = KEY.indices.minBy { gap(KEY[it]) }
            if (HAZE.any { gap(it) < gap(KEY[best]) }) return 0f
            return max(0f, best * 1.2f - 1.4f)
        }

        fun read(size: Int, argb: IntArray): Rain {
            val known = HashMap<Int, Float>()
            return Rain(size, FloatArray(argb.size) { known.getOrPut(argb[it]) { strength(argb[it]) } })
        }
    }
}

/** A radar picture and the minute it was taken. */
class Frame(val minute: Long, val rain: Rain)

/** How the rain is moving, in squares a minute. [match] is how well that explains the pictures, up to 1. */
data class Motion(val right: Float, val down: Float, val match: Float)

object Forecast {
    /** Below this the pictures do not agree on a direction, so there is nothing honest to say about the next hour. */
    const val TRUSTED = 0.45f

    /** The one steady movement that best carries every older picture onto the newest. Null without two pictures. */
    fun motion(frames: List<Frame>, kmPerSquare: Float): Motion? {
        val newest = frames.maxByOrNull { it.minute } ?: return null
        val older = frames.filter { newest.minute - it.minute in 8..35 }
        if (older.isEmpty()) return null
        val by = 4
        val now = newest.rain.shrunk(by)
        val before = older.map { it.rain.shrunk(by) to (newest.minute - it.minute).toFloat() }
        val unit = 1 / (60 * kmPerSquare * by) // km/h to small squares a minute

        fun score(east: Int, south: Int): Float =
            before.map { (r, minutes) -> likeness(r, now, east * unit * minutes, south * unit * minutes) }.average().toFloat()

        var best = Triple(0, 0, -1f)
        fun search(range: IntProgression, aroundEast: Int, aroundSouth: Int) {
            for (s in range) for (e in range) {
                val v = score(aroundEast + e, aroundSouth + s)
                if (v > best.third) best = Triple(aroundEast + e, aroundSouth + s, v)
            }
        }
        search(-120..120 step 10, 0, 0)
        val (e, s) = best
        search(-8..8 step 2, e, s)
        return Motion(best.first * unit * by, best.second * unit * by, best.third)
    }

    /** How alike [b] is to [a] slid by [dx], [dy]: 1 is the same, 0 is no relation. */
    private fun likeness(a: Rain, b: Rain, dx: Float, dy: Float): Float {
        var n = 0
        var sa = 0f; var sb = 0f; var aa = 0f; var bb = 0f; var ab = 0f
        for (y in 1 until b.size - 1 step 2) for (x in 1 until b.size - 1 step 2) {
            val i = (x - dx).roundToInt()
            val j = (y - dy).roundToInt()
            if (i < 0 || j < 0 || i >= a.size || j >= a.size) continue
            val p = a.dbz[j * a.size + i]
            val q = b.dbz[y * b.size + x]
            n++; sa += p; sb += q; aa += p * p; bb += q * q; ab += p * q
        }
        val spread = (aa - sa * sa / max(n, 1)) * (bb - sb * sb / max(n, 1))
        return if (n < b.size * b.size / 10 || spread <= 1f) 0f else (ab - sa * sb / n) / sqrt(spread)
    }

    /** Rain strength at [x], [y] for each of the 60 minutes that start [age] minutes after the picture. */
    fun nextHour(rain: Rain, motion: Motion?, x: Float, y: Float, age: Int, squaresPerKm: Float): FloatArray {
        val m = motion?.takeIf { it.match >= TRUSTED } ?: return FloatArray(60) { Float.NaN }
        return FloatArray(60) { rain.near(x - m.right * (it + age), y - m.down * (it + age), 1.5f * squaresPerKm) }
    }

    /** 0 dry, 1 light, 2 steady, 3 heavy. */
    fun level(dbz: Float) = when {
        dbz >= 38 -> 3
        dbz >= 30 -> 2
        dbz >= 18 -> 1
        else -> 0
    }

    private val NAMES = listOf("Dry", "Light rain", "Steady rain", "Heavy rain")

    /**
     * How far ahead to put into words. Scored on two hours of a real storm (December 31, 2026, Los Angeles), "rain or
     * no rain" was right 82% of the time 10 minutes ahead, 73% at 30 and 57% at 60, where guessing no change did as well.
     */
    private const val SURE = 40

    /** How strongly to color a minute this far ahead: full for the first 20, then fading. */
    fun sureness(ahead: Int) = (1 - (ahead - 20) / 55f).coerceIn(0.3f, 1f)

    /** What is coming, in a few words. */
    fun words(next: FloatArray): String {
        if (next.isEmpty() || next.any { it.isNaN() }) return "Rain nearby"
        val levels = next.map(::level)
        val now = levels.take(3).max()
        fun round(m: Int) = max(5, (m / 5f).roundToInt() * 5)
        // A change must last 4 minutes to count.
        fun from(test: (Int) -> Boolean) = (3..SURE).firstOrNull { m -> (m until m + 4).all { test(levels[it]) } }
        val worse = from { it > now }
        val stops = from { it == 0 }
        return when {
            worse != null && (now == 0 || levels[worse] >= 2) -> "${NAMES[levels[worse]]} in ${round(worse)} min"
            now == 0 -> "No rain soon"
            stops != null -> "${NAMES[now]}, stops in ${round(stops)} min"
            else -> "${NAMES[now]} for now"
        }
    }

    /** Whether any rain worth drawing is in the picture. A few stray specks are not. */
    fun isWet(rain: Rain) = rain.dbz.count { it >= 18 } > rain.dbz.size / 2000

}
