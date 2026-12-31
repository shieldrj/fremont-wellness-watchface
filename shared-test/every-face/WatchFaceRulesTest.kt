import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File

/** Mistakes that build cleanly and then draw nothing on the watch. Runs in every face but the oldest. */
class WatchFaceRulesTest : FaceFile() {

    @Test
    fun canvasMatchesTheWatchScreen() {
        assertEquals("480", doc.documentElement.getAttribute("width"))
        assertEquals("480", doc.documentElement.getAttribute("height"))
    }

    @Test
    fun everyPictureAndFontNamedIsShippedAndUsed() {
        val drawn = Regex("""@drawable/(\w+)""").findAll(xml).map { it.groupValues[1] }.toSet()
        // Only a face that takes the shared weather pictures into its build has to draw them.
        val shared = if ("shared-res" in File("build.gradle.kts").readText()) files("../../../../shared-res/drawable-nodpi") else emptySet()
        assertEquals(drawn + "preview", files("drawable-nodpi") + shared)
        assertEquals(elements("Font").map { it.getAttribute("family") }.toSet(), files("font"))
    }

    /** The real watch cuts the last letter of tightened text. The emulator does not show it. */
    @Test
    fun noTextIsTightened() {
        elements("Font").forEach { assertTrue(!it.getAttribute("letterSpacing").startsWith("-")) }
    }

    @Test
    fun slotNamesAreStringResources() {
        val declared = Regex("""<string name="(\w+)"""")
            .findAll(File("src/main/res/values/strings.xml").readText()).map { it.groupValues[1] }.toSet()
        elements("ComplicationSlot").forEach { assertTrue(it.getAttribute("displayName") in declared) }
    }

    /**
     * Everything at the top level must say what it does when the wrist is down, to save the screen.
     * An app slot may say it on each thing it draws instead, so it can swap one look for another.
     */
    @Test
    fun everyLayerSaysWhatItDoesWhenTheWristIsDown() {
        fun saysSo(e: Element) = childrenOf(e).any { it.tagName == "Variant" }
        childrenOf(elements("Scene").single()).forEach { layer ->
            val drawnInSlot = childrenOf(layer).filter { it.tagName == "Complication" }.flatMap { childrenOf(it) }
            assertTrue(
                "${layer.tagName} ${layer.getAttribute("name")} has no AMBIENT variant",
                saysSo(layer) || (drawnInSlot.isNotEmpty() && drawnInSlot.all { saysSo(it) })
            )
        }
    }

    @Test
    fun shipsNoCodeAndCanBeCustomized() {
        assertTrue(File("src/main/AndroidManifest.xml").readText().contains("android:hasCode=\"false\""))
        assertTrue(File("build.gradle.kts").readLines().none { it.trim().startsWith("implementation(") })
        assertTrue(Regex("""<Editable\s+value="true"""").containsMatchIn(File("src/main/res/xml/watch_face_info.xml").readText()))
    }
}
