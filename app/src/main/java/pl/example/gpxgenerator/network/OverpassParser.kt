package pl.example.gpxgenerator.network

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import com.google.gson.stream.JsonReader
import com.google.gson.Strictness
import com.google.gson.stream.JsonToken
import pl.example.gpxgenerator.model.GeoPoint
import java.io.Reader

/** Streaming parser shared by Android and isolated JVM tests. */
internal object OverpassParser {
    fun parse(charReader: Reader): OverpassResponseData {
        RouteMemoryBudget.check("parsowanie HTTP", 1024 * 1024L)
        var elementCount = 0
        val tempNodes = HashMap<Long, GeoPoint>(20000)
        val ways = ArrayList<OsmWay>(3000)
        val referencedNodeIds = HashSet<Long>(20000)
        var hasElements = false
        var remark: String? = null

        JsonReader(charReader).use { reader ->
            reader.strictness = Strictness.LENIENT
            reader.beginObject()
            while (reader.hasNext()) {
                val topName = reader.nextName()
                if (topName == "elements") {
                    hasElements = true
                    reader.beginArray()
                    while (reader.hasNext()) {
                        if (elementCount++ and 1023 == 0) RouteMemoryBudget.check("parsowanie HTTP", 256 * 1024L)
                        reader.beginObject()
                        var type = ""
                        var id = 0L
                        var lat = 0.0
                        var lon = 0.0
                        var highway: String? = null
                        var surface: String? = null
                        var oneway: String? = null
                        var junction: String? = null
                        var access: String? = null
                        var vehicle: String? = null
                        var motorVehicle: String? = null
                        var motorcycle: String? = null
                        var nodeIds: ArrayList<Long>? = null

                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "type" -> type = reader.nextString()
                                "id" -> id = reader.nextLong()
                                "lat" -> lat = reader.nextDouble()
                                "lon" -> lon = reader.nextDouble()
                                "nodes" -> {
                                    nodeIds = ArrayList()
                                    reader.beginArray()
                                    while (reader.hasNext()) {
                                        if (nodeIds.size and 1023 == 0) RouteMemoryBudget.check("geometria HTTP", 64 * 1024L)
                                        val nId = reader.nextLong()
                                        nodeIds.add(nId)
                                        referencedNodeIds.add(nId)
                                    }
                                    reader.endArray()
                                }
                                "tags" -> {
                                    reader.beginObject()
                                    while (reader.hasNext()) {
                                        when (reader.nextName()) {
                                            "highway" -> highway = reader.nextString()
                                            "surface" -> surface = reader.nextString()
                                            "oneway" -> oneway = reader.nextString()
                                            "junction" -> junction = reader.nextString()
                                            "access" -> access = reader.nextString()
                                            "vehicle" -> vehicle = reader.nextString()
                                            "motor_vehicle" -> motorVehicle = reader.nextString()
                                            "motorcycle" -> motorcycle = reader.nextString()
                                            else -> reader.skipValue()
                                        }
                                    }
                                    reader.endObject()
                                }
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()

                        if (type == "node") {
                            tempNodes[id] = GeoPoint(lat, lon)
                        } else if (type == "way" && highway != null && nodeIds != null) {
                            val direction = WayDirection.fromTags(oneway, junction)
                            if (direction != null) {
                                val motorcycleAccess = MotorcycleAccess.fromTags(access, vehicle, motorVehicle, motorcycle)
                                ways.add(OsmWay(id, nodeIds, highway, surface, direction, motorcycleAccess, junction == "roundabout"))
                            }
                        }
                    }
                    reader.endArray()
                } else if (topName == "remark") {
                    remark = reader.nextString()
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw OverpassDataException(OverpassFailure.INVALID_RESPONSE, "Dodatkowe dane po odpowiedzi JSON")
            }
        }

        remark?.takeIf { it.isNotBlank() }?.let {
            throw OverpassDataException(OverpassFailure.SERVER_REMARK, it.take(240))
        }
        if (!hasElements) throw OverpassDataException(OverpassFailure.INVALID_RESPONSE, "Brak tablicy elements w odpowiedzi Overpass")
        for (way in ways) {
            if (way.nodeIds.any { it !in tempNodes }) {
                throw OverpassDataException(OverpassFailure.INCOMPLETE_DATA, "Niekompletne węzły drogi ${way.id}")
            }
        }

        // Keep exactly the same referenced nodes without allocating a second full-size map.
        tempNodes.keys.retainAll(referencedNodeIds)
        return OverpassResponseData(tempNodes, ways, fromCache = false)
    }

}
