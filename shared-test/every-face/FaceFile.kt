import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The watch face file of whichever module is under test. */
abstract class FaceFile {

    protected val xml = File("src/main/res/raw/watchface.xml").readText()
    protected val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/res/raw/watchface.xml"))

    protected fun elements(tag: String): List<Element> =
        doc.getElementsByTagName(tag).let { n -> (0 until n.length).map { n.item(it) as Element } }

    protected fun files(dir: String) =
        File("src/main/res/$dir").listFiles().orEmpty().map { it.nameWithoutExtension }.toSet()

    protected fun childrenOf(e: Element): List<Element> =
        e.childNodes.let { n -> (0 until n.length).mapNotNull { n.item(it) as? Element } }

    /** x, y, right and bottom. */
    protected fun area(e: Element): List<Int> {
        val (x, y, w, h) = listOf("x", "y", "width", "height").map { e.getAttribute(it).toInt() }
        return listOf(x, y, x + w, y + h)
    }
}
