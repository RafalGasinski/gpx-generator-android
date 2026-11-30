package pl.example.gpxgenerator.offline.packs

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import com.google.gson.Gson
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.network.*
import java.io.*
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.RandomAccess
import java.util.zip.ZipFile
import kotlin.math.floor

data class RoadPackSource(val url: String, val osmTimestamp: String, val sha256: String)
data class RoadPackTile(val x: Int, val y: Int, val path: String, val bytes: Long,
    val nodes: Int, val ways: Int, val sha256: String)
data class RoadPackManifest(val format: String, val version: Int, val name: String, val bounds: RoadBounds,
    val tileSizeE7: Int, val createdAt: String, val license: String, val attribution: String,
    val licenseUrl: String, val sources: List<RoadPackSource>, val tiles: List<RoadPackTile>)
data class RoadPackInfo(val file: File, val name: String, val sizeBytes: Long, val bounds: RoadBounds, val createdAt: String)
data class RoadPackReadStats(val files: Int, val tiles: Int, val compressedBytes: Long, val decodedBytes: Long,
    val elapsedMs: Long, val nodes: Int, val ways: Int, val sources: List<RoadPackSource>) {
    fun describe(): String = "Paczki OSM offline: $files paczek, $tiles fragmentów, $nodes węzłów, $ways dróg\n" +
        "Dane lokalne: $compressedBytes B skompresowane / $decodedBytes B odkodowane; HTTP: 0 B\n" +
        "Odczyt i przygotowanie danych: %.2f s\n".format(elapsedMs / 1000.0) +
        sources.joinToString("\n") { "Dane OSM: ${it.osmTimestamp}; ${it.url}" } +
        "\n© OpenStreetMap contributors · ODbL 1.0 · https://www.openstreetmap.org/copyright"
}
data class RoadPackData(val roads: OverpassResponseData, val stats: RoadPackReadStats)

/** Indexed ZIP of bounded binary tiles. OSM node IDs are retained, including at tile boundaries. */
object RoadPackReader {
    private val highways = listOf("secondary", "secondary_link", "tertiary", "tertiary_link",
        "unclassified", "residential", "track", "living_street")
    private const val MAX_TILE_BYTES = 64L * 1024 * 1024
    private const val MAX_NODES = 750_000
    private const val MAX_WAYS = 100_000

    fun inspect(file: File, verifyContent: Boolean = false, checkpoint: () -> Unit = {}): RoadPackManifest = checked {
        ZipFile(file).use { zip ->
            val manifest = manifest(zip)
            if (verifyContent) for (tile in manifest.tiles) {
                checkpoint()
                tileStream(zip, tile) { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (input.read(buffer) >= 0) checkpoint()
                }
            }
            manifest
        }
    }

    fun read(files: List<File>, bounds: RoadBounds, onProgress: (String) -> Unit = {}): RoadPackData = checked {
        RouteMemoryBudget.check("odczyt paczki")
        validBounds(bounds)
        requireData(files.isNotEmpty(), "Dodaj paczkę dróg .gpxroads obejmującą trasę.")
        val start = System.nanoTime()
        val manifests = files.map { it to inspect(it) }
        requireData(covers(bounds, manifests.map { it.second.bounds }),
            "Paczki OSM nie obejmują całego obszaru trasy. Dodaj odpowiednią paczkę lub wybierz Overpass.\n${bounds.describe()}")
        val nodes = HashMap<Long, GeoPoint>()
        val ways = LinkedHashMap<Long, OsmWay>()
        val sources = LinkedHashSet<RoadPackSource>()
        var loadedFiles = 0; var tiles = 0; var compressed = 0L; var decoded = 0L
        for ((file, meta) in manifests) {
            if (!overlaps(bounds, meta.bounds)) continue
            loadedFiles++
            sources.addAll(meta.sources)
            onProgress("Odczyt paczki OSM: ${meta.name}")
            val selectedKeys = tileKeys(intersection(bounds, meta.bounds)).toSet()
            ZipFile(file).use { zip ->
                for (tile in meta.tiles) {
                    if (tile.x to tile.y !in selectedKeys) continue
                    RouteMemoryBudget.check("fragment paczki", tile.nodes * 128L + tile.ways * 128L + tile.bytes)
                    val data = tileStream(zip, tile) { readTile(it, tile, meta.version) }
                    for ((wayIndex, way) in data.ways.withIndex()) {
                        if (wayIndex and 255 == 0) RouteMemoryBudget.check("łączenie fragmentów paczki", 256 * 1024L)
                        if (!wayIntersects(way, data.nodes, bounds)) continue
                        val old = ways[way.id]
                        requireData(old == null || old == way,
                            "Nakładające się paczki zawierają różne wersje drogi ${way.id}. Usuń starszą paczkę.")
                        requireData(old != null || ways.size < MAX_WAYS, "Zbyt dużo dróg w obszarze. Wybierz krótszą trasę.")
                        for (id in way.nodeIds) {
                            val point = data.nodes.getValue(id)
                            val previous = nodes[id]
                            requireData(previous == null || previous == point,
                                "Nakładające się paczki zawierają różne wersje węzła $id. Usuń starszą paczkę.")
                            if (previous == null) {
                                requireData(nodes.size < MAX_NODES, "Zbyt dużo węzłów w obszarze. Wybierz krótszą trasę.")
                                nodes[id] = point
                            }
                        }
                        if (old == null) ways[way.id] = way
                    }
                    tiles++
                    compressed += zip.getEntry(tile.path).compressedSize
                    decoded += tile.bytes
                    onProgress("Paczki OSM: $tiles fragmentów, ${ways.size} dróg, ${nodes.size} węzłów")
                }
            }
        }
        requireData(ways.isNotEmpty(), "Brak dróg bocznych w tym obszarze paczki OSM.")
        RoadPackData(OverpassResponseData(nodes, ways.values.toList(),
            hasRoundaboutMetadata = manifests.filter { overlaps(bounds, it.second.bounds) }.all { it.second.version >= 2 }), RoadPackReadStats(loadedFiles, tiles,
            compressed, decoded, (System.nanoTime() - start) / 1_000_000, nodes.size, ways.size, sources.toList()))
    }

    private fun manifest(zip: ZipFile): RoadPackManifest {
        val entry = zip.getEntry("manifest.json") ?: throw IOException("Brak manifestu paczki OSM")
        requireData(entry.size in 1..(4 * 1024 * 1024), "Zbyt duży lub nieprawidłowy manifest paczki")
        val bytes = zip.getInputStream(entry).use { readLimited(it, entry.size.toInt()) }
        val meta = Gson().fromJson(bytes.toString(Charsets.UTF_8), RoadPackManifest::class.java)
        requireData(meta.format == "gpx-generator-road-pack" && meta.version in 1..2 && meta.tileSizeE7 == 2_500_000,
            "Nieobsługiwana wersja paczki OSM")
        validBounds(meta.bounds)
        requireData(meta.name.isNotBlank() && meta.name.length <= 200 && meta.createdAt.isNotBlank() &&
            meta.license == "ODbL-1.0" && meta.attribution == "© OpenStreetMap contributors" &&
            meta.licenseUrl == "https://www.openstreetmap.org/copyright", "Brak wymaganej metryki lub licencji OSM")
        requireData(meta.sources.size in 1..32 && meta.sources.all { it.url.startsWith("https://") &&
            it.osmTimestamp.isNotBlank() && digestFormat(it.sha256) }, "Brak źródła danych paczki OSM")
        val expected = tileKeys(meta.bounds).toSet()
        requireData(meta.tiles.size in 1..5000 && meta.tiles.map { it.x to it.y }.toSet() == expected &&
            meta.tiles.size == expected.size, "Niekompletny lub powtórzony indeks fragmentów paczki OSM")
        val names = HashSet<String>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            requireData(names.size <= 5001 && names.add(entries.nextElement().name), "Powtórzone wpisy ZIP paczki OSM")
        }
        requireData(names == meta.tiles.map { it.path }.toSet() + "manifest.json", "Nieprawidłowa zawartość paczki OSM")
        for (tile in meta.tiles) {
            requireData(tile.path == "tiles/${tile.x}_${tile.y}.bin" && tile.bytes in 16..MAX_TILE_BYTES &&
                tile.nodes in 0..250_000 && tile.ways in 0..50_000 && digestFormat(tile.sha256), "Nieprawidłowy fragment paczki OSM")
            requireData(zip.getEntry(tile.path)?.size == tile.bytes, "Brak lub urwany fragment ${tile.path}")
        }
        return meta
    }

    private fun readTile(input: DataInputStream, tile: RoadPackTile, version: Int): OverpassResponseData {
        val magic = ByteArray(8).also { input.readFully(it) }
        requireData(magic.contentEquals((if (version == 2) "GPXRD002" else "GPXRD001").toByteArray(Charsets.US_ASCII)), "Nieprawidłowy nagłówek fragmentu OSM")
        val nodeCount = input.readInt(); val wayCount = input.readInt()
        requireData(nodeCount == tile.nodes && wayCount == tile.ways, "Nieprawidłowe liczniki fragmentu OSM")
        val nodes = HashMap<Long, GeoPoint>()
        repeat(nodeCount) { index ->
            if (index and 1023 == 0) RouteMemoryBudget.check("węzły paczki", 256 * 1024L)
            val id = input.readLong(); val lat = input.readInt(); val lon = input.readInt()
            requireData(id > 0 && lat in -900_000_000..900_000_000 && lon in -1_800_000_000..1_800_000_000,
                "Nieprawidłowy węzeł fragmentu OSM")
            requireData(nodes.put(id, GeoPoint(lat / 1e7, lon / 1e7)) == null, "Powtórzony węzeł fragmentu OSM")
        }
        val ids = HashSet<Long>()
        val ways = ArrayList<OsmWay>()
        repeat(wayCount) { index ->
            if (index and 255 == 0) RouteMemoryBudget.check("drogi paczki", 256 * 1024L)
            val id = input.readLong()
            val highway = highways.getOrNull(input.readUnsignedByte()) ?: throw IOException("Nieznana kategoria drogi OSM")
            val direction = WayDirection.entries.getOrNull(input.readUnsignedByte()) ?: throw IOException("Nieznany kierunek drogi OSM")
            val access = MotorcycleAccess.entries.getOrNull(input.readUnsignedByte()) ?: throw IOException("Nieznany dostęp do drogi OSM")
            val roundabout = if (version == 2) input.readUnsignedByte().also {
                requireData(it in 0..1, "Nieznane oznaczenie ronda OSM")
            } == 1 else false
            val length = input.readUnsignedShort()
            val surface = if (length == 65535) null else {
                requireData(length <= 1024, "Zbyt długa nawierzchnia drogi OSM")
                val text = ByteArray(length).also { input.readFully(it) }
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(text)).toString()
            }
            val count = input.readInt()
            requireData(id > 0 && ids.add(id) && count in 2..100_000, "Nieprawidłowa geometria drogi OSM")
            RouteMemoryBudget.check("geometria drogi w paczce", count * 8L + 64)
            val refs = LongArray(count)
            repeat(count) { index ->
                val node = input.readLong()
                requireData(nodes.containsKey(node), "Droga OSM odwołuje się do brakującego węzła")
                refs[index] = node
            }
            ways.add(OsmWay(id, PackedNodeIds(refs), highway, surface, direction, access, roundabout))
        }
        requireData(input.read() == -1, "Nadmiarowe dane fragmentu OSM")
        return OverpassResponseData(nodes, ways)
    }

    private fun <T> tileStream(zip: ZipFile, tile: RoadPackTile, decode: (DataInputStream) -> T): T {
        val digest = MessageDigest.getInstance("SHA-256")
        val entry = zip.getEntry(tile.path) ?: throw IOException("Brak fragmentu ${tile.path}")
        zip.getInputStream(entry).use { raw ->
            val bounded = object : FilterInputStream(raw) {
                var bytes = 0L
                fun counted(count: Int): Int {
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Przerwano odczyt paczki OSM")
                    if (count > 0) bytes += count
                    requireData(bytes <= tile.bytes, "Fragment OSM przekracza zadeklarowaną długość")
                    return count
                }
                override fun read(): Int = raw.read().also { counted(if (it < 0) 0 else 1) }
                override fun read(b: ByteArray, off: Int, len: Int): Int = counted(raw.read(b, off, len))
            }
            val input = DataInputStream(DigestInputStream(bounded, digest).buffered(64 * 1024))
            val result = decode(input)
            requireData(bounded.bytes == tile.bytes && digest.digest().toHex() == tile.sha256, "Błąd sumy kontrolnej fragmentu OSM")
            return result
        }
    }

    private fun readLimited(input: InputStream, size: Int): ByteArray {
        val output = ByteArrayOutputStream(size)
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            requireData(output.size() + n <= size, "Manifest przekracza zadeklarowaną długość")
            output.write(buffer, 0, n)
        }
        return output.toByteArray()
    }

    internal fun tileKeys(b: RoadBounds): List<Pair<Int, Int>> {
        validBounds(b)
        fun x(lon: Double) = floor((lon + 180) * 4).toInt().coerceIn(0, 1439)
        fun y(lat: Double) = floor((lat + 90) * 4).toInt().coerceIn(0, 719)
        val count = (x(b.maxLon) - x(b.minLon) + 1L) * (y(b.maxLat) - y(b.minLat) + 1L)
        requireData(count <= 5000, "Paczka lub obszar trasy obejmuje zbyt wiele fragmentów")
        return (y(b.minLat)..y(b.maxLat)).flatMap { row -> (x(b.minLon)..x(b.maxLon)).map { it to row } }
    }

    private fun validBounds(b: RoadBounds) = requireData(b.minLat.isFinite() && b.minLon.isFinite() &&
        b.maxLat.isFinite() && b.maxLon.isFinite() && b.minLat >= -90 && b.maxLat <= 90 &&
        b.minLon >= -180 && b.maxLon <= 180 && b.minLat < b.maxLat && b.minLon < b.maxLon, "Nieprawidłowy obszar paczki OSM")
    private fun intersects(a: RoadBounds, b: RoadBounds) = a.minLat <= b.maxLat && a.maxLat >= b.minLat &&
        a.minLon <= b.maxLon && a.maxLon >= b.minLon
    private fun wayIntersects(way: OsmWay, nodes: Map<Long, GeoPoint>, bounds: RoadBounds): Boolean {
        var minLat = Double.POSITIVE_INFINITY
        var minLon = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var maxLon = Double.NEGATIVE_INFINITY
        for (id in way.nodeIds) {
            val point = nodes.getValue(id)
            minLat = minOf(minLat, point.latitude)
            minLon = minOf(minLon, point.longitude)
            maxLat = maxOf(maxLat, point.latitude)
            maxLon = maxOf(maxLon, point.longitude)
        }
        return minLat <= bounds.maxLat && maxLat >= bounds.minLat && minLon <= bounds.maxLon && maxLon >= bounds.minLon
    }
    private fun overlaps(a: RoadBounds, b: RoadBounds) = a.minLat < b.maxLat && a.maxLat > b.minLat &&
        a.minLon < b.maxLon && a.maxLon > b.minLon
    private fun intersection(a: RoadBounds, b: RoadBounds) = RoadBounds(maxOf(a.minLat, b.minLat),
        maxOf(a.minLon, b.minLon), minOf(a.maxLat, b.maxLat), minOf(a.maxLon, b.maxLon))

    /** Check the union of rectangles, not just their combined outer bbox (which can hide gaps). */
    internal fun covers(query: RoadBounds, regions: List<RoadBounds>): Boolean {
        val parts = regions.filter { overlaps(query, it) }
        val cuts = (listOf(query.minLon, query.maxLon) + parts.flatMap {
            listOf(it.minLon.coerceIn(query.minLon, query.maxLon), it.maxLon.coerceIn(query.minLon, query.maxLon))
        }).distinct().sorted()
        return cuts.zipWithNext().all { (west, east) ->
            val middle = (west + east) / 2
            val intervals = parts.filter { it.minLon <= middle && it.maxLon >= middle }.sortedBy { it.minLat }
            var north = query.minLat
            for (part in intervals) {
                if (part.minLat > north) break
                north = maxOf(north, part.maxLat)
            }
            north >= query.maxLat
        }
    }

    private fun digestFormat(value: String) = value.matches(Regex("[0-9a-f]{64}"))
    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun requireData(condition: Boolean, message: String) { if (!condition) throw IOException(message) }
    private inline fun <T> checked(action: () -> T): T = try { action() }
        catch (e: IOException) { throw e }
        catch (e: java.util.concurrent.CancellationException) { throw e }
        catch (e: Exception) { throw IOException("Nieprawidłowa paczka OSM: ${e.message}", e) }
}

/** Own the primitive array; expose the same immutable List contract expected by the graph builder. */
private class PackedNodeIds(private val values: LongArray) : AbstractList<Long>(), RandomAccess {
    override val size: Int get() = values.size
    override fun get(index: Int): Long = values[index]
}
