package pl.example.gpxgenerator.network

import java.io.IOException
import kotlin.math.cos

/** Split without changing the requested coverage or clipping any road geometry. */
internal object RoadRegionPlanner {
    const val MAX_PART_AREA_KM2 = 1000.0
    private const val MAX_PARTS = 64

    fun plan(bounds: RoadBounds): List<RoadBounds> {
        if (!bounds.minLat.isFinite() || !bounds.maxLat.isFinite() ||
            !bounds.minLon.isFinite() || !bounds.maxLon.isFinite() ||
            bounds.minLat < -90 || bounds.maxLat > 90 || bounds.minLon < -180 || bounds.maxLon > 180 ||
            bounds.minLat >= bounds.maxLat || bounds.minLon >= bounds.maxLon) {
            throw IOException("Nieprawidłowy obszar pobierania dróg")
        }
        val pending = ArrayDeque<RoadBounds>()
        val parts = mutableListOf<RoadBounds>()
        pending.add(bounds)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            if (current.approximateAreaKm2 <= MAX_PART_AREA_KM2) {
                parts.add(current)
                continue
            }
            if (pending.size + parts.size + 2 > MAX_PARTS) {
                throw IOException("Obszar wymaga ponad $MAX_PARTS fragmentów. Wybierz krótszy odcinek trasy.")
            }
            val width = (current.maxLon - current.minLon) * cos(Math.toRadians((current.minLat + current.maxLat) / 2))
            val height = current.maxLat - current.minLat
            if (width >= height) {
                val middle = (current.minLon + current.maxLon) / 2
                pending.add(current.copy(maxLon = middle))
                pending.add(current.copy(minLon = middle))
            } else {
                val middle = (current.minLat + current.maxLat) / 2
                pending.add(current.copy(maxLat = middle))
                pending.add(current.copy(minLat = middle))
            }
        }
        return parts
    }
}
