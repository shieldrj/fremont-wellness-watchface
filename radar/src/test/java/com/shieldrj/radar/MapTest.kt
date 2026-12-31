package com.shieldrj.radar

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.hypot

class MapTest {
    private val cities = City.parse(File("src/main/assets/cities.csv").readText())

    @Test
    fun namesTheTownYouAreIn() {
        assertEquals("Los Angeles", City.nearest(cities, Place(34.05, -118.24))?.name)
        assertEquals("Cincinnati", City.nearest(cities, Place(39.10, -84.52))?.name)
        assertEquals("Pomona", City.nearest(cities, Place(34.06, -117.75))?.name)
        assertEquals("a small town beside a big one", "Covington", City.nearest(cities, Place(39.08, -84.51))?.name)
        assertNull("open desert", City.nearest(cities, Place(38.5, -116.5)))
        assertEquals("the biggest come first", cities.map { it.people }.sortedDescending(), cities.map { it.people })
    }

    @Test
    fun namesStayOnTheMapAndApart() {
        val labels = Labels(203f, 298f)
        val placed = (0 until 60).mapNotNull { labels.name(30f + it * 7, 40f + (it * 53) % 270, 90f, 22f) }
        assertTrue(placed.size > 3)
        placed.forEach { s ->
            assertTrue(s.bottom <= 298f)
            s.corners.forEach { (x, y) -> assertTrue(hypot(x - 240, y - 240) <= 203f) }
        }
        for (a in placed) for (b in placed) if (a !== b) assertTrue("$a touches $b", !a.touches(b, 0f))
        assertNull("off the edge", labels.name(10f, 10f, 90f, 22f))
    }

    @Test
    fun highwaySignsKeepClearOfNames() {
        val labels = Labels(203f, 298f)
        val name = labels.name(240f, 150f, 90f, 22f)!!
        val (x, y) = labels.sign((40..440 step 5).map { it.toFloat() to 150f }, 28f, 22f)!!
        assertTrue(!Spot(x - 14, y - 11, x + 14, y + 11).touches(name))
    }

    @Test
    fun readsTheCensusHighways() {
        val roads = Road.parse(
            """{"features":[{"attributes":{"BASENAME":"10","RTTYP":"I"},"geometry":{"paths":[[[-118.2,34.05],[-118.1,34.06]],[[-118.0,34.07],[-117.9,34.07]]]}},
                {"attributes":{"BASENAME":"134","RTTYP":"S"}}]}"""
        )
        assertEquals(2, roads.size)
        assertEquals("10" to 'I', roads[0].number to roads[0].kind)
        assertArrayEquals(doubleArrayOf(-118.2, 34.05, -118.1, 34.06), roads[0].points, 0.0)
        // An error page must fail, so that it is never kept as the map of an area.
        assertThrows(Exception::class.java) { Road.parse("""{"error":{"code":500}}""") }
    }

    /** The weather servers must see a rounded place and nothing closer. */
    @Test
    fun weatherServersNeverGetTheRealPlace() {
        val a = Web.radar(Place(34.0512, -118.2437).rounded(), 100)
        val b = Web.radar(Place(34.0951, -118.1623).rounded(), 100)
        assertEquals(a, b)
        assertTrue(a.contains("TIME=1970-01-01T01:40:00Z"))
        assertNotNull(Regex("BBOX=-?\\d+,\\d+,-?\\d+,\\d+&").find(a))
    }
}
