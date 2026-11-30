package pl.example.gpxgenerator.network

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter
import com.google.gson.stream.JsonToken
import pl.example.gpxgenerator.model.GeoPoint
import java.io.File
import java.io.FileReader
import java.io.FileWriter
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Disk format only; no Android services, tested with temporary local files. */
internal object OverpassCacheCodec {
    private const val FORMAT_VERSION = 4

    /** v4 writer places these small fields before nodes/ways; never decode a graph for a bbox miss. */
    fun readBounds(file: File): RoadBounds? {
        FileReader(file).use { input ->
            JsonReader(input).use { reader ->
                var version: Int? = null
                var minLat: Double? = null
                var minLon: Double? = null
                var maxLat: Double? = null
                var maxLon: Double? = null
                fun bounds(): RoadBounds? {
                    if (version != FORMAT_VERSION) return null
                    val south = minLat ?: return null
                    val west = minLon ?: return null
                    val north = maxLat ?: return null
                    val east = maxLon ?: return null
                    if (!south.isFinite() || !west.isFinite() || !north.isFinite() || !east.isFinite() ||
                        south >= north || west >= east) return null
                    return RoadBounds(south, west, north, east)
                }
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "version" -> { version = reader.nextInt(); if (version != FORMAT_VERSION) return null }
                        "minLat" -> minLat = reader.nextDouble()
                        "minLon" -> minLon = reader.nextDouble()
                        "maxLat" -> maxLat = reader.nextDouble()
                        "maxLon" -> maxLon = reader.nextDouble()
                        "nodes", "ways" -> return bounds()
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
                return bounds()
            }
        }
    }

    fun readCacheFile(file: File): CachedRoadData? {
        RouteMemoryBudget.check("odczyt cache")
        FileReader(file).use { fileReader ->
            JsonReader(fileReader).use { reader ->
                var minLat = 0.0
                var minLon = 0.0
                var maxLat = 0.0
                var maxLon = 0.0
                var timestamp = file.lastModified()
                var parsedNodes: Map<Long, GeoPoint>? = null
                var parsedWays: List<OsmWay>? = null
                var version: Int? = null

                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "version" -> {
                            version = reader.nextInt()
                            if (version != FORMAT_VERSION) return null
                        }
                        "minLat" -> minLat = reader.nextDouble()
                        "minLon" -> minLon = reader.nextDouble()
                        "maxLat" -> maxLat = reader.nextDouble()
                        "maxLon" -> maxLon = reader.nextDouble()
                        "timestamp" -> timestamp = reader.nextLong()
                        "nodes" -> {
                            val tempNodes = HashMap<Long, GeoPoint>()
                            reader.beginArray()
                            while (reader.hasNext()) {
                                reader.beginObject()
                                var id = 0L
                                var lat = 0.0
                                var lon = 0.0
                                while (reader.hasNext()) {
                                    when (reader.nextName()) {
                                        "id" -> id = reader.nextLong()
                                        "lat" -> lat = reader.nextDouble()
                                        "lon" -> lon = reader.nextDouble()
                                        else -> reader.skipValue()
                                    }
                                }
                                reader.endObject()
                                if (tempNodes.size and 1023 == 0) RouteMemoryBudget.check("węzły cache", 256 * 1024L)
                                tempNodes[id] = GeoPoint(lat, lon)
                            }
                            reader.endArray()
                            parsedNodes = tempNodes
                        }
                        "ways" -> {
                            val waysList = ArrayList<OsmWay>()
                            reader.beginArray()
                            while (reader.hasNext()) {
                                reader.beginObject()
                                var id = 0L
                                var highway = "unclassified"
                                var surface: String? = null
                                var direction: WayDirection? = null
                                var motorcycleAccess: MotorcycleAccess? = null
                                var roundabout: Boolean? = null
                                if (waysList.size and 255 == 0) RouteMemoryBudget.check("drogi cache", 256 * 1024L)
                                val nodeIds = ArrayList<Long>()

                                while (reader.hasNext()) {
                                    when (reader.nextName()) {
                                        "id" -> id = reader.nextLong()
                                        "hw" -> highway = reader.nextString()
                                        "surf" -> {
                                            if (reader.peek() == JsonToken.NULL) {
                                                reader.nextNull()
                                            } else {
                                                surface = reader.nextString()
                                            }
                                        }
                                        "direction" -> {
                                            val value = reader.nextString()
                                            direction = WayDirection.entries.firstOrNull { it.name == value }
                                                ?: return null
                                        }
                                        "roundabout" -> roundabout = reader.nextBoolean()
                                        "motorcycleAccess" -> {
                                            val value = reader.nextString()
                                            motorcycleAccess = MotorcycleAccess.entries.firstOrNull { it.name == value }
                                                ?: return null
                                        }
                                        "nodes" -> {
                                            reader.beginArray()
                                            while (reader.hasNext()) {
                                                if (nodeIds.size and 1023 == 0) RouteMemoryBudget.check("geometria cache", 64 * 1024L)
                                                nodeIds.add(reader.nextLong())
                                            }
                                            reader.endArray()
                                        }
                                        else -> reader.skipValue()
                                    }
                                }
                                reader.endObject()
                                waysList.add(OsmWay(id, nodeIds, highway, surface,
                                    direction ?: return null, motorcycleAccess ?: return null, roundabout ?: return null))
                            }
                            reader.endArray()
                            parsedWays = waysList
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()

                return if (version == FORMAT_VERSION && parsedNodes != null && parsedWays != null) {
                    val nodes = parsedNodes
                    if (parsedWays.any { way -> way.nodeIds.any { it !in nodes } }) return null
                    val resData = OverpassResponseData(parsedNodes, parsedWays, fromCache = true)
                    CachedRoadData(resData, minLat, minLon, maxLat, maxLon, timestamp)
                } else null
            }
        }
    }

    fun writeCacheFile(
        file: File,
        data: OverpassResponseData,
        minLat: Double,
        minLon: Double,
        maxLat: Double,
        maxLon: Double
    ) {
        val temporary = File.createTempFile(".overpass-", ".tmp", file.absoluteFile.parentFile)
        try {
            // Bounded buffer: do not encode and forward each tiny JSON token separately.
            FileWriter(temporary).buffered(64 * 1024).use { fileWriter ->
                JsonWriter(fileWriter).use { writer ->
                    writer.beginObject()
                    writer.name("version").value(FORMAT_VERSION)
                    writer.name("minLat").value(minLat)
                    writer.name("minLon").value(minLon)
                    writer.name("maxLat").value(maxLat)
                    writer.name("maxLon").value(maxLon)
                    writer.name("timestamp").value(System.currentTimeMillis())

                    writer.name("nodes")
                    writer.beginArray()
                    for ((id, pt) in data.nodes) {
                        writer.beginObject()
                        writer.name("id").value(id)
                        writer.name("lat").value(pt.latitude)
                        writer.name("lon").value(pt.longitude)
                        writer.endObject()
                    }
                    writer.endArray()

                    writer.name("ways")
                    writer.beginArray()
                    for (way in data.ways) {
                        writer.beginObject()
                        writer.name("id").value(way.id)
                        writer.name("hw").value(way.highwayType)
                        if (way.surface != null) {
                            writer.name("surf").value(way.surface)
                        } else {
                            writer.name("surf").nullValue()
                        }
                        writer.name("roundabout").value(way.isRoundabout)
                        writer.name("direction").value(way.direction.name)
                        writer.name("motorcycleAccess").value(way.motorcycleAccess.name)
                        writer.name("nodes")
                        writer.beginArray()
                        for (nId in way.nodeIds) {
                            writer.value(nId)
                        }
                        writer.endArray()
                        writer.endObject()
                    }
                    writer.endArray()

                    writer.endObject()
                }
            }
            try {
                Files.move(temporary.toPath(), file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }

}
