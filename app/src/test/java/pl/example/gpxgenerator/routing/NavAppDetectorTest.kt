package pl.example.gpxgenerator.routing

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class NavAppDetectorTest {
    @Test fun beelineUsesTheStandardGpxHandoffAndAllShortcutsAreVisibleToAndroid() {
        val supported = NavAppDetector.SUPPORTED_NAV_APPS
        val beeline = supported.single { it.packageName == "co.beeline" }
        assertEquals("Beeline", beeline.displayName)
        assertFalse(beeline.isOsmAnd)

        val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val queries = manifest.getElementsByTagName("queries").item(0).childNodes
        val visible = (0 until queries.length).mapNotNull { i ->
            val item = queries.item(i)
            if (item.nodeName == "package")
                item.attributes.getNamedItemNS("http://schemas.android.com/apk/res/android", "name").nodeValue
            else null
        }
        for (app in supported) assertTrue("Missing package query for ${app.packageName}", app.packageName in visible)
    }
}
