package pl.example.gpxgenerator.gpx

import com.google.gson.Gson
import org.xml.sax.Attributes
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.generator.SavedGpxOrigin
import pl.example.gpxgenerator.generator.ViaRoutePlanner
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.roadbook.Roadbook
import pl.example.gpxgenerator.roadbook.RoadbookManeuver
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.xml.parsers.SAXParserFactory

internal data class SavedRoute(
    val id: String,
    val name: String,
    val distanceKm: Double,
    val savedAt: Long,
    val sizeBytes: Long,
    val preview: DoubleArray,
    val hasRoadbook: Boolean = false,
    val preferences: RoutePreferences? = null,
    val loopTargetKm: Double? = null,
    val loopBearing: Double? = null,
    val staged: Boolean = false,
    val automaticStages: Boolean = false
)

internal data class SavedTrack(val points: List<GeoPoint>, val via: List<GeoPoint>)

/** Private app-generated GPX files. The list reads only the bounded sidecar for each track. */
internal class SavedRouteStore(private val root: File) {
    private val gson = Gson()

    fun save(candidate: RouteCandidate, name: String, now: Long = System.currentTimeMillis(),
             loopBearing: Double? = null, staged: Boolean = candidate.stages.isNotEmpty()): SavedRoute {
        val title = name.trim()
        require(title.length in 1..MAX_NAME && title.none { it.isISOControl() })
        val points = candidate.roadPoints
        require(points.isNotEmpty())
        val id = UUID.randomUUID().toString()
        val pending = File(root, ".$id")
        if (!pending.mkdirs()) throw IOException("Nie udało się utworzyć katalogu tras.")
        try {
            val file = File(pending, GPX)
            file.bufferedWriter().use { GpxExporter.writeTrack(it, candidate, title, now) }
            val count = minOf(points.size, PREVIEW_POINTS)
            val preview = DoubleArray(count * 2)
            for (i in 0 until count) {
                val point = points[(i.toLong() * points.lastIndex / maxOf(1, count - 1)).toInt()]
                preview[2 * i] = point.latitude
                preview[2 * i + 1] = point.longitude
            }
            val book = candidate.roadbook?.takeUnless { candidate.roadbookSuppressed }
            if (book != null) {
                File(pending, ROADBOOK).bufferedWriter().use { gson.toJson(book, it) }
            }
            val route = SavedRoute(id, title, candidate.estimatedDistanceKm, now, file.length(), preview,
                book != null, candidate.preferences, candidate.loopTargetKm,
                loopBearing?.takeIf { candidate.loopTargetKm != null }, staged, candidate.automaticStages)
            File(pending, SUMMARY).writeText(gson.toJson(route))
            // Publish all files together. Repeated names never overwrite a previous ride.
            if (!pending.renameTo(directory(id))) throw IOException("Nie udało się zapisać trasy.")
            return route
        } finally {
            if (pending.exists()) pending.deleteRecursively()
        }
    }

    fun list(): List<SavedRoute> {
        if (!root.exists()) return emptyList()
        val dirs = root.listFiles() ?: throw IOException("Nie można odczytać zapisanych tras.")
        return dirs.mapNotNull { dir ->
            if (!dir.isDirectory || !ID.matches(dir.name)) return@mapNotNull null
            try {
                val summary = File(dir, SUMMARY)
                if (summary.length() !in 1..16_384L) return@mapNotNull null
                val route = gson.fromJson(summary.readText(), SavedRoute::class.java)
                require(route.id == dir.name && route.name.isNotBlank() && route.name.length <= MAX_NAME)
                require(route.distanceKm.isFinite() && route.distanceKm >= 0)
                require(route.preview.size in 2..PREVIEW_POINTS * 2 && route.preview.size % 2 == 0)
                require(route.preview.all { it.isFinite() })
                require(route.sizeBytes > 0 && File(dir, GPX).length() == route.sizeBytes)
                route
            } catch (_: IOException) {
                null
            } catch (_: RuntimeException) {
                // A damaged record must not prevent access to other saved GPX files.
                null
            }
        }.sortedByDescending { it.savedAt }
    }

    fun file(id: String): File = File(directory(id), GPX)

    /** Read one full track on demand. Only files produced by our exporter are accepted here. */
    fun read(id: String): SavedTrack {
        val points = ArrayList<GeoPoint>()
        val stops = ArrayList<GeoPoint>()
        val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
        file(id).inputStream().buffered().use { input ->
            parser.parse(input, object : DefaultHandler() {
                override fun resolveEntity(publicId: String?, systemId: String?) =
                    throw SAXException("Nieobsługiwane odwołanie w GPX.")

                override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
                    if (localName != "wpt" && localName != "trkpt") return
                    val point = GeoPoint(attributes.getValue("lat").toDouble(), attributes.getValue("lon").toDouble())
                    require(point.latitude in -90.0..90.0 && point.longitude in -180.0..180.0)
                    if (localName == "trkpt") points.add(point) else stops.add(point)
                }
            })
        }
        require(points.isNotEmpty() && stops.size in 2..(ViaRoutePlanner.MAX_VIA_POINTS + 2))
        require(stops.first() == points.first() && stops.last() == points.last())
        return SavedTrack(points, stops.subList(1, stops.lastIndex))
    }

    /** Reuse the expanded preview. Load instructions only on explicit request, without a graph. */
    fun restore(route: SavedRoute, track: SavedTrack): RouteCandidate {
        val points = track.points
        val book = if (route.hasRoadbook) {
            val file = File(directory(route.id), ROADBOOK)
            val restored = file.bufferedReader().use { gson.fromJson(it, Roadbook::class.java) }
            require(restored.totalDistanceKm == route.distanceKm)
            require(restored.instructions.first().maneuver == RoadbookManeuver.START)
            require(restored.instructions.last().maneuver == RoadbookManeuver.FINISH)
            requireNotNull(restored.warnings)
            restored.instructions.forEachIndexed { index, note ->
                require(note.number == index + 1 && note.pathIndex in points.indices)
                require(note.point == points[note.pathIndex])
                requireNotNull(note.maneuver)
                requireNotNull(note.arms)
                requireNotNull(note.viaNumbers)
            }
            restored
        } else null
        return RouteCandidate(points.first(), points.last(), points, route.preferences ?: RoutePreferences(),
            route.distanceKm, points.size, viaPoints = track.via, loopTargetKm = route.loopTargetKm,
            roadbook = book, automaticStages = route.automaticStages, savedGpx = SavedGpxOrigin(route.id, route.name, route.savedAt))
    }

    fun delete(id: String) {
        val dir = directory(id)
        if (!dir.deleteRecursively()) throw IOException("Nie udało się usunąć trasy.")
    }

    private fun directory(id: String): File {
        require(ID.matches(id))
        return File(root, id)
    }

    companion object {
        const val MAX_NAME = 80
        private const val PREVIEW_POINTS = 128
        private const val GPX = "trasa.gpx"
        private const val SUMMARY = "summary.json"
        private const val ROADBOOK = "roadbook-v1.json"
        private val ID = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
    }
}
