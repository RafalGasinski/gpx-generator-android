package pl.example.gpxgenerator.offline.packs

import pl.example.gpxgenerator.borders.SchengenBorderPolicy
import pl.example.gpxgenerator.memory.RouteMemoryBudget
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializer
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.PrimitiveNodeIds
import pl.example.gpxgenerator.model.nodeIdAt
import pl.example.gpxgenerator.network.*
import java.io.*
import java.nio.ByteBuffer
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
    val licenseUrl: String, val sources: List<RoadPackSource>, val tiles: List<RoadPackTile>,
    val coverage: List<RoadBounds>? = null) {
    val coveredBounds: List<RoadBounds> get() = coverage ?: listOf(bounds)
}
data class RoadPackInfo(val file: File, val name: String, val sizeBytes: Long, val bounds: RoadBounds, val createdAt: String,
    val coveredBounds: List<RoadBounds> = listOf(bounds))
data class RoadPackReadStats(val files: Int, val tiles: Int, val compressedBytes: Long, val decodedBytes: Long,
    val elapsedMs: Long, val nodes: Int, val ways: Int, val sources: List<RoadPackSource>,
    val manifestMs: Long = 0, val tileReadMs: Long = 0, val mergeMs: Long = 0,
    val skippedDuplicateTiles: Int = 0, val inspectedFiles: Int = files,
    val mergedNodeChecks: Long = 0, val skippedNodeReferences: Long = 0, val reusedWays: Int = 0) {
    fun describe(): String = "Paczki OSM offline: $files paczek, $tiles fragmentów, $nodes węzłów, $ways dróg\n" +
        "Dane lokalne: $compressedBytes B skompresowane / $decodedBytes B odkodowane; HTTP: 0 B\n" +
        "Odczyt i przygotowanie danych: %.2f s\n".format(elapsedMs / 1000.0) +
        "Manifesty: %.3f s; odczyt/dekodowanie/SHA: %.3f s; scalanie: %.3f s\n".format(
            manifestMs / 1000.0, tileReadMs / 1000.0, mergeMs / 1000.0) +
        "Sprawdzone manifesty: $inspectedFiles; pominięte identyczne fragmenty: $skippedDuplicateTiles\n" +
        "Scalanie węzłów: $mergedNodeChecks kontroli, $skippedNodeReferences powtórnych odwołań pominiętych; drogi już obecne: $reusedWays\n" +
        "Metryka wydania: ${sources.size} źródeł OSM (nie lista odczytanych krajów); snapshot: " +
        sources.map { it.osmTimestamp }.distinct().joinToString() +
        "\n© OpenStreetMap contributors · ODbL 1.0 · https://www.openstreetmap.org/copyright"
}
class MissingRoadPackCoverage(message: String, val area: RoadBounds? = null) : IOException(message)

data class RoadPackData(val roads: OverpassResponseData, val stats: RoadPackReadStats)

/** Indexed ZIP of bounded binary tiles. OSM node IDs are retained, including at tile boundaries. */
object RoadPackReader {
    private val manifestGson = GsonBuilder().registerTypeAdapter(RoadBounds::class.java,
        JsonDeserializer<RoadBounds> { json, _, _ -> RoadPackCatalogCodec.parseBounds(json.asJsonObject) }).create()
    private val highways = listOf("secondary", "secondary_link", "tertiary", "tertiary_link",
        "unclassified", "residential", "track", "living_street")
    private const val MAX_TILE_BYTES = 64L * 1024 * 1024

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

    /** Bounds are hints from already inspected installed files. Selected files are validated again by read. */
    fun selectFilesForBounds(packs: List<RoadPackInfo>, bounds: RoadBounds): List<File> {
        validBounds(bounds)
        return packs.filter { pack -> overlaps(bounds, pack.bounds) && pack.coveredBounds.any { overlaps(bounds, it) } }.map { it.file }
    }

    fun read(files: List<File>, bounds: RoadBounds, onProgress: (String) -> Unit = {}): RoadPackData =
        read(files, bounds, null, onProgress)

    fun read(files: List<File>, bounds: RoadBounds, borderPolicy: SchengenBorderPolicy?, onProgress: (String) -> Unit = {},
             preferences: RoutePreferences? = null): RoadPackData = checked {
        RouteMemoryBudget.check("odczyt paczki")
        validBounds(bounds)
        if (files.isEmpty()) throw MissingRoadPackCoverage("Dodaj paczkę dróg .gpxroads obejmującą trasę.")
        val start = System.nanoTime()
        val manifests = files.map { it to inspect(it) }
        val manifestNs = System.nanoTime() - start
        if (!covers(bounds, manifests.flatMap { it.second.coveredBounds }, borderPolicy)) throw MissingRoadPackCoverage(
            "Paczki OSM nie obejmują całego obszaru trasy. Dodaj odpowiednią paczkę lub wybierz Overpass.\n${bounds.describe()}")
        val nodes = HashMap<Long, GeoPoint>()
        val ways = LinkedHashMap<Long, OsmWay>()
        val sources = LinkedHashSet<RoadPackSource>()
        var loadedFiles = 0; var tiles = 0; var compressed = 0L; var decoded = 0L
        var tileReadNs = 0L; var mergeNs = 0L; var skipped = 0
        var nodeChecks = 0L; var skippedRefs = 0L; var reusedWays = 0
        // Same immutable binary tile is copied into adjacent grid packs. Only reuse verified bytes.
        data class TileIdentity(val x: Int, val y: Int, val version: Int, val bytes: Long,
            val nodes: Int, val ways: Int, val sha256: String)
        val verifiedTiles = HashSet<TileIdentity>()
        val surfaceTags = SurfaceTags()
        for ((file, meta) in manifests) {
            if (!overlaps(bounds, meta.bounds) || meta.coveredBounds.none { overlaps(bounds, it) }) continue
            loadedFiles++
            sources.addAll(meta.sources)
            onProgress("Odczyt paczki OSM: ${meta.name}")
            val selectedKeys = tileKeys(intersection(bounds, meta.bounds)).toSet()
            ZipFile(file).use { zip ->
                for (tile in meta.tiles) {
                    if (tile.x to tile.y !in selectedKeys) continue
                    val identity = TileIdentity(tile.x, tile.y, meta.version, tile.bytes, tile.nodes, tile.ways, tile.sha256)
                    if (identity in verifiedTiles) { skipped++; continue }
                    RouteMemoryBudget.check("fragment paczki", tile.nodes * 128L + tile.ways * 128L + tile.bytes)
                    val tileStarted = System.nanoTime()
                    val data = tileStream(zip, tile) { readTile(it, tile, meta.version, bounds, surfaceTags, preferences) }
                    tileReadNs += System.nanoTime() - tileStarted
                    verifiedTiles.add(identity)
                    val mergeStarted = System.nanoTime()
                    for ((wayIndex, way) in data.ways.withIndex()) {
                        if (wayIndex and 255 == 0) RouteMemoryBudget.check("łączenie fragmentów paczki", 256 * 1024L)
                        val old = ways[way.id]
                        requireData(old == null || way.matches(old, data.nodes),
                            "Nakładające się paczki zawierają różne wersje drogi ${way.id}. Usuń starszą paczkę.")
                        for (slot in way.slots) {
                            if (!data.nodes.firstMerge(slot)) { skippedRefs++; continue }
                            nodeChecks++
                            val id = data.nodes.idAt(slot)
                            val previous = nodes[id]
                            requireData(previous == null || data.nodes.matches(slot, previous),
                                "Nakładające się paczki zawierają różne wersje węzła $id. Usuń starszą paczkę.")
                            if (previous == null) {
                                nodes[id] = data.nodes.point(slot)
                            }
                        }
                        if (old == null) ways[way.id] = way.materialize(data.nodes) else reusedWays++
                    }
                    mergeNs += System.nanoTime() - mergeStarted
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
            compressed, decoded, (System.nanoTime() - start) / 1_000_000, nodes.size, ways.size, sources.toList(),
                manifestMs = manifestNs / 1_000_000, tileReadMs = tileReadNs / 1_000_000,
                mergeMs = mergeNs / 1_000_000, skippedDuplicateTiles = skipped, inspectedFiles = manifests.size,
                mergedNodeChecks = nodeChecks, skippedNodeReferences = skippedRefs, reusedWays = reusedWays))
    }

    private fun manifest(zip: ZipFile): RoadPackManifest {
        val entry = zip.getEntry("manifest.json") ?: throw IOException("Brak manifestu paczki OSM")
        requireData(entry.size in 1..(4 * 1024 * 1024), "Zbyt duży lub nieprawidłowy manifest paczki")
        val bytes = zip.getInputStream(entry).use { readLimited(it, entry.size.toInt()) }
        val meta = manifestGson.fromJson(bytes.toString(Charsets.UTF_8), RoadPackManifest::class.java)
        requireData(meta.format == "gpx-generator-road-pack" && meta.version in 1..3 && meta.tileSizeE7 == 2_500_000,
            "Nieobsługiwana wersja paczki OSM")
        validBounds(meta.bounds)
        validateCoverage(meta.version, meta.bounds, meta.coverage)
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

    private data class DecodedTile(val nodes: TileNodeTable, val ways: List<DecodedWay>)

    /** Keep validated tile-local slots so merging does not repeat the tile's ID lookup. */
    private class DecodedWay(val id: Long, val slots: IntArray, val highway: String,
        val surface: String?, val direction: WayDirection, val access: MotorcycleAccess, val roundabout: Boolean) {
        fun matches(old: OsmWay, nodes: TileNodeTable): Boolean {
            if (old.id != id || old.highwayType != highway || old.surface != surface || old.direction != direction ||
                old.motorcycleAccess != access || old.isRoundabout != roundabout || old.nodeIds.size != slots.size) return false
            for (i in slots.indices) if (old.nodeIds.nodeIdAt(i) != nodes.idAt(slots[i])) return false
            return true
        }
        fun materialize(nodes: TileNodeTable): OsmWay = OsmWay(id,
            PackedNodeIds(LongArray(slots.size) { nodes.idAt(slots[it]) }), highway, surface, direction, access, roundabout)
    }

    private class SurfaceTags {
        private val bytes = ByteArray(1024)
        private val decoder = SurfaceTagDecoder()
        fun read(input: TileBinaryReader, length: Int): String {
            input.readFully(bytes, length)
            return decoder.decode(bytes, length)
        }
    }

    private fun readTile(stream: DataInputStream, tile: RoadPackTile, version: Int, bounds: RoadBounds,
                         surfaceTags: SurfaceTags, preferences: RoutePreferences?): DecodedTile {
        val input = TileBinaryReader(stream)
        val magic = ByteArray(8).also { input.readFully(it) }
        requireData(magic.contentEquals((if (version >= 2) "GPXRD002" else "GPXRD001").toByteArray(Charsets.US_ASCII)), "Nieprawidłowy nagłówek fragmentu OSM")
        val nodeCount = input.readInt(); val wayCount = input.readInt()
        requireData(nodeCount == tile.nodes && wayCount == tile.ways, "Nieprawidłowe liczniki fragmentu OSM")
        val nodes = TileNodeTable(nodeCount)
        repeat(nodeCount) { index ->
            if (index and 1023 == 0) RouteMemoryBudget.check("węzły paczki", 256 * 1024L)
            val id = input.readLong(); val lat = input.readInt(); val lon = input.readInt()
            requireData(id > 0 && lat in -900_000_000..900_000_000 && lon in -1_800_000_000..1_800_000_000,
                "Nieprawidłowy węzeł fragmentu OSM")
            requireData(nodes.put(id, lat, lon), "Powtórzony węzeł fragmentu OSM")
        }
        val ids = HashSet<Long>(wayCount * 4 / 3 + 1)
        val ways = ArrayList<DecodedWay>()
        repeat(wayCount) { index ->
            if (index and 255 == 0) RouteMemoryBudget.check("drogi paczki", 256 * 1024L)
            val id = input.readLong()
            val highway = highways.getOrNull(input.readUnsignedByte()) ?: throw IOException("Nieznana kategoria drogi OSM")
            val direction = WayDirection.entries.getOrNull(input.readUnsignedByte()) ?: throw IOException("Nieznany kierunek drogi OSM")
            val access = MotorcycleAccess.entries.getOrNull(input.readUnsignedByte()) ?: throw IOException("Nieznany dostęp do drogi OSM")
            val roundabout = if (version >= 2) input.readUnsignedByte().also {
                requireData(it in 0..1, "Nieznane oznaczenie ronda OSM")
            } == 1 else false
            val length = input.readUnsignedShort()
            val surface = if (length == 65535) null else {
                requireData(length <= 1024, "Zbyt długa nawierzchnia drogi OSM")
                surfaceTags.read(input, length)
            }
            val count = input.readInt()
            requireData(id > 0 && ids.add(id) && count in 2..100_000, "Nieprawidłowa geometria drogi OSM")
            RouteMemoryBudget.check("geometria drogi w paczce", count * 8L + 64)
            val eligible = preferences == null || OsmRoadGraph.roadCost(highway, surface, access, preferences) != null
            val slots = if (eligible) IntArray(count) else null
            var minLat = Int.MAX_VALUE; var maxLat = Int.MIN_VALUE
            var minLon = Int.MAX_VALUE; var maxLon = Int.MIN_VALUE
            repeat(count) { index ->
                val node = input.readLong()
                val slot = nodes.slotOf(node)
                requireData(slot >= 0, "Droga OSM odwołuje się do brakującego węzła")
                if (slots != null) slots[index] = slot
                minLat = minOf(minLat, nodes.latitudeE7(slot)); maxLat = maxOf(maxLat, nodes.latitudeE7(slot))
                minLon = minOf(minLon, nodes.longitudeE7(slot)); maxLon = maxOf(maxLon, nodes.longitudeE7(slot))
            }
            // Same whole-way bbox test as before, folded into reference validation.
            if (slots != null && minLat / 1e7 <= bounds.maxLat && maxLat / 1e7 >= bounds.minLat &&
                minLon / 1e7 <= bounds.maxLon && maxLon / 1e7 >= bounds.minLon) {
                ways.add(DecodedWay(id, slots, highway, surface, direction, access, roundabout))
            }
        }
        requireData(input.atEnd(), "Nadmiarowe dane fragmentu OSM")
        return DecodedTile(nodes, ways)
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

    internal fun validateCoverage(version: Int, envelope: RoadBounds, coverage: List<RoadBounds>?) {
        if (version < 3) {
            requireData(coverage == null, "Starszy format paczki nie obsługuje częściowego pokrycia")
            return
        }
        requireData(coverage != null && coverage.size in 1..1024, "Brak prawidłowego pokrycia paczki")
        for (area in requireNotNull(coverage)) {
            validBounds(area)
            requireData(envelope.contains(area), "Pokrycie wychodzi poza obszar paczki")
        }
    }

    private fun validBounds(b: RoadBounds) = requireData(b.minLat.isFinite() && b.minLon.isFinite() &&
        b.maxLat.isFinite() && b.maxLon.isFinite() && b.minLat >= -90 && b.maxLat <= 90 &&
        b.minLon >= -180 && b.maxLon <= 180 && b.minLat < b.maxLat && b.minLon < b.maxLon, "Nieprawidłowy obszar paczki OSM")
    private fun intersects(a: RoadBounds, b: RoadBounds) = a.minLat <= b.maxLat && a.maxLat >= b.minLat &&
        a.minLon <= b.maxLon && a.maxLon >= b.minLon
    internal fun overlaps(a: RoadBounds, b: RoadBounds) = a.minLat < b.maxLat && a.maxLat > b.minLat &&
        a.minLon < b.maxLon && a.maxLon > b.minLon
    internal fun intersection(a: RoadBounds, b: RoadBounds) = RoadBounds(maxOf(a.minLat, b.minLat),
        maxOf(a.minLon, b.minLon), minOf(a.maxLat, b.maxLat), minOf(a.maxLon, b.maxLon))

    /** Check the union of rectangles, not just their combined outer bbox (which can hide gaps). */
    internal fun covers(query: RoadBounds, regions: List<RoadBounds>, borderPolicy: SchengenBorderPolicy? = null): Boolean {
        val parts = regions.filter { overlaps(query, it) }
        val cuts = (listOf(query.minLon, query.maxLon) + parts.flatMap {
            listOf(it.minLon.coerceIn(query.minLon, query.maxLon), it.maxLon.coerceIn(query.minLon, query.maxLon))
        }).distinct().sorted()
        return cuts.zipWithNext().all { (west, east) ->
            fun requiredGap(south: Double, north: Double) = south < north &&
                (borderPolicy == null || borderPolicy.requiresRoadData(RoadBounds(south, west, north, east)))
            val intervals = parts.filter { it.minLon <= west && it.maxLon >= east }.sortedBy { it.minLat }
            var north = query.minLat
            for (part in intervals) {
                if (requiredGap(north, maxOf(query.minLat, part.minLat))) return@all false
                north = maxOf(north, part.maxLat)
            }
            !requiredGap(north, query.maxLat)
        }
    }

    private fun digestFormat(value: String) = value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
    private fun ByteArray.toHex(): String {
        val digits = "0123456789abcdef"
        val result = CharArray(size * 2)
        for (i in indices) {
            val byte = this[i].toInt() and 255
            result[i * 2] = digits[byte ushr 4]
            result[i * 2 + 1] = digits[byte and 15]
        }
        return String(result)
    }
    private fun requireData(condition: Boolean, message: String) { if (!condition) throw IOException(message) }
    private inline fun <T> checked(action: () -> T): T = try { action() }
        catch (e: IOException) { throw e }
        catch (e: java.util.concurrent.CancellationException) { throw e }
        catch (e: Exception) { throw IOException("Nieprawidłowa paczka OSM: ${e.message}", e) }
}

/** Own the primitive array; expose the same immutable List contract expected by the graph builder. */
private class PackedNodeIds(private val values: LongArray) : AbstractList<Long>(), RandomAccess, PrimitiveNodeIds {
    override val size: Int get() = values.size
    override fun get(index: Int): Long = values[index]
    override fun nodeIdAt(index: Int): Long = values[index]
}

/** Fixed 64 KiB decode window; never allocates a whole (up to 64 MiB) tile buffer. */
private class TileBinaryReader(private val source: InputStream) {
    private val bytes = ByteArray(64 * 1024)
    private val buffer = ByteBuffer.wrap(bytes) // Big endian, as specified by GPXRD001/2.
    private var position = 0
    private var limit = 0

    private fun ensure(count: Int) {
        if (limit - position >= count) return
        val remaining = limit - position
        if (remaining > 0) System.arraycopy(bytes, position, bytes, 0, remaining)
        position = 0
        limit = remaining
        while (limit < count) {
            val read = source.read(bytes, limit, bytes.size - limit)
            if (read < 0) throw EOFException("Urwany fragment OSM")
            if (read == 0) throw IOException("Nie udało się odczytać fragmentu OSM")
            limit += read
        }
    }
    fun readLong(): Long { ensure(8); return buffer.getLong(position).also { position += 8 } }
    fun readInt(): Int { ensure(4); return buffer.getInt(position).also { position += 4 } }
    fun readUnsignedByte(): Int { ensure(1); return (bytes[position++].toInt() and 255) }
    fun readUnsignedShort(): Int { ensure(2); return (buffer.getShort(position).toInt() and 65535).also { position += 2 } }
    fun readFully(target: ByteArray, length: Int = target.size) {
        require(length in 0..target.size)
        var copied = 0
        while (copied < length) {
            ensure(1)
            val count = minOf(length - copied, limit - position)
            System.arraycopy(bytes, position, target, copied, count)
            position += count
            copied += count
        }
    }
    fun atEnd(): Boolean = position == limit && source.read() == -1
}
