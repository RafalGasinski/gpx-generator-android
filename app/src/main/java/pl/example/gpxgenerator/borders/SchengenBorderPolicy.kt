package pl.example.gpxgenerator.borders

import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.network.RoadBounds
import java.io.IOException

/** Current coverage is Poland and its four Schengen neighbours, not all of Europe. */
class SchengenBorderPolicy private constructor(
    private val territory: CountryBoundary,
    val allowedCountries: Set<String>
) {
    // 0.05-degree cells, used only when NO original boundary edge can touch the whole cell.
    // Mixed cells always use exact geometry. Cache lifetime is one route generation.
    private val cells = HashMap<Long, Byte>()

    fun allowsSegment(from: GeoPoint, to: GeoPoint): Boolean {
        val x = kotlin.math.floor((from.longitude + 180) * 20).toInt()
        val y = kotlin.math.floor((from.latitude + 90) * 20).toInt()
        if (x == kotlin.math.floor((to.longitude + 180) * 20).toInt() &&
            y == kotlin.math.floor((to.latitude + 90) * 20).toInt() && x in 0 until 7200 && y in 0 until 3600) {
            val key = (y.toLong() shl 32) or x.toLong()
            val state = cells[key] ?: run {
                val west = x / 20.0 - 180
                val south = y / 20.0 - 90
                val east = (x + 1) / 20.0 - 180
                val north = (y + 1) / 20.0 - 90
                // Avoid relying on rounded cell assignment for a coordinate outside its bounds.
                if (from.longitude !in west..east || to.longitude !in west..east ||
                    from.latitude !in south..north || to.latitude !in south..north) return@run 0.toByte()
                val value: Byte = when (territory.uniformBox(west, south, east, north)) {
                    true -> 1
                    false -> 2
                    null -> 0
                }
                if (cells.size < 16_384) cells[key] = value
                value
            }
            if (state == 1.toByte()) return true
            if (state == 2.toByte()) return false
        }
        return territory.segment(from, to) != SegmentCountryRelation.OUTSIDE
    }

    /** Null is safe only when the WHOLE actual node envelope has no possible boundary.
     * Request bounds alone are insufficient: complete OSM ways can extend beyond them.
     */
    fun graphSegmentFilter(nodes: Map<Long, GeoPoint>): ((GeoPoint, GeoPoint) -> Boolean)? {
        if (nodes.isEmpty()) return ::allowsSegment
        var west = Double.POSITIVE_INFINITY; var east = Double.NEGATIVE_INFINITY
        var south = Double.POSITIVE_INFINITY; var north = Double.NEGATIVE_INFINITY
        var checked = 0
        for (point in nodes.values) {
            if (checked++ and 1023 == 0) pl.example.gpxgenerator.memory.RouteMemoryBudget.check("obszar granic grafu")
            west = minOf(west, point.longitude); east = maxOf(east, point.longitude)
            south = minOf(south, point.latitude); north = maxOf(north, point.latitude)
        }
        return if (territory.uniformBox(west, south, east, north) == true) null else ::allowsSegment
    }

    internal fun requiresRoadData(area: RoadBounds) =
        territory.overlapsArea(area.minLon, area.minLat, area.maxLon, area.maxLat)

    fun validateStop(point: GeoPoint, label: String) {
        if (territory.locate(point) == PointCountryRelation.OUTSIDE) {
            val hint = if (allowedCountries.size == 1) "Wyjazd do sąsiada Polski w Schengen wymaga włączenia tej opcji. "
                else "Obsługiwane są Polska, Niemcy, Czechy, Słowacja i Litwa. "
            throw IOException("$label: punkt poza dozwolonym obszarem (${allowedCountries.joinToString()}). " +
                hint + "Rosja, Białoruś i Ukraina są wykluczone.")
        }
    }

    fun validateRoute(points: List<GeoPoint>) {
        for (i in 1 until points.size) {
            if (!allowsSegment(points[i - 1], points[i])) {
                throw IOException("Trasa wychodzi poza dozwolone granice. Zmień punkty lub ustawienie Schengen.")
            }
        }
    }

    companion object {
        val SUPPORTED_COUNTRIES: List<String> = listOf("PL", "DE", "CZ", "SK", "LT")

        /** Loader is lazy: a domestic route starting inside Poland reads only Poland. */
        fun create(start: GeoPoint, allowSchengenCrossings: Boolean,
                   load: (String) -> CountryBoundary): SchengenBorderPolicy {
            val loaded = LinkedHashMap<String, CountryBoundary>()
            fun country(code: String): CountryBoundary = loaded.getOrPut(code) {
                load(code).also { require(it.code == code) }
            }
            if (allowSchengenCrossings) {
                val countries = SUPPORTED_COUNTRIES.map(::country)
                val result = SchengenBorderPolicy(CountryBoundary("ZZ", "Schengen neighbours of Poland",
                    countries.flatMap { it.polygons }), countries.map { it.code }.toSet())
                result.validateStop(start, "Start")
                return result
            }
            val boundaries = mutableListOf<CountryBoundary>()
            for (code in SUPPORTED_COUNTRIES) {
                val candidate = country(code)
                when (candidate.locate(start)) {
                    PointCountryRelation.INSIDE -> return SchengenBorderPolicy(candidate, setOf(code))
                    PointCountryRelation.BOUNDARY -> boundaries.add(candidate)
                    else -> Unit
                }
            }
            if (boundaries.size == 1) return SchengenBorderPolicy(boundaries.single(), setOf(boundaries.single().code))
            if (boundaries.size > 1) throw IOException("Start leży na granicy państw. Przesuń pinezkę do kraju startu lub włącz Schengen.")
            throw IOException("Start poza obsługiwanym obszarem: Polska, Niemcy, Czechy, Słowacja i Litwa.")
        }
    }
}
