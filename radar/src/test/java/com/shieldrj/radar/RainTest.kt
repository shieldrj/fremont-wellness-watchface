package com.shieldrj.radar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.exp

class RainTest {

    /** Made-up showers, drifting [right] and [down] squares a minute. */
    private fun storm(minute: Int, right: Float, down: Float): Frame {
        val blobs = listOf(Triple(150f, 200f, 22f), Triple(230f, 250f, 30f), Triple(300f, 140f, 16f), Triple(210f, 330f, 26f), Triple(340f, 300f, 20f))
        return Frame(minute.toLong(), Rain(480, FloatArray(480 * 480) { k ->
            val x = k % 480 - right * minute
            val y = k / 480 - down * minute
            blobs.maxOf { (bx, by, r) -> 50 * exp(-((x - bx) * (x - bx) + (y - by) * (y - by)) / (2 * r * r)) }
        }))
    }

    @Test
    fun readsNoaaColors() {
        assertEquals(0f, Rain.strength(0), 0f)
        assertEquals(22.6f, Rain.strength(0xFF0ED414.toInt()), 0.1f)
        assertEquals(47.8f, Rain.strength(0xFFF90001.toInt()), 0.1f)
        assertEquals("tan haze is not rain", 0f, Rain.strength(0xFFC8C8A0.toInt()), 0f)
        assertTrue(Rain.strength(0xFFFDDB08.toInt()) in 36f..40f)
    }

    @Test
    fun findsWhichWayAStormMoves() {
        val m = Forecast.motion(listOf(0, 10, 20, 30).map { storm(it, 1.4f, -1.1f) }, 0.5f)!!
        assertEquals(1.4f, m.right, 0.12f)
        assertEquals(-1.1f, m.down, 0.12f)
        assertTrue(m.match > 0.9f)
    }

    @Test
    fun rainArrivesWhenTheStormDoes() {
        val frames = listOf(0, 10, 20).map { storm(it, 2f, 0f) }
        val m = Forecast.motion(frames, 0.5f)
        // The shower at 150,200 is at 190,200 by minute 20. A point 80 squares ahead of it is 40 minutes away.
        val next = Forecast.nextHour(frames.last().rain, m, 270f, 200f, 0, 2f)
        assertEquals(40, next.indices.maxBy { if (it < 20) 0f else next[it] })
    }

    private fun assertEquals(expected: Int, actual: Int) = assertTrue("$actual is not near $expected", abs(expected - actual) <= 4)

    @Test
    fun aPictureTakenEarlierIsAlreadyFurtherAlong() {
        val frames = listOf(0, 10, 20).map { storm(it, 2f, 0f) }
        val m = Forecast.motion(frames, 0.5f)
        val fresh = Forecast.nextHour(frames.last().rain, m, 270f, 200f, 0, 2f)
        val old = Forecast.nextHour(frames.last().rain, m, 270f, 200f, 6, 2f)
        assertEquals(fresh[30], old[24], 0.01f)
    }

    /** With one picture, or pictures that do not agree, it must not guess. */
    @Test
    fun saysNothingWithoutAClearDirection() {
        assertNull(Forecast.motion(listOf(storm(0, 1f, 1f)), 0.5f))
        val next = Forecast.nextHour(storm(0, 1f, 1f).rain, null, 240f, 240f, 0, 2f)
        assertTrue(next.all { it.isNaN() })
        assertEquals("Rain nearby", Forecast.words(next))
        val poor = Motion(1f, 1f, 0.2f)
        assertTrue(Forecast.nextHour(storm(0, 1f, 1f).rain, poor, 240f, 240f, 0, 2f).all { it.isNaN() })
    }

    @Test
    fun saysWhatIsComingInWords() {
        fun hour(vararg parts: Pair<Int, Float>) = parts.flatMap { (n, v) -> List(n) { v } }.toFloatArray()
        assertEquals("No rain soon", Forecast.words(hour(60 to 0f)))
        assertEquals("Heavy rain in 20 min", Forecast.words(hour(20 to 25f, 40 to 44f)))
        assertEquals("Light rain in 10 min", Forecast.words(hour(11 to 5f, 49 to 24f)))
        assertEquals("Steady rain, stops in 30 min", Forecast.words(hour(31 to 33f, 29 to 0f)))
        assertEquals("Light rain for now", Forecast.words(hour(60 to 24f)))
        assertEquals("a 2-minute gap is not the end", "Light rain for now", Forecast.words(hour(20 to 24f, 2 to 0f, 38 to 24f)))
    }

    /** The backtest below says an hour ahead is a coin toss, so the words must not promise it, and the ring must fade. */
    @Test
    fun promisesLessTheFurtherAhead() {
        val late = FloatArray(60) { if (it < 50) 0f else 45f }
        assertEquals("No rain soon", Forecast.words(late))
        assertEquals(1f, Forecast.sureness(10), 0f)
        assertTrue(Forecast.sureness(30) > Forecast.sureness(45) && Forecast.sureness(45) > Forecast.sureness(59))
    }

    @Test
    fun aFewSpecksAreNotRain() {
        assertFalse(Forecast.isWet(Rain(480, FloatArray(480 * 480) { if (it < 60) 30f else 0f })))
        assertTrue(Forecast.isWet(storm(0, 0f, 0f).rain))
    }

    @Test
    fun knowsDayFromNight() {
        val la = Place(34.05, -118.24)
        assertTrue(isDaylight(la, 1798747200)) // 2026-12-31 20:00 UTC, noon
        assertFalse(isDaylight(la, 1798786800)) // 11 hours later
        assertTrue("July, 7 PM", isDaylight(la, 1783994400 - 2 * 3600))
    }

    @Test
    fun mapsThereAndBack() {
        val v = View(Place(34.05, -118.24), 240f, 208f, 0.279)
        assertEquals(240f to 208f, v.pixel(34.05, -118.24))
        val (x, y) = v.pixel(34.055, -117.752)
        assertEquals("Pomona is 45 km east", 240 + 45 / 0.279f, x, 3f)
        assertEquals(-117.752, Mercator.lon(v.worldX(x.toDouble())), 1e-4)
        assertEquals(34.055, Mercator.lat(v.worldY(y.toDouble())), 1e-4)
        assertEquals(Place(39.1, -84.5), Place(39.1031, -84.5120).rounded())
    }

    /** Android's test setup hides Java's own picture reader, but it is there when the test runs. */
    private fun pixels(f: File): IntArray {
        val image = Class.forName("javax.imageio.ImageIO").getMethod("read", File::class.java).invoke(null, f)
        val int = Int::class.javaPrimitiveType
        return image.javaClass.getMethod("getRGB", int, int, int, int, IntArray::class.java, int, int)
            .invoke(image, 0, 0, 480, 480, null, 0, 480) as IntArray
    }

    /**
     * How good is the ring? Only runs with RADAR_BACKTEST set to a folder of real NOAA pictures named by
     * how many minutes ago they were taken (000.png, 010.png ...). It prints a score and checks nothing.
     */
    @Test
    fun backtest() {
        val dir = System.getenv("RADAR_BACKTEST")?.let(::File)
        assumeTrue(dir != null)
        val pictures = dir!!.listFiles()!!.filter { it.extension == "png" }.associate { f ->
            f.nameWithoutExtension.toInt() to Rain.read(480, pixels(f))
        }
        val report = StringBuilder()
        for (lead in 10..60 step 10) {
            var n = 0; var hit = 0; var miss = 0; var false_ = 0; var stay = 0; var wetSame = 0
            for (ago in pictures.keys.sorted()) {
                val now = pictures[ago] ?: continue
                val truth = pictures[ago - lead] ?: continue
                val frames = listOf(0, 10, 20, 30).mapNotNull { b -> pictures[ago + b]?.let { Frame(-(ago + b).toLong(), it) } }
                if (frames.size < 3) continue
                val m = Forecast.motion(frames, 0.5f) ?: continue
                if (lead == 10) report.append("ago $ago: east ${(m.right * 30).toInt()} km/h, south ${(m.down * 30).toInt()} km/h, match ${m.match}\n")
                for (y in 140..340 step 10) for (x in 140..340 step 10) {
                    val said = Forecast.level(now.near(x - m.right * lead, y - m.down * lead, 3f)) > 0
                    val was = Forecast.level(truth.near(x.toFloat(), y.toFloat(), 3f)) > 0
                    val same = Forecast.level(now.near(x.toFloat(), y.toFloat(), 3f)) > 0
                    n++
                    if (said && was) hit++ else if (was) miss++ else if (said) false_++
                    if (said == was) stay++
                    if (same == was) wetSame++
                }
            }
            if (n > 0) report.append("$lead min ahead: right ${100 * stay / n}% (no movement ${100 * wetSame / n}%), rain caught ${100 * hit / maxOf(1, hit + miss)}%, false alarms ${100 * false_ / maxOf(1, hit + false_)}%, n=$n\n")
        }
        File(dir, "report.txt").writeText(report.toString())
    }
}
