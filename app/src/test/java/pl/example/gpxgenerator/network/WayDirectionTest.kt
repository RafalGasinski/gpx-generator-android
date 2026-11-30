package pl.example.gpxgenerator.network

import org.junit.Assert.assertEquals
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

class WayDirectionTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun `negative oneway permits only the reverse of OSM node order`() {
        val graph = graph(parse("\"oneway\":\"-1\""))
        assertNull(AStarRouter.findPath(graph, 1, 3))
        assertEquals(listOf(graph.nodes[3], graph.nodes[2], graph.nodes[1]),
            requireNotNull(AStarRouter.findPath(graph, 3, 1)).pathPoints)
    }

    @Test
    fun `roundabout without oneway follows OSM node order`() {
        val data = parse("\"junction\":\"roundabout\"", loop = true)
        assertEquals(true, data.ways.single().isRoundabout)
        val graph = graph(data)
        assertEquals(listOf(graph.nodes[1], graph.nodes[2], graph.nodes[3]),
            requireNotNull(AStarRouter.findPath(graph, 1, 3)).pathPoints)
        assertEquals(listOf(graph.nodes[3], graph.nodes[4], graph.nodes[1]),
            requireNotNull(AStarRouter.findPath(graph, 3, 1)).pathPoints)
    }

    @Test
    fun `explicit no overrides implicit roundabout direction regardless of tag order`() {
        for (no in listOf("no", "0", "false")) for (tags in listOf(
            "\"oneway\":\"$no\",\"junction\":\"roundabout\"",
            "\"junction\":\"roundabout\",\"oneway\":\"$no\""
        )) {
            val graph = graph(parse(tags))
            assertEquals(3, requireNotNull(AStarRouter.findPath(graph, 1, 3)).pathPoints.size)
            assertEquals(3, requireNotNull(AStarRouter.findPath(graph, 3, 1)).pathPoints.size)
        }
    }

    @Test
    fun `explicit negative oneway overrides roundabout direction`() {
        val graph = graph(parse("\"junction\":\"roundabout\",\"oneway\":\"-1\"", loop = true))
        assertEquals(listOf(graph.nodes[1], graph.nodes[4], graph.nodes[3]),
            requireNotNull(AStarRouter.findPath(graph, 1, 3)).pathPoints)
    }

    @Test
    fun `positive oneway aliases preserve forward direction`() {
        for (yes in listOf("yes", "1", "true")) {
            val graph = graph(parse("\"oneway\":\"$yes\""))
            assertEquals(3, requireNotNull(AStarRouter.findPath(graph, 1, 3)).pathPoints.size)
            assertNull(AStarRouter.findPath(graph, 3, 1))
        }
    }

    @Test
    fun `ordinary road and circular junction remain bidirectional without oneway`() {
        for (tags in listOf("", "\"junction\":\"circular\"")) {
            val graph = graph(parse(tags))
            assertEquals(3, requireNotNull(AStarRouter.findPath(graph, 1, 3)).pathPoints.size)
            assertEquals(3, requireNotNull(AStarRouter.findPath(graph, 3, 1)).pathPoints.size)
        }
    }

    @Test
    fun `snapped points on negative oneway cannot travel in OSM order`() {
        val graph = graph(parse("\"oneway\":\"-1\""))
        val west = GeoPoint(50.0, 20.002)
        val east = GeoPoint(50.0, 20.008)
        assertThrows(IOException::class.java) { RoadRoutePlanner.findPath(graph, west, east) }
        val result = RoadRoutePlanner.findPath(graph, east, west)
        assertEquals(east.longitude, result.path.pathPoints.first().longitude, 1e-9)
        assertEquals(west.longitude, result.path.pathPoints.last().longitude, 1e-9)
    }

    @Test
    fun `cache round trip preserves negative oneway and implicit roundabout`() {
        for ((tags, loop) in listOf("\"oneway\":\"-1\"" to false,
            "\"junction\":\"roundabout\"" to true)) {
            val original = parse(tags, loop)
            val file = temporaryFolder.newFile()
            OverpassCacheCodec.writeCacheFile(file, original, 49.0, 19.0, 51.0, 21.0)
            val restored = requireNotNull(OverpassCacheCodec.readCacheFile(file))
            assertEquals(original.ways, restored.data.ways)
            val before = graph(original)
            val after = graph(restored.data)
            assertEquals(before.adjacency, after.adjacency)
            if (loop) assertEquals(listOf(after.nodes[1], after.nodes[2], after.nodes[3]),
                requireNotNull(AStarRouter.findPath(after, 1, 3)).pathPoints)
            else assertNull(AStarRouter.findPath(after, 1, 3))
        }
    }

    @Test
    fun `time-dependent and unknown directions do not become bidirectional roads`() {
        for (value in listOf("reversible", "alternating", "unknown")) {
            val graph = graph(parse("\"oneway\":\"$value\""))
            assertNull(AStarRouter.findPath(graph, 1, 3))
            assertNull(AStarRouter.findPath(graph, 3, 1))
        }
    }

    @Test
    fun `cache preserves all three directions and explicitly bidirectional roundabout`() {
        for (tags in listOf("", "\"oneway\":\"yes\"", "\"oneway\":\"-1\"",
            "\"junction\":\"roundabout\",\"oneway\":\"no\"")) {
            val data = parse(tags)
            val file = temporaryFolder.newFile()
            OverpassCacheCodec.writeCacheFile(file, data, 49.0, 19.0, 51.0, 21.0)
            val cached = requireNotNull(OverpassCacheCodec.readCacheFile(file))
            assertEquals(data.nodes, cached.data.nodes)
            assertEquals(data.ways, cached.data.ways)
            assertEquals(true, cached.data.fromCache)
            assertEquals(49.0, cached.minLat, 0.0)
            assertEquals(21.0, cached.maxLon, 0.0)
        }
    }

    @Test
    fun `legacy boolean cache is rejected instead of restoring incorrect directions`() {
        val file = temporaryFolder.newFile()
        file.writeText("""
            {"minLat":49,"minLon":19,"maxLat":51,"maxLon":21,
             "nodes":[{"id":1,"lat":50,"lon":20},{"id":2,"lat":50,"lon":20.01}],
             "ways":[{"id":10,"hw":"tertiary","surf":null,"ow":false,"nodes":[1,2]}]}
        """.trimIndent())
        assertNull(OverpassCacheCodec.readCacheFile(file))
    }

    @Test
    fun `cache with future version or missing or invalid direction is rejected`() {
        val file = temporaryFolder.newFile()
        OverpassCacheCodec.writeCacheFile(file, parse(""), 49.0, 19.0, 51.0, 21.0)
        val valid = file.readText()
        for (invalid in listOf(
            valid.replace(Regex("\"version\":\\d+"), "\"version\":999"),
            valid.replace(Regex("\"version\":\\d+,"), ""),
            valid.replace("\"direction\":\"BOTH\",", ""),
            valid.replace("\"direction\":\"BOTH\"", "\"direction\":\"INVALID\"")
        )) {
            file.writeText(invalid)
            assertNull(OverpassCacheCodec.readCacheFile(file))
        }
    }

    @Test
    fun `negative oneway terminal node is reachable from an interior projection`() {
        val graph = graph(parse("\"oneway\":\"-1\""))
        val result = RoadRoutePlanner.findPath(graph, GeoPoint(50.0, 20.008), GeoPoint(50.0, 20.0))
        assertEquals(20.0, result.path.pathPoints.last().longitude, 1e-9)
        assertEquals(2, result.path.pathPoints.size)
    }

    private fun graph(data: OverpassResponseData) = OsmRoadGraph.build(data, RoutePreferences())

    private fun parse(tags: String, loop: Boolean = false): OverpassResponseData {
        val extraTags = if (tags.isEmpty()) "" else ",$tags"
        val nodeIds = if (loop) "1,2,3,4,1" else "1,2,3"
        return OverpassParser.parse("""
            {"elements":[
              {"type":"way","id":10,"nodes":[$nodeIds],
               "tags":{"highway":"tertiary","surface":"asphalt"$extraTags}},
              {"type":"node","id":1,"lat":50.0,"lon":20.0},
              {"type":"node","id":2,"lat":50.0,"lon":20.01},
              {"type":"node","id":3,"lat":50.001,"lon":20.01},
              {"type":"node","id":4,"lat":50.01,"lon":20.0}
            ]}
        """.trimIndent().reader())
    }
}
