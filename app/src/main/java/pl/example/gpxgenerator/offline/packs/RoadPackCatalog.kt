package pl.example.gpxgenerator.offline.packs

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import pl.example.gpxgenerator.network.RoadBounds
import java.io.IOException

data class RemoteRoadPack(val id: String, val name: String, val path: String, val sizeBytes: Long,
    val sha256: String, val bounds: RoadBounds, val formatVersion: Int,
    val coverage: List<RoadBounds>? = null) {
    val coveredBounds get() = coverage ?: listOf(bounds)
    val fileName get() = "download-$id.gpxroads"
}
data class RoadRegion(val id: String, val name: String, val packIds: List<String>)
data class RoadPackCatalog(val schemaVersion: Int, val release: String,
    val packs: List<RemoteRoadPack>, val regions: List<RoadRegion>)

object RoadPackCatalogCodec {
    const val MAX_BYTES = 1024 * 1024
    const val MAX_PACK_BYTES = 2L * 1024 * 1024 * 1024
    private val idPattern = Regex("[a-z0-9][a-z0-9-]{0,79}")
    internal fun parseBounds(box: JsonObject): RoadBounds {
        fun coordinate(name: String) = box.get(name).also { require(it.isJsonPrimitive && it.asJsonPrimitive.isNumber) }.asDouble
        val b = RoadBounds(coordinate("minLat"), coordinate("minLon"), coordinate("maxLat"), coordinate("maxLon"))
        require(b.minLat >= -90 && b.maxLat <= 90 && b.minLat < b.maxLat)
        require(b.minLon >= -180 && b.maxLon <= 180 && b.minLon < b.maxLon)
        return b
    }
    fun parse(json: String): RoadPackCatalog = try {
        require(json.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        val root = JsonParser.parseString(json).asJsonObject
        fun JsonObject.string(key: String) = get(key).also { require(it.isJsonPrimitive && it.asJsonPrimitive.isString) }.asString
        fun JsonObject.number(key: String): Long {
            val value = get(key)
            require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber)
            return value.asBigDecimal.longValueExact()
        }
        fun name(value: String) = value.also { require(it.isNotBlank() && it.length <= 200) }
        fun id(value: String) = value.also { require(idPattern.matches(it)) }
        require(root.number("schemaVersion") == 1L)
        val release = id(root.string("release"))
        val packs = root.getAsJsonArray("packs").also { require(it.size() in 1..1000) }.map { element ->
            val obj = element.asJsonObject
            val key = id(obj.string("id"))
            val path = obj.string("path").also {
                require(it == "releases/$release/$key.gpxroads")
            }
            val bytes = obj.number("sizeBytes").also { require(it in 1..MAX_PACK_BYTES) }
            val hash = obj.string("sha256").also { require(Regex("[0-9a-f]{64}").matches(it)) }
            val version = obj.number("formatVersion").also { require(it in 2L..3L) }.toInt()
            val bounds = parseBounds(obj.getAsJsonObject("bounds"))
            val coverage = obj.get("coverage")?.asJsonArray?.also { require(it.size() in 1..1024) }
                ?.map { parseBounds(it.asJsonObject) }
            RoadPackReader.validateCoverage(version, bounds, coverage)
            RemoteRoadPack(key,name(obj.string("name")),path,bytes,hash,bounds,version,coverage)
        }
        require(packs.map { it.id }.toSet().size == packs.size)
        val known = packs.map { it.id }.toSet()
        val regions = root.getAsJsonArray("regions").also { require(it.size() in 1..1000) }.map {
            val obj = it.asJsonObject
            val ids = obj.getAsJsonArray("packIds").map { ref -> id(ref.asString) }
            require(ids.isNotEmpty() && ids.size == ids.toSet().size && ids.all { ref -> ref in known })
            RoadRegion(id(obj.string("id")),name(obj.string("name")),ids)
        }
        require(regions.map { it.id }.toSet().size == regions.size)
        RoadPackCatalog(1,release,packs,regions)
    } catch (e: Exception) {
        throw IOException("Nieprawidłowy katalog regionów: ${e.message}",e)
    }
}
