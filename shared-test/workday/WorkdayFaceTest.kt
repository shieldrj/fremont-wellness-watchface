import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** The two faces built around the school day: :foothills and :nextstop. */
class WorkdayFaceTest : FaceFile() {

    private val slots = elements("ComplicationSlot")

    /** The bell schedule lives in the school app only. Every slot must fill itself from there. */
    @Test
    fun schoolAppFillsEverySlot() {
        assertTrue(slots.size >= 2)
        val app = "com.shieldrj.schoolperiod.complication."
        elements("DefaultProviderPolicy").forEach { policy ->
            val first = policy.getAttribute("primaryProvider")
            assertTrue(first, Regex(""".*/${Regex.escape(app)}(SchoolDayService|SchoolSkyService)""").matches(first))
            // The debug build is the one on the watch; the release build is the fallback.
            assertEquals(first.replace("schoolperiod.debug/", "schoolperiod/"), policy.getAttribute("secondaryProvider"))
        }
        assertEquals(slots.size, elements("DefaultProviderPolicy").size)
    }

    /** The school app draws its pictures for exactly these places. See SchoolDayArt.kt over there. */
    @Test
    fun picturesFromTheSchoolAppGetTheSpaceTheyWereDrawnFor() {
        val places = mapOf("SchoolDayService" to listOf(30, 222, 450, 290), "SchoolSkyService" to listOf(30, 44, 450, 234))
        val pictures = slots.filter { it.getAttribute("supportedTypes").startsWith("PHOTO_IMAGE") }
        assertEquals(1, pictures.size)
        val policy = pictures.single().getElementsByTagName("DefaultProviderPolicy").item(0) as Element
        assertEquals(places[policy.getAttribute("primaryProvider").substringAfterLast('.')], area(pictures.single()))
    }

    /** The watch reports weather as a number from 1 to 15. One left out would show no picture. */
    @Test
    fun everyKindOfWeatherHasAPicture() {
        val handled = Regex("""\[WEATHER\.CONDITION] == (\d+)""").findAll(xml).map { it.groupValues[1].toInt() }.toSet()
        assertEquals((1..15).toSet(), handled)
    }

    /** Robert asked for seconds, for no Period 0 or 7, and for no student count or appointments. */
    @Test
    fun showsSecondsWeatherUvAndSteps() {
        val shown = elements("Parameter").map { it.getAttribute("expression") }
        for (reading in listOf(
            "[SECOND_TENS_DIGIT]", "[SECOND_UNITS_DIGIT]", "[WEATHER.TEMPERATURE]",
            "[WEATHER.DAY_TEMPERATURE_HIGH]", "[WEATHER.UV_INDEX]"
        )) assertEquals(reading, 1, shown.count { it == reading })
        assertEquals(1, shown.count { "[STEP_COUNT]" in it })
    }

    /** Each reading opens its app. One area on top of another would steal its taps. */
    @Test
    fun everyReadingOpensItsAppAndNoTapAreasOverlap() {
        val taps = elements("Launch").map { it.parentNode as Element }
        val opens = taps.associate {
            it.getAttribute("name") to (it.getElementsByTagName("Launch").item(0) as Element).getAttribute("target")
        }
        for (reading in listOf("date", "weather", "steps", "heart", "battery")) {
            assertTrue("$reading opens nothing", !opens["tap_$reading"].isNullOrEmpty())
        }
        (taps + slots).map { area(it) }.forEach { a ->
            assertTrue("$a is too small to tap", a[2] - a[0] >= 44 && a[3] - a[1] >= 44)
        }
        // The school slots may cover each other: a tap on any of them opens the school app. The arcs
        // slot fills the sky, and the date sits on top of it, so the date must come later in the file.
        val order = childrenOf(elements("Scene").single())
        taps.forEachIndexed { i, tap ->
            val a = area(tap)
            taps.drop(i + 1).forEach { assertTrue("${opens.keys} overlap", apart(a, area(it))) }
            slots.filterNot { apart(a, area(it)) }.forEach {
                assertEquals("tap_date", tap.getAttribute("name"))
                assertEquals("slot_arcs", it.getAttribute("displayName"))
                assertTrue(order.indexOf(tap) > order.indexOf(it))
            }
        }
    }

    private fun apart(a: List<Int>, b: List<Int>) = a[2] <= b[0] || b[2] <= a[0] || a[3] <= b[1] || b[3] <= a[1]
}
