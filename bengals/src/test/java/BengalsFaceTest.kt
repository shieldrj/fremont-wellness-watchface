import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BengalsFaceTest : FaceFile() {

    /** Every slot must fill itself from the Game Day app: the debug build first, as that is the one on the watch. */
    @Test
    fun gameDayAppFillsEverySlot() {
        val asked = elements("DefaultProviderPolicy").map { policy ->
            val first = policy.getAttribute("primaryProvider")
            assertEquals(first.replace("gameday.debug/", "gameday/"), policy.getAttribute("secondaryProvider"))
            first
        }
        val app = "com.shieldrj.gameday.debug/com.shieldrj.gameday."
        assertEquals(setOf("FieldService", "AsleepFieldService", "KickoffService").map { app + it }.toSet(), asked.toSet())
        assertEquals(elements("ComplicationSlot").size, asked.size)
    }

    /** The app draws for the whole screen, so the picture must not be moved or resized. */
    @Test
    fun picturesFillTheScreen() {
        val slots = elements("ComplicationSlot").filter { "PHOTO_IMAGE" in it.getAttribute("supportedTypes") }
        assertEquals(2, slots.size)
        slots.forEach { assertEquals(listOf(0, 0, 480, 480), area(it)) }
    }

    /** The time must not wait for the app or the network. */
    @Test
    fun timeIsOutsideEverySlot() {
        val outside = childrenOf(elements("Scene").single()).filter { it.tagName == "PartText" }
        assertEquals(2, outside.count { "MINUTE_Z" in it.getElementsByTagName("Parameter").item(1).attributes.getNamedItem("expression").nodeValue })
    }

    /** This repo is public, and the logos belong to the teams. The app downloads them to the watch. */
    @Test
    fun noLogoIsShipped() {
        assertTrue(files("drawable-nodpi").none { "logo" in it })
    }
}
