package pl.example.gpxgenerator.routing

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.routing.NavAppDetector.GpxActivity
import pl.example.gpxgenerator.routing.NavAppDetector.GpxTarget
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class NavAppDetectorTest {
    private val royal = GpxActivity("com.eu.royalenfield.reprime", "Import", exported = true, permission = null)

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

    @Test fun royalEnfieldShortcutIsGatedOnAGpxReceiverWhileOthersKeepTheInstalledCheck() {
        val supported = NavAppDetector.SUPPORTED_NAV_APPS
        val gated = supported.filter { it.requiresGpxReceiver }

        assertEquals(
            setOf("com.royalenfield.reprime", "com.eu.royalenfield.reprime"),
            gated.map { it.packageName }.toSet()
        )
        assertFalse(supported.any { it.packageName == "com.royalenfield.riderapp" })
        assertEquals("Royal Enfield", supported.first { it.packageName == "com.royalenfield.reprime" }.displayName)
        assertEquals("Royal Enfield (UE)", supported.first { it.packageName == "com.eu.royalenfield.reprime" }.displayName)
    }

    @Test fun noGpxReceiverHidesShortcut() {
        assertNull(NavAppDetector.selectGpxTarget(royal.packageName, { false }) { emptyList() })
    }

    @Test fun sendOnlyReceiverIsSelectedDirectly() {
        val target = NavAppDetector.selectGpxTarget(royal.packageName, { false }) { action ->
            if (action == Intent.ACTION_SEND) listOf(royal) else emptyList()
        }
        assertEquals(GpxTarget(Intent.ACTION_SEND, royal.className), target)
    }

    @Test fun privateForeignAndPermissionProtectedReceiversDoNotEnableShortcut() {
        val target = NavAppDetector.selectGpxTarget(royal.packageName, { false }) {
            listOf(
                royal.copy(exported = false),
                royal.copy(packageName = "another.app"),
                royal.copy(permission = "private.import")
            )
        }
        assertNull(target)
    }

    @Test fun inaccessibleViewFallsBackToPublicSend() {
        val target = NavAppDetector.selectGpxTarget(royal.packageName, { false }) { action ->
            if (action == Intent.ACTION_VIEW) listOf(royal.copy(permission = "private.import"))
            else listOf(royal.copy(className = "Share"))
        }
        assertEquals(GpxTarget(Intent.ACTION_SEND, "Share"), target)
    }

    @Test fun firstPermittedViewWinsWithoutQueryingSend() {
        val target = NavAppDetector.selectGpxTarget(royal.packageName, { it == "allowed.import" }) { action ->
            assertEquals(Intent.ACTION_VIEW, action)
            listOf(
                royal.copy(className = "Restricted", permission = "private.import"),
                royal.copy(permission = "allowed.import")
            )
        }
        assertEquals(GpxTarget(Intent.ACTION_VIEW, royal.className), target)
    }
}
