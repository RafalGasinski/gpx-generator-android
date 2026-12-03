package pl.example.gpxgenerator.offline.packs

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import pl.example.gpxgenerator.network.RoadBounds
import java.io.IOException

data class RemoteRoadPack(val id: String, val name: String, val path: String, val sizeBytes: Long,
    val sha256: String, val bounds: RoadBounds, val formatVersion: Int) {
    val fileName get() = "download-$id.gpxroads"
}
data class RoadRegion(val id: String, val name: String, val packIds: List<String>)
data class RoadPackCatalog(val schemaVersion: Int, val release: String,
    val packs: List<RemoteRoadPack>, val regions: List<RoadRegion>)

object RoadPackCatalogCodec {
    const val MAX_BYTES = 1024 * 1024
    const val MAX_PACK_BYTES = 2L * 1024 * 1024 * 1024
    private val idPattern = Regex("[a-z0-9][a-z0-9-]{0,79}")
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
            require(obj.number("formatVersion") == 2L)
            val box = obj.getAsJsonObject("bounds")
            val bounds = RoadBounds(box.get("minLat").asDouble,box.get("minLon").asDouble,
                box.get("maxLat").asDouble,box.get("maxLon").asDouble)
            require(bounds.minLat.isFinite() && bounds.maxLat.isFinite() && bounds.minLon.isFinite() && bounds.maxLon.isFinite())
            require(bounds.minLat >= -90 && bounds.maxLat <= 90 && bounds.minLat < bounds.maxLat)
            require(bounds.minLon >= -180 && bounds.maxLon <= 180 && bounds.minLon < bounds.maxLon)
            RemoteRoadPack(key,name(obj.string("name")),path,bytes,hash,bounds,2)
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
