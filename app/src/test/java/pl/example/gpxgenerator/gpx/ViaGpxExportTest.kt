package pl.example.gpxgenerator.gpx

import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.RoutePreferences
import javax.xml.parsers.DocumentBuilderFactory

class ViaGpxExportTest {
    @Test fun `five vias export named waypoints and only one navigable track`() {
        val points = (0..6).map { GeoPoint(50.0,20.0 + it * 0.01) }
        val candidate = RouteCandidate(points.first(),points.last(),points,RoutePreferences(),5.0,points.size,
            viaPoints = points.subList(1,6))
        val xml = GpxExporter.exportToGpxString(candidate, "A & B")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(xml.byteInputStream())
        val ns = "http://www.topografix.com/GPX/1/1"
        val labels = listOf("Start","Via 1","Via 2","Via 3","Via 4","Via 5","Meta")
        for (type in listOf("wpt")) {
            val elements = doc.getElementsByTagNameNS(ns,type)
            assertEquals(7,elements.length)
            for (i in 0 until elements.length) {
                val element = elements.item(i) as Element
                assertEquals(labels[i],element.getElementsByTagNameNS(ns,"name").item(0).textContent)
                assertEquals(points[i].longitude,element.getAttribute("lon").toDouble(),0.0)
            }
        }
        assertEquals(0,doc.getElementsByTagNameNS(ns,"rte").length)
        assertEquals(0,doc.getElementsByTagNameNS(ns,"rtept").length)
        assertEquals(1,doc.getElementsByTagNameNS(ns,"trk").length)
        assertEquals(1,doc.getElementsByTagNameNS(ns,"trkseg").length)
        assertEquals(7,doc.getElementsByTagNameNS(ns,"trkpt").length)
        assertTrue(xml.contains("A &amp; B"))
    }
    @Test fun `bent road geometry is exported without a second direct start end route`() {
        val points = listOf(GeoPoint(50.0,20.0),GeoPoint(50.1,20.0),GeoPoint(50.1,20.1))
        val candidate = RouteCandidate(points.first(),points.last(),points,RoutePreferences(),20.0,points.size)
        val xml = GpxExporter.exportToGpxString(candidate)
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(xml.byteInputStream())
        val ns = "http://www.topografix.com/GPX/1/1"
        assertEquals(0,doc.getElementsByTagNameNS(ns,"rte").length)
        assertEquals(2,doc.getElementsByTagNameNS(ns,"wpt").length)
        val track = doc.getElementsByTagNameNS(ns,"trkpt")
        assertEquals(points.size,track.length)
        for (i in points.indices) {
            val point = track.item(i) as Element
            assertEquals(points[i].latitude,point.getAttribute("lat").toDouble(),0.0)
            assertEquals(points[i].longitude,point.getAttribute("lon").toDouble(),0.0)
        }
    }

}
