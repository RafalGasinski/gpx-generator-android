package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.model.GeoPoint

/** Automatic loop stops shape the route; they are not destinations to visit down a spur.
 * Only exact retracing of road geometry is removed. Hairpin bends remain valid through roads.
 * Returns replacement stops on the existing track, without drawing any new connector.
 */
internal object LoopThroughStops {
    fun relocate(route: ItineraryResult): List<GeoPoint>? {
        val points = route.path.pathPoints
        require(route.viaPathIndices.size == route.viaPoints.size)
        val replacements = route.viaPathIndices.mapIndexed { ordinal, index ->
            if (index <= 0 || index >= points.lastIndex) return null
            require(points[index] == route.viaPoints[ordinal])
            var before = index - 1
            var after = index + 1
            var stop = points[index]
            // Walk the whole out-and-back spur, not just its last segment.
            while (before >= 0 && after <= points.lastIndex && points[before] == points[after]) {
                stop = points[before]
                before--; after++
            }
            stop
        }
        if (replacements.any { it == points.first() || it == points.last() } ||
            replacements.distinct().size != replacements.size) return null
        return replacements
    }
}
