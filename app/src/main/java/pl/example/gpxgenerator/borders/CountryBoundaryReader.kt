package pl.example.gpxgenerator.borders

import com.google.gson.stream.JsonReader
import java.io.Reader
import java.time.Instant

/** Separate from road packs: loading GPX road data must not implicitly load country geometry. */
data class CountryBoundaryDataset(
    val source: String,
    val snapshot: Instant,
    val countries: CountryBoundaries
)

/** Streaming schema 1 reader. Limits bound both input work and retained coordinate storage. */
object CountryBoundaryReader {
    private const val MAX_CHARACTERS = 32 * 1024 * 1024
    private const val MAX_VERTICES = 500_000
    private const val MAX_COUNTRIES = 32
    private const val MAX_RINGS = 10_000

    // Does not close the caller's reader. The producer validates polygon topology.
    fun read(input: Reader): CountryBoundaryDataset {
        val json = JsonReader(object : Reader() {
            private var remaining = MAX_CHARACTERS
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                val count = input.read(buffer, offset, minOf(length, remaining + 1))
                if (count > 0) {
                    remaining -= count
                    require(remaining >= 0) { "Plik granic jest za duży." }
                }
                return count
            }
            override fun close() = Unit
        })
        var version: Int? = null
        var source: String? = null
        var snapshot: Instant? = null
        var countries: List<CountryBoundary>? = null
        var vertices = 0
        var rings = 0
        val fields = mutableSetOf<String>()
        json.beginObject()
        while (json.hasNext()) {
            val key = json.nextName()
            require(fields.add(key)) { "Powtórzone pole: $key" }
            when (key) {
                "schema" -> version = json.nextInt()
                "source" -> source = json.nextString()
                "snapshot" -> snapshot = Instant.parse(json.nextString())
                "countries" -> {
                    val result = mutableListOf<CountryBoundary>()
                    json.beginArray()
                    while (json.hasNext()) {
                        require(result.size < MAX_COUNTRIES)
                        var code: String? = null
                        var name: String? = null
                        var polygons: List<BoundaryPolygon>? = null
                        val countryFields = mutableSetOf<String>()
                        json.beginObject()
                        while (json.hasNext()) {
                            val field = json.nextName()
                            require(countryFields.add(field))
                            when (field) {
                                "code" -> code = json.nextString()
                                "name" -> name = json.nextString()
                                "polygons" -> {
                                    val parts = mutableListOf<BoundaryPolygon>()
                                    json.beginArray()
                                    while (json.hasNext()) {
                                        val boundaries = mutableListOf<BoundaryRing>()
                                        json.beginArray()
                                        while (json.hasNext()) {
                                            require(++rings <= MAX_RINGS)
                                            var values = DoubleArray(64)
                                            var size = 0
                                            json.beginArray()
                                            while (json.hasNext()) {
                                                require(++vertices <= MAX_VERTICES)
                                                json.beginArray()
                                                val longitude = json.nextDouble()
                                                val latitude = json.nextDouble()
                                                json.endArray()
                                                if (size + 2 > values.size) values = values.copyOf(values.size * 2)
                                                values[size++] = longitude
                                                values[size++] = latitude
                                            }
                                            json.endArray()
                                            boundaries.add(BoundaryRing(values.copyOf(size)))
                                        }
                                        json.endArray()
                                        require(boundaries.isNotEmpty())
                                        parts.add(BoundaryPolygon(boundaries.first(), boundaries.drop(1)))
                                    }
                                    json.endArray()
                                    polygons = parts
                                }
                                else -> json.skipValue()
                            }
                        }
                        json.endObject()
                        result.add(CountryBoundary(requireNotNull(code), requireNotNull(name), requireNotNull(polygons)))
                    }
                    json.endArray()
                    countries = result
                }
                else -> json.skipValue()
            }
        }
        json.endObject()
        require(json.peek() == com.google.gson.stream.JsonToken.END_DOCUMENT)
        require(version == 1) { "Nieobsługiwana wersja danych granic." }
        require(!source.isNullOrBlank()) { "Brak pochodzenia danych granic." }
        require(!countries.isNullOrEmpty()) { "Brak granic państw." }
        return CountryBoundaryDataset(requireNotNull(source), requireNotNull(snapshot), CountryBoundaries(requireNotNull(countries)))
    }
}
