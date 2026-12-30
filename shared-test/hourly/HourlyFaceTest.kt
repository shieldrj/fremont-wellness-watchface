import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** The faces with a four-hour forecast: :civic and :glasses. */
class HourlyFaceTest : FaceFile() {

    /** One slot shows the school period by day and home air after hours. It must fill itself. */
    @Test
    fun schoolAppFillsItsSlot() {
        val providers = elements("DefaultProviderPolicy").map { it.getAttribute("primaryProvider") }
        assertEquals(
            1,
            providers.count { it.endsWith("com.shieldrj.schoolperiod.complication.PeriodComplicationService") }
        )
    }

    /** The watch reports weather as a number from 1 to 15. One left out would show no picture. */
    @Test
    fun everyKindOfWeatherHasAPictureEachHour() {
        for (hour in 1..4) {
            val handled = Regex("""\[WEATHER\.HOURS\.$hour\.CONDITION] == (\d+)""").findAll(xml)
                .map { it.groupValues[1].toInt() }.toSet()
            assertEquals((1..15).toSet(), handled)
        }
    }

    /** Robert reads the seconds, so they must stay on both faces and stay large. */
    @Test
    fun secondsAreShownLarge() {
        for (digit in listOf("SECOND_TENS_DIGIT", "SECOND_UNITS_DIGIT")) {
            val font = elements("Parameter").single { it.getAttribute("expression") == "[$digit]" }
                .parentNode.parentNode as Element
            assertTrue(font.getAttribute("size").toInt() >= 40)
        }
    }

    /** Each reading opens its app. An area on top of another, or of an app slot, would steal its taps. */
    @Test
    fun everyReadingOpensItsAppAndNoTapAreasOverlap() {
        val taps = elements("Launch").map { it.parentNode as Element }
        val opens = taps.associate {
            it.getAttribute("name") to (it.getElementsByTagName("Launch").item(0) as Element).getAttribute("target")
        }
        for (reading in listOf("date", "forecast", "uv", "heart", "battery", "steps")) {
            assertTrue("$reading opens nothing", !opens["tap_$reading"].isNullOrEmpty())
        }
        val areas = (taps + elements("ComplicationSlot")).map { e ->
            val (x, y, w, h) = listOf("x", "y", "width", "height").map { e.getAttribute(it).toInt() }
            assertTrue("${e.getAttribute("name")} is too small to tap", w >= 44 && h >= 44)
            listOf(x, y, x + w, y + h)
        }
        areas.forEachIndexed { i, a ->
            areas.drop(i + 1).forEach { b ->
                assertTrue("$a overlaps $b", a[2] <= b[0] || b[2] <= a[0] || a[3] <= b[1] || b[3] <= a[1])
            }
        }
    }
}
