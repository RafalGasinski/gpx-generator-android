package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmGraphEdge

/** An ordered occurrence, not a unique segment: loops may traverse the same edge repeatedly.
 * sourceEdge is the original directed graph edge, also for a partial snapped segment.
 * Only edge/point values are retained; this result does not retain the graph.
 * Geometry is explicit because GPX removes consecutive duplicate coordinates.
 */
data class RouteTraversal(
    val edge: OsmGraphEdge,
    val sourceEdge: OsmGraphEdge,
    val from: GeoPoint,
    val to: GeoPoint
)

/** Mapping generated lazily only for roadbook consumers. Distance is along the route,
 * so revisiting the same coordinates produces distinct positions and kilometre values.
 */
data class LocatedTraversal(
    val traversal: RouteTraversal,
    val fromPathIndex: Int,
    val toPathIndex: Int,
    val startDistanceKm: Double,
    val endDistanceKm: Double
)

fun AStarResult.locatedTraversals(): Sequence<LocatedTraversal> = sequence {
    var index = 0
    var distance = 0.0
    for (step in traversals.orEmpty()) {
        val from = index
        if (index < pathPoints.lastIndex && pathPoints[index + 1] == step.to) index++
        val end = distance + step.edge.distanceKm
        yield(LocatedTraversal(step, from, index, distance, end))
        distance = end
    }
}
