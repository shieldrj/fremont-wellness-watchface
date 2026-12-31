import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarRingFaceTest : FaceFile() {

    /** Both slots must fill themselves from the Radar app: the debug build first, as that is the one on the watch. */
    @Test
    fun radarAppFillsEverySlot() {
        val asked = elements("DefaultProviderPolicy").map { policy ->
            val first = policy.getAttribute("primaryProvider")
            assertEquals(first.replace("radar.debug/", "radar/"), policy.getAttribute("secondaryProvider"))
            first
        }
        assertEquals(listOf("MapService", "RingService").map { "com.shieldrj.radar.debug/com.shieldrj.radar.$it" }, asked)
        elements("ComplicationSlot").forEach { assertEquals(listOf(0, 0, 480, 480), area(it)) }
    }

    /** Robert asked for hours, minutes and seconds, the temperature, and the high and low. None may wait for the app. */
    @Test
    fun showsTheTimeWithSecondsAndTheTemperatures() {
        val outside = childrenOf(elements("Scene").single()).filter { it.tagName != "ComplicationSlot" }
        fun shown(group: String) = outside.single { it.getAttribute("name") == group }.getElementsByTagName("Parameter")
            .let { n -> (0 until n.length).map { n.item(it).attributes.getNamedItem("expression").nodeValue } }
        assertTrue(shown("time").containsAll(listOf("[MINUTE_Z]", "[SECOND_TENS_DIGIT]", "[SECOND_UNITS_DIGIT]")))
        assertEquals(
            listOf("[WEATHER.TEMPERATURE]", "[WEATHER.DAY_TEMPERATURE_HIGH]", "[WEATHER.DAY_TEMPERATURE_LOW]"), shown("weather")
        )
    }

    /** The beam must turn around the dot that the app draws at 240,208. */
    @Test
    fun beamTurnsAroundTheDot() {
        val (x, y, right, bottom) = area(outsideNamed("beam"))
        assertEquals(240 to 208, (x + right) / 2 to (y + bottom) / 2)
    }

    private fun outsideNamed(name: String) = elements("PartImage").single { it.getAttribute("name") == name }
}
