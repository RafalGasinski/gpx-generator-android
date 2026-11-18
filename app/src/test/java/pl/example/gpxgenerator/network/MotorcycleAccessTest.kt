package pl.example.gpxgenerator.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.example.gpxgenerator.generator.AStarRouter
import pl.example.gpxgenerator.generator.RoadRoutePlanner
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.model.RoutePreferences
import java.io.IOException

class MotorcycleAccessTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val keys = listOf("access", "vehicle", "motor_vehicle", "motorcycle")

    @Test
    fun `each access level can prohibit a motorcycle route`() {
        for (key in keys) for (value in listOf("no", "private", "permit")) {
            val graph = graph(parse(mapOf(key to value)))
            assertNull("$key=$value", AStarRouter.findPath(graph, 1, 3))
            assertNull("$key=$value", AStarRouter.findPath(graph, 3, 1))
        }
    }

    @Test
    fun `special-purpose access is not assumed for a recreational through route`() {
        for (key in keys) for (value in listOf("destination", "customers", "delivery", "agricultural", "forestry")) {
            assertNull("$key=$value", AStarRouter.findPath(graph(parse(mapOf(key to value))), 1, 3))
        }
    }

    @Test
    fun `missing access and explicit general permissions remain available`() {
        assertNotNull(AStarRouter.findPath(graph(parse()), 1, 3))
        for (key in keys) for (value in listOf("yes", "permissive", "designated", "official", "discouraged")) {
            assertNotNull("$key=$value", AStarRouter.findPath(graph(parse(mapOf(key to value))), 1, 3))
        }
    }

    @Test
    fun `more specific permission overrides broader prohibition regardless of tag order`() {
        for (general in keys.indices) for (specific in general + 1 until keys.size) {
            for (tags in listOf(
                linkedMapOf(keys[general] to "no", keys[specific] to "yes"),
                linkedMapOf(keys[specific] to "yes", keys[general] to "no")
            )) assertNotNull("$tags", AStarRouter.findPath(graph(parse(tags)), 1, 3))
        }
    }

    @Test
    fun `more specific prohibition overrides broader permission regardless of tag order`() {
        for (general in keys.indices) for (specific in general + 1 until keys.size) {
            for (tags in listOf(
                linkedMapOf(keys[general] to "yes", keys[specific] to "no"),
                linkedMapOf(keys[specific] to "no", keys[general] to "yes")
            )) assertNull("$tags", AStarRouter.findPath(graph(parse(tags)), 1, 3))
        }
    }

    @Test
    fun `motorcycle tag has precedence over the entire access hierarchy`() {
        assertNotNull(AStarRouter.findPath(graph(parse(mapOf(
            "access" to "no", "vehicle" to "private", "motor_vehicle" to "no", "motorcycle" to "yes"
        ))), 1, 3))
        assertNull(AStarRouter.findPath(graph(parse(mapOf(
            "access" to "yes", "vehicle" to "yes", "motor_vehicle" to "yes", "motorcycle" to "no"
        ))), 1, 3))
    }

    @Test
    fun `unrecognised explicit access is not interpreted as permission`() {
        for (value in listOf("unknown", "", "yes;private")) {
            assertNull(AStarRouter.findPath(graph(parse(mapOf("motorcycle" to value))), 1, 3))
        }
    }

    @Test
    fun `motorcar and bicycle permissions do not override motorcycle access`() {
        assertNull(AStarRouter.findPath(graph(parse(mapOf("motor_vehicle" to "no", "motorcar" to "yes"))), 1, 3))
        assertNotNull(AStarRouter.findPath(graph(parse(mapOf("motorcar" to "no", "bicycle" to "no"))), 1, 3))
    }

    @Test
    fun `gravel option does not enable prohibited roads`() {
        for (allowGravel in listOf(false, true)) {
            val graph = OsmRoadGraph.build(parse(mapOf("motorcycle" to "no")), RoutePreferences(allowGravel = allowGravel))
            assertNull(AStarRouter.findPath(graph, 1, 3))
        }
    }

    @Test
    fun `prohibited shortcut forces a public road detour`() {
        val data = parse(mapOf("motorcycle" to "no"))
        val graph = graph(data.copy(
            nodes = data.nodes + (4L to GeoPoint(50.001, 20.01)),
            ways = data.ways + OsmWay(20, listOf(1, 4, 3), "tertiary", "asphalt", WayDirection.BOTH)
        ))
        assertEquals(listOf(graph.nodes[1], graph.nodes[4], graph.nodes[3]),
            requireNotNull(AStarRouter.findPath(graph, 1, 3)).pathPoints)
    }

    @Test
    fun `prohibited road is not a snapping candidate`() {
        assertThrows(IOException::class.java) {
            RoadRoutePlanner.findPath(graph(parse(mapOf("access" to "private"))),
                GeoPoint(50.0, 20.002), GeoPoint(50.0, 20.008))
        }
    }

    @Test
    fun `cache preserves effective access including a motorcycle-specific exception`() {
        for (tags in listOf(emptyMap(), mapOf("motorcycle" to "no"),
            mapOf("access" to "private", "motorcycle" to "yes"))) {
            val original = parse(tags)
            val file = temporaryFolder.newFile()
            OverpassCacheCodec.writeCacheFile(file, original, 49.0, 19.0, 51.0, 21.0)
            val restored = requireNotNull(OverpassCacheCodec.readCacheFile(file))
            assertEquals(original.ways, restored.data.ways)
            assertEquals(graph(original).adjacency, graph(restored.data).adjacency)
            if (tags["motorcycle"] == "no") assertNull(AStarRouter.findPath(graph(restored.data), 1, 3))
        }
    }

    @Test
    fun `version two cache without access data is rejected`() {
        val file = temporaryFolder.newFile()
        file.writeText("""
            {"version":2,"minLat":49,"minLon":19,"maxLat":51,"maxLon":21,
             "nodes":[{"id":1,"lat":50,"lon":20},{"id":3,"lat":50,"lon":20.02}],
             "ways":[{"id":10,"hw":"tertiary","surf":"asphalt","direction":"BOTH","nodes":[1,3]}]}
        """.trimIndent())
        assertNull(OverpassCacheCodec.readCacheFile(file))
    }

    @Test
    fun `current cache cannot default missing or invalid access to allowed`() {
        val file = temporaryFolder.newFile()
        OverpassCacheCodec.writeCacheFile(file, parse(mapOf("motorcycle" to "no")), 49.0, 19.0, 51.0, 21.0)
        val valid = file.readText()
        for (invalid in listOf(
            valid.replace("\"motorcycleAccess\":\"RESTRICTED\",", ""),
            valid.replace("\"motorcycleAccess\":\"RESTRICTED\"", "\"motorcycleAccess\":\"INVALID\"")
        )) {
            file.writeText(invalid)
            assertNull(OverpassCacheCodec.readCacheFile(file))
        }
    }

    @Test
    fun `motorcycle permission does not override road class and surface exclusions`() {
        val data = parse(mapOf("motorcycle" to "yes"))
        val way = data.ways.single()
        for (road in listOf("motorway", "motorway_link", "trunk", "trunk_link", "footway", "cycleway")) {
            assertNull(AStarRouter.findPath(graph(data.copy(ways = listOf(way.copy(highwayType = road)))), 1, 3))
        }
        assertNull(AStarRouter.findPath(graph(data.copy(ways = listOf(way.copy(surface = "gravel")))), 1, 3))
    }

    @Test
    fun `specific permission preserves reverse oneway after cache round trip`() {
        val original = parse(mapOf("access" to "no", "motorcycle" to "yes", "oneway" to "-1"))
        val file = temporaryFolder.newFile()
        OverpassCacheCodec.writeCacheFile(file, original, 49.0, 19.0, 51.0, 21.0)
        val restored = requireNotNull(OverpassCacheCodec.readCacheFile(file))
        val graph = graph(restored.data)
        assertNull(AStarRouter.findPath(graph, 1, 3))
        assertEquals(listOf(graph.nodes[3], graph.nodes[2], graph.nodes[1]),
            requireNotNull(AStarRouter.findPath(graph, 3, 1)).pathPoints)
    }

    private fun graph(data: OverpassResponseData) = OsmRoadGraph.build(data, RoutePreferences())

    private fun parse(tags: Map<String, String> = emptyMap()): OverpassResponseData {
        val extra = tags.entries.joinToString("") { ",\"${it.key}\":\"${it.value}\"" }
        return OverpassParser.parse("""
            {"elements":[
              {"type":"way","id":10,"nodes":[1,2,3],
               "tags":{"highway":"tertiary","surface":"asphalt"$extra}},
              {"type":"node","id":1,"lat":50.0,"lon":20.0},
              {"type":"node","id":2,"lat":50.0,"lon":20.01},
              {"type":"node","id":3,"lat":50.0,"lon":20.02},
              {"type":"node","id":4,"lat":50.001,"lon":20.01}
            ]}
        """.trimIndent().reader())
    }
}
