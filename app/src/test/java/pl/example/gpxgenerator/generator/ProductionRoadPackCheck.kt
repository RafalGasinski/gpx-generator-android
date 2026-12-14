package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.borders.CountryBoundaryReader
import pl.example.gpxgenerator.borders.SchengenBorderPolicy
import pl.example.gpxgenerator.roadbook.RoadbookGenerator
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.offline.packs.*
import java.io.File

/** Opt-in verification of built production artifacts, no network or emulator. */
class ProductionRoadPackCheck {
    @Test fun alternativesOnReloadedGraphRespectPolishBordersAndKeepRoadbooks() {
        val root = File(requireNotNull(System.getProperty("road.production.root")))
        val catalog = RoadPackCatalogCodec.parse(File(root, "catalog/regions.json").readText())
        val dataset = File(requireNotNull(System.getProperty("road.production.poland"))).reader().use(CountryBoundaryReader::read)
        val prefs = RoutePreferences(allowGravel = false)
        fun verify(start: GeoPoint, end: GeoPoint, plan: LoopRoutePlanner.Plan? = null) {
            val policy = SchengenBorderPolicy.create(start, false) { dataset.countries.country(it)!! }
            val bounds = plan?.bounds ?: RoadBounds.around(start, end)
            val packs = RoadPackSelector.select(bounds, catalog, catalog.packs.map { it.id }.toSet(), borderPolicy = policy)
            val files = packs.relevant.map { File(root, it.path) }
            fun load(): OsmRoadGraph {
                val data = RoadPackReader.read(files, bounds, policy, preferences = prefs).roads
                return OsmRoadGraph.buildOwned(data, prefs, true, policy.graphSegmentFilter(data.nodes))
            }
            fun primary(graph: OsmRoadGraph): RouteCandidate {
                val loop = plan?.let { LoopRoutePlanner.findPath(graph, it, true) }
                val trip = loop?.route ?: ViaRoutePlanner.findPath(graph, start, end, adaptStops = true, captureTraversals = true)
                val points = trip.path.pathPoints
                return RouteCandidate(points.first(), points.last(), points, prefs, trip.path.totalDistanceKm,
                    points.size, viaPoints = trip.viaPoints, loopTargetKm = plan?.targetKm,
                    roadbook = RoadbookGenerator.generate(graph, trip.path, trip.viaPathIndices),
                    alternativeRequest = AlternativeRequest(start, bounds, files, trip.anchors, plan, loop?.targetIndex ?: -1))
            }
            val a = primary(load())
            val others = RouteAlternatives.find(load(), a, policy::validateRoute)
            val all = listOf(a) + others
            println("Alternatives for $end, loop=${plan?.targetKm}: " + all.map { "%.1f km (%d notes)".format(it.estimatedDistanceKm, it.roadbook!!.instructions.size) })
            assertTrue(others.size in 1..2)
            for ((i, route) in all.withIndex()) {
                policy.validateRoute(route.roadPoints)
                assertEquals(a.start, route.start)
                assertEquals(a.end, route.end)
                assertEquals(route.roadPoints.last(), route.roadbook!!.instructions.last().point)
                for (prior in all.take(i)) {
                    val overlap = TrackSegments(prior.roadPoints).overlap(route.roadPoints)
                    println("Shared distance ${"%.1f".format(overlap * 100)}%")
                    assertTrue(overlap <= 0.70)
                }
            }
        }
        val start = GeoPoint(49.9961, 20.0358)
        verify(start, GeoPoint(49.6892, 19.2058))
        verify(start, GeoPoint(50.8661, 20.6286))
        val skawina = GeoPoint(49.9752, 19.8287)
        verify(skawina, skawina, LoopRoutePlanner.plan(skawina, 100.0, 180.0))
    }

    @Test fun readerAndSelectorRejectAQueryThatStraddlesTheEdgeOfTheRelease() {
        val root = File(requireNotNull(System.getProperty("road.production.root")))
        val catalog = RoadPackCatalogCodec.parse(File(root, "catalog/regions.json").readText())
        val rectangles = catalog.packs.map { it.bounds }
        val probe = rectangles.asSequence().map { bounds ->
            val middle = (bounds.minLat + bounds.maxLat) / 2
            RoadBounds(middle - 0.001, bounds.maxLon - 0.001, middle + 0.001, bounds.maxLon + 0.001)
        }.first { !RoadPackReader.covers(it, rectangles) }
        val selection = RoadPackSelector.select(probe, catalog, emptySet())
        assertTrue(selection.relevant.isNotEmpty())
        assertFalse(selection.availableCoverage)
        val error = assertThrows(java.io.IOException::class.java) {
            RoadPackReader.read(selection.relevant.map { File(root, it.path) }, probe)
        }
        assertTrue(error.message.orEmpty().contains("nie obejmują całego obszaru"))
    }

    @Test fun verifiesPublishedFilesAndCrossCellRoute() {
        val root = File(requireNotNull(System.getProperty("road.production.root")))
        val catalog = RoadPackCatalogCodec.parse(File(root,"catalog/regions.json").readText())
        assertEquals(16,catalog.regions.size)
        catalog.packs.forEach { pack ->
            File(root,pack.path).also { file ->
                assertEquals(pack.sizeBytes,file.length())
                assertEquals(pack.sha256,sha256(file))
                val meta = RoadPackReader.inspect(file,verifyContent = true)
                assertEquals(pack.bounds,meta.bounds)
                assertEquals(pack.name,meta.name)
                assertEquals(pack.formatVersion, meta.version)
                assertEquals(pack.coveredBounds, meta.coveredBounds)
            }
        }
        val start = GeoPoint(49.9961,20.0358)
        val end = GeoPoint(49.6892,19.2058)
        val query = RoadBounds.around(start,end)
        val provinces = catalog.regions.filter { it.id in setOf("malopolskie", "slaskie") }
        assertEquals(2, provinces.size)
        val installed = provinces.flatMap { it.packIds }.toSet()
        val selection = RoadPackSelector.select(query, catalog, installed)
        assertTrue(selection.installedCoverage)
        assertTrue(selection.missing.isEmpty())
        val files = selection.relevant.filter { it.id in installed }.map { File(root, it.path) }
        fun routeFromPacks(filtered: Boolean): RoadRouteResult {
            val preferences = RoutePreferences(allowGravel = false)
            val data = RoadPackReader.read(files, query, null,
                preferences = if (filtered) preferences else null)
            println("Early filter=$filtered: ${data.stats.nodes} nodes, ${data.stats.ways} ways")
            val graph = OsmRoadGraph.buildOwned(data.roads, preferences)
            return RoadRoutePlanner.findPath(graph, start, end)
        }
        val route = routeFromPacks(false)
        val optimized = routeFromPacks(true)
        assertEquals(route.path.pathPoints, optimized.path.pathPoints)
        assertEquals(route.path.totalDistanceKm, optimized.path.totalDistanceKm, 0.0)
        assertTrue(route.path.pathPoints.size>2)
        assertTrue(route.path.totalDistanceKm>start.distanceTo(end))
        assertTrue(route.path.totalDistanceKm<200)
        assertTrue(route.startSnapDistanceKm<=.2 && route.endSnapDistanceKm<=.2)
        println("Verified ${catalog.packs.size} files, ${catalog.regions.size} regions; route uses ${files.size} files, GPX ${route.path.pathPoints.size} points, ${route.path.totalDistanceKm} km")
    }
    @Test fun independentlyLoadedProductionLegsKeepAContinuousTrackAtVia() {
        val root = File(requireNotNull(System.getProperty("road.production.root")))
        val catalog = RoadPackCatalogCodec.parse(File(root, "catalog/regions.json").readText())
        val preferences = RoutePreferences(allowGravel = false)
        val start = GeoPoint(49.9961, 20.0358)
        val end = GeoPoint(49.6892, 19.2058)
        fun leg(from: GeoPoint, to: GeoPoint, anchor: RoadAnchor?): RouteCandidate {
            val query = RoadBounds.around(from, to)
            val installed = catalog.packs.map { it.id }.toSet()
            val selection = RoadPackSelector.select(query, catalog, installed)
            assertTrue(selection.installedCoverage)
            val files = selection.relevant.map { File(root, it.path) }
            val data = RoadPackReader.read(files, query, null, preferences = preferences)
            val graph = OsmRoadGraph.buildOwned(data.roads, preferences)
            val route = ViaRoutePlanner.findPath(graph, from, to, adaptStops = true, startAnchor = anchor)
            return RouteCandidate(route.path.pathPoints.first(), route.path.pathPoints.last(),
                route.path.pathPoints, preferences, route.path.totalDistanceKm, route.path.pathPoints.size,
                startSnapDistanceKm = route.startSnapDistanceKm, endSnapDistanceKm = route.endSnapDistanceKm,
                endAnchor = route.endAnchor, offlineDiagnostics = data.stats)
        }
        val baseline = leg(start, end, null)
        val via = baseline.roadPoints[baseline.roadPoints.size / 2]
        val staged = StagedRoutePlanner.generate(start, end, listOf(via), preferences) { from, to, anchor, _ ->
            leg(from, to, anchor)
        }
        assertEquals(2, staged.stages.size)
        assertEquals(staged.stages[0].end, staged.stages[1].start)
        assertEquals(listOf(staged.stages[0].end), staged.viaPoints)
        assertTrue(staged.startSnapDistanceKm <= .2 && staged.endSnapDistanceKm <= .2)
        assertTrue(staged.estimatedDistanceKm in 50.0..200.0)
        println("Staged production route: ${staged.roadPoints.size} points, ${staged.estimatedDistanceKm} km; " +
            "nodes per leg: ${staged.stages.map { it.offlineDiagnostics!!.nodes }}")
        val kielce = GeoPoint(50.8661, 20.6286)
        val radom = GeoPoint(51.4027, 21.1471)
        val longer = StagedRoutePlanner.generate(start, radom, listOf(kielce), preferences) { from, to, anchor, _ ->
            leg(from, to, anchor)
        }
        assertEquals(2, longer.stages.size)
        assertEquals(longer.stages[0].end, longer.stages[1].start)
        assertTrue(longer.estimatedDistanceKm in 150.0..500.0)
        println("Krakow-Kielce-Radom staged: ${longer.estimatedDistanceKm} km; " +
            "nodes per leg: ${longer.stages.map { it.offlineDiagnostics!!.nodes }}")
    }

    @Test fun stagedVariantsOnLocalPacksKeepOnlyMandatoryViaAndContinuousRoadbooks() {
        val root = File(requireNotNull(System.getProperty("road.production.root")))
        val catalog = RoadPackCatalogCodec.parse(File(root, "catalog/regions.json").readText())
        val installed = catalog.packs.map { it.id }.toSet()
        val dataset = File(requireNotNull(System.getProperty("road.production.poland"))).reader().use(CountryBoundaryReader::read)
        val start = GeoPoint(49.9961, 20.0358)
        val radom = GeoPoint(51.4027, 21.1471)
        val warsaw = GeoPoint(52.2297, 21.0122)
        val policy = SchengenBorderPolicy.create(start, false) { dataset.countries.country(it)!! }
        val preferences = RoutePreferences(allowGravel = false)
        val heap = Runtime.getRuntime().maxMemory()
        fun load(bounds: RoadBounds, files: List<File>): OsmRoadGraph {
            val data = RoadPackReader.read(files, bounds, policy, preferences = preferences).roads
            val resources = pl.example.gpxgenerator.memory.RouteResourcePolicy.assess(data.nodes.size, data.ways.size, heap)
            pl.example.gpxgenerator.memory.RouteResourcePolicy.checkBeforeGraph(resources) { false }
            return OsmRoadGraph.buildOwned(data, preferences, true, policy.graphSegmentFilter(data.nodes))
        }
        fun verify(end: GeoPoint, via: List<GeoPoint>, automatic: Boolean) {
            val plan = if (automatic) AutomaticStages.plan(start, via, end, heap) else (via + end).map { StageTarget(it) }
            val a = StagedRoutePlanner.generatePlan(start, plan, preferences, automatic = automatic) { from, target, anchor, _, _ ->
                val bounds = target.boundsFrom(from, anchor?.through == true)
                val files = RoadPackSelector.select(bounds, catalog, installed, borderPolicy = policy).relevant.map { File(root, it.path) }
                val graph = load(bounds, files)
                val trip = if (target.helper) AutomaticStages.routeToHelper(graph, from, target.point, anchor, true) {}
                    else ViaRoutePlanner.findPath(graph, from, target.point, startAnchor = anchor, adaptStops = true, captureTraversals = true)
                val points = trip.path.pathPoints
                RouteCandidate(points.first(), points.last(), points, preferences, trip.path.totalDistanceKm,
                    points.size, endAnchor = trip.endAnchor, roadbook = RoadbookGenerator.generate(graph, trip.path),
                    alternativeRequest = AlternativeRequest(from, bounds, files, trip.anchors))
            }
            var loads = 0
            val choices = StagedAlternatives.find(a) { leg, _ ->
                loads++
                val request = requireNotNull(leg.alternativeRequest)
                RouteAlternatives.find(load(request.bounds, request.offlinePacks!!), leg, policy::validateRoute,
                    stage = true, withBook = true)
            }
            val all = listOf(a) + choices
            println("Automatic=$automatic, via=$via, stages=${a.stages.size}, distances=" +
                all.map { "%.1f km (%d notes)".format(it.estimatedDistanceKm, it.roadbook!!.instructions.size) })
            assertEquals(a.stages.size, loads)
            assertEquals(via.size, a.viaPoints.size)
            assertEquals(automatic, a.stages.any { it.helper })
            assertTrue(choices.size in 1..2)
            for ((i, route) in all.withIndex()) {
                policy.validateRoute(route.roadPoints)
                assertEquals(a.viaPoints, route.viaPoints)
                val notes = route.roadbook!!.instructions
                assertEquals(via.indices.map { it + 1 }, notes.flatMap { it.viaNumbers })
                assertEquals(route.end, notes.last().point)
                for (note in notes) assertEquals(route.roadPoints[note.pathIndex], note.point)
                for (stage in route.stages.filter { it.helper }) {
                    val j = stage.endPathIndex
                    val anchor = a.stages[stage.number - 1].request!!.anchors.last()
                    assertEquals(anchor.fromPoint, route.roadPoints[j - 1])
                    assertEquals(anchor.toPoint, route.roadPoints[j + 1])
                    assertNotEquals(anchor.toPoint, route.roadPoints[j - 2])
                    assertNotEquals(anchor.fromPoint, route.roadPoints[j + 2])
                }
                for (prior in all.take(i)) assertTrue(TrackSegments(prior.roadPoints).overlap(route.roadPoints) <= .70)
            }
        }
        verify(warsaw, emptyList(), true)
        verify(warsaw, listOf(radom), true)
        verify(radom, listOf(GeoPoint(50.8661, 20.6286)), false)
    }
}
