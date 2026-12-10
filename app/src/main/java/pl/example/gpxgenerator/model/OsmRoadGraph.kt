package pl.example.gpxgenerator.model

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.network.OverpassResponseData
import pl.example.gpxgenerator.network.WayDirection
import pl.example.gpxgenerator.network.MotorcycleAccess
import kotlin.math.cos
import kotlin.math.sqrt

data class OsmGraphEdge(
    val fromNodeId: Long,
    val toNodeId: Long,
    val distanceKm: Double,
    val costMultiplier: Double,
    val highwayType: String
) {
    val weightedCost: Double get() = distanceKm * costMultiplier
}

class OsmRoadGraph(
    val nodes: Map<Long, GeoPoint>,
    val adjacency: Map<Long, List<OsmGraphEdge>>,
    val roundaboutEdges: Set<OsmGraphEdge> = emptySet(),
    val hasRoundaboutMetadata: Boolean = true,
    val unpavedEdges: Set<OsmGraphEdge> = emptySet()
) {

    private val compactNodes = nodes as? CompactLongMap<GeoPoint>

    /** Keep primitive Long lookups on the hot snapping path; preserve generic maps for test/custom graphs. */
    internal fun point(nodeId: Long): GeoPoint? {
        val compact = compactNodes
        return if (compact != null) compact[nodeId] else nodes[nodeId]
    }

    fun findNearestNodeCandidates(target: GeoPoint, count: Int = 5): List<Long> {
        if (nodes.isEmpty() || adjacency.isEmpty()) return emptyList()
        val targetLat = target.latitude
        val targetLon = target.longitude
        val cosLat = cos(Math.toRadians(targetLat))

        val candidateList = ArrayList<Pair<Long, Double>>()
        for ((id, edges) in adjacency) {
            if (edges.isEmpty()) continue
            val point = nodes[id] ?: continue
            val dLat = point.latitude - targetLat
            val dLon = (point.longitude - targetLon) * cosLat
            val sqDist = dLat * dLat + dLon * dLon
            candidateList.add(id to sqDist)
        }
        candidateList.sortBy { it.second }
        return candidateList.take(count).map { it.first }
    }

    fun findNearestNode(target: GeoPoint): Long? {
        return findNearestNodeCandidates(target, 1).firstOrNull()
    }

    companion object {
        private val excludedHighwayTypes = setOf(
            "motorway", "motorway_link", "trunk", "trunk_link",
            "path", "bridleway", "pedestrian", "footway", "steps", "cycleway"
        )
        private val unpavedSurfaces = setOf(
            "unpaved", "gravel", "fine_gravel", "compacted", "dirt", "earth", "ground", "grass",
            "sand", "mud", "pebblestone", "woodchips"
        )

        fun build(responseData: OverpassResponseData, preferences: RoutePreferences,
                  segmentAllowed: ((GeoPoint, GeoPoint) -> Boolean)? = null): OsmRoadGraph =
            buildGraph(responseData, preferences, consumeNodes = false, includeRoadbookMetadata = true, segmentAllowed)

        /** Only callers owning the downloaded/read dataset may release its source node map. */
        internal fun buildOwned(responseData: OverpassResponseData, preferences: RoutePreferences,
                                includeRoadbookMetadata: Boolean = false,
                                segmentAllowed: ((GeoPoint, GeoPoint) -> Boolean)? = null): OsmRoadGraph =
            buildGraph(responseData, preferences, consumeNodes = true, includeRoadbookMetadata = includeRoadbookMetadata, segmentAllowed)

        private fun eligibleCost(way: pl.example.gpxgenerator.network.OsmWay, preferences: RoutePreferences): Double? =
            roadCost(way.highwayType, way.surface, way.motorcycleAccess, preferences)

        internal fun roadCost(highway: String, surface: String?, access: MotorcycleAccess,
                              preferences: RoutePreferences): Double? =
            if (access == MotorcycleAccess.ALLOWED) calculateCostMultiplier(highway, surface, preferences) else null

        private data class Degrees(val counts: IntArray, val order: IntArray, val admitted: java.util.BitSet?)

        /** Separate scope releases the temporary key-order map before allocating graph edges. */
        private fun countDegrees(nodes: CompactLongMap<GeoPoint>, responseData: OverpassResponseData,
                                 preferences: RoutePreferences, segmentAllowed: ((GeoPoint, GeoPoint) -> Boolean)?): Degrees {
            RouteMemoryBudget.check("liczniki krawędzi", nodes.slotCapacity * 4L)
            val counts = IntArray(nodes.slotCapacity)
            // Same capacity, keys and insertion order as the former adjacency HashMap.
            val keyOrder = HashMap<Long, Unit>(nodes.size)
            val admitted = segmentAllowed?.let { java.util.BitSet() }
            var segments = 0
            for (way in responseData.ways) {
                if (eligibleCost(way, preferences) == null) continue
                for (i in 0 until way.nodeIds.size - 1) {
                    if (segments++ and 1023 == 0) RouteMemoryBudget.check("liczenie krawędzi")
                    val a = way.nodeIds.nodeIdAt(i); val b = way.nodeIds.nodeIdAt(i + 1)
                    val aSlot = nodes.slotOf(a); val bSlot = nodes.slotOf(b)
                    if (aSlot < 0 || bSlot < 0) continue
                    if (segmentAllowed != null && !segmentAllowed(nodes.valueAtSlot(aSlot), nodes.valueAtSlot(bSlot))) continue
                    admitted?.set(segments - 1)
                    if (way.direction != WayDirection.REVERSE) { counts[aSlot]++; keyOrder.putIfAbsent(a, Unit) }
                    if (way.direction != WayDirection.FORWARD) { counts[bSlot]++; keyOrder.putIfAbsent(b, Unit) }
                }
            }
            val order = IntArray(keyOrder.size)
            var index = 0
            for (id in keyOrder.keys) order[index++] = nodes.slotOf(id)
            return Degrees(counts, order, admitted)
        }

        private data class EdgeStorage(val order: IntArray, val lists: Array<List<OsmGraphEdge>?>,
                                       val admitted: java.util.BitSet?)

        /** Drop degree counters before edge objects are created. */
        private fun allocateEdgeLists(nodes: CompactLongMap<GeoPoint>, responseData: OverpassResponseData,
                                      preferences: RoutePreferences, segmentAllowed: ((GeoPoint, GeoPoint) -> Boolean)?): EdgeStorage {
            val degrees = countDegrees(nodes, responseData, preferences, segmentAllowed)
            RouteMemoryBudget.check("listy krawędzi", nodes.slotCapacity * 8L + degrees.order.size * 40L)
            val lists = arrayOfNulls<List<OsmGraphEdge>>(nodes.slotCapacity)
            for (slot in degrees.order) lists[slot] = ArrayList<OsmGraphEdge>(degrees.counts[slot])
            return EdgeStorage(degrees.order,lists,degrees.admitted)
        }

        private fun buildGraph(responseData: OverpassResponseData, preferences: RoutePreferences,
                               consumeNodes: Boolean, includeRoadbookMetadata: Boolean,
                               segmentAllowed: ((GeoPoint, GeoPoint) -> Boolean)?): OsmRoadGraph {
            // Freeze BEFORE edges exist; owned sources can then release boxed IDs/map nodes.
            val nodes = CompactLongMap(responseData.nodes)
            if (consumeNodes && responseData.nodes is HashMap<*, *>) {
                @Suppress("UNCHECKED_CAST")
                (responseData.nodes as MutableMap<Long, GeoPoint>).clear()
            }
            val storage = allocateEdgeLists(nodes,responseData,preferences,segmentAllowed)
            val lists = storage.lists
            val roundabouts = if (includeRoadbookMetadata) java.util.Collections.newSetFromMap(
                java.util.IdentityHashMap<OsmGraphEdge, Boolean>()) else null
            val unpaved = if (includeRoadbookMetadata && preferences.allowGravel) java.util.Collections.newSetFromMap(
                java.util.IdentityHashMap<OsmGraphEdge, Boolean>()) else null
            val avgLat = if (nodes.isNotEmpty()) nodes.values.first().latitude else 50.0
            val cosAvgLat = cos(Math.toRadians(avgLat))
            var segments = 0
            for (way in responseData.ways) {
                val costMult = eligibleCost(way, preferences) ?: continue
                for (i in 0 until way.nodeIds.size - 1) {
                    if (segments++ and 1023 == 0) RouteMemoryBudget.check("budowanie krawędzi grafu", 256 * 1024L)
                    if (storage.admitted != null && !storage.admitted[segments - 1]) continue
                    val a = way.nodeIds.nodeIdAt(i); val b = way.nodeIds.nodeIdAt(i + 1)
                    val aSlot = nodes.slotOf(a); val bSlot = nodes.slotOf(b)
                    if (aSlot < 0 || bSlot < 0) continue
                    val pointA = nodes.valueAtSlot(aSlot)
                    val pointB = nodes.valueAtSlot(bSlot)
                    val distance = fastFlatDistanceKm(pointA.latitude, pointA.longitude, pointB.latitude, pointB.longitude, cosAvgLat)
                    if (way.direction != WayDirection.REVERSE) {
                        @Suppress("UNCHECKED_CAST")
                        val edge = OsmGraphEdge(a,b,distance,costMult,way.highwayType)
                        (lists[aSlot] as MutableList<OsmGraphEdge>).add(edge)
                        if (way.isRoundabout) roundabouts?.add(edge)
                        if (way.surface in unpavedSurfaces) unpaved?.add(edge)
                    }
                    if (way.direction != WayDirection.FORWARD) {
                        @Suppress("UNCHECKED_CAST")
                        val edge = OsmGraphEdge(b,a,distance,costMult,way.highwayType)
                        (lists[bSlot] as MutableList<OsmGraphEdge>).add(edge)
                        if (way.isRoundabout) roundabouts?.add(edge)
                        if (way.surface in unpavedSurfaces) unpaved?.add(edge)
                    }
                }
            }
            return OsmRoadGraph(nodes, CompactAdjacency(nodes, storage.order, lists),
                roundabouts ?: emptySet(), responseData.hasRoundaboutMetadata, unpaved ?: emptySet())
        }

        private fun fastFlatDistanceKm(
            lat1: Double,
            lon1: Double,
            lat2: Double,
            lon2: Double,
            cosAvgLat: Double
        ): Double {
            val dLat = (lat2 - lat1) * 111.139
            val dLon = (lon2 - lon1) * 111.139 * cosAvgLat
            return sqrt(dLat * dLat + dLon * dLon)
        }

        private fun calculateCostMultiplier(
            highwayType: String,
            surface: String?,
            preferences: RoutePreferences
        ): Double? {
            // Eligibility is independent of route preference costs. A forbidden road
            // must not become a fallback just because every alternative is longer.
            if (highwayType in excludedHighwayTypes) return null
            val isUnpavedSurface = surface in unpavedSurfaces
            if (isUnpavedSurface && !preferences.allowGravel) return null

            // Missing/unknown surface is allowed, including on tracks. It is not
            // evidence of either asphalt or gravel; classify only known values.
            val roadCost = when (highwayType) {
                "primary", "primary_link" -> if (preferences.avoidHighways) 50.0 else 2.0 // DK (Omijane)
                "secondary", "secondary_link" -> 3.0  // DW
                "tertiary", "tertiary_link" -> 1.0    // Powiatowe (Ideal)
                "unclassified" -> 1.0                // Gminne/Lokalne (Ideal)
                "residential" -> 1.2                 // Osiedlowe
                "living_street" -> 1.5
                "track" -> 1.2
                else -> 1.5
            }
            val surfaceCost = if (isUnpavedSurface) 1.5 else 1.0
            return roadCost * surfaceCost
        }
    }
}
