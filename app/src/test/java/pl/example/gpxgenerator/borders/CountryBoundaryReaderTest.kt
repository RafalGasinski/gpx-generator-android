package pl.example.gpxgenerator.borders

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.GeoPoint
import java.io.StringReader
import java.time.Instant

class CountryBoundaryReaderTest {
    private val polygon = "[[[19,49],[21,49],[21,51],[19,51],[19,49]]]"
    private val country = """{"name":"Synthetic Poland","polygons":[$polygon],"code":"PL"}"""
    private fun data(countries: String = country) = """{"countries":[$countries],"snapshot":"2026-11-30T21:26:17Z","source":"synthetic test fixture, not OSM","schema":1}"""
    private fun read(text: String) = CountryBoundaryReader.read(StringReader(text))

    @Test fun `field order is independent and longitude comes before latitude`() {
        val result = read(data())
        assertEquals(Instant.parse("2026-11-30T21:26:17Z"),result.snapshot)
        assertEquals("PL",result.countries.locate(GeoPoint(50.0,20.0)).unambiguousInterior)
        assertNull(result.countries.locate(GeoPoint(20.0,50.0)).unambiguousInterior)
    }

    @Test fun `multiple polygons and holes survive streaming read`() {
        val hole = "[[19.4,49.4],[19.6,49.4],[19.6,49.6],[19.4,49.6],[19.4,49.4]]"
        val parts = """{"code":"PL","name":"Synthetic","polygons":[${polygon.dropLast(1)},$hole],[[[22,49],[23,49],[23,50],[22,50],[22,49]]]]}"""
        val result = read(data(parts)).countries
        assertNull(result.locate(GeoPoint(49.5,19.5)).unambiguousInterior)
        assertEquals("PL",result.locate(GeoPoint(49.5,22.5)).unambiguousInterior)
        assertEquals(SegmentCountryRelation.OUTSIDE,result.segment("PL",GeoPoint(50.0,20.0),GeoPoint(49.5,22.5)))
    }

    @Test fun `unknown metadata is skipped`() {
        assertEquals("PL",read(data().replace("\"schema\":1","\"schema\":1,\"license\":{\"name\":\"ODbL\"}")).countries.locate(GeoPoint(50.0,20.0)).unambiguousInterior)
    }

    @Test fun `missing provenance unsupported schema and duplicate countries are rejected`() {
        for (invalid in listOf(
            data().replace("\"schema\":1","\"schema\":2"),
            data().replace("\"source\":\"synthetic test fixture, not OSM\",",""),
            data().replace("\"snapshot\":\"2026-11-30T21:26:17Z\",",""),
            data("$country,$country"),
            data().replace("\"schema\":1","\"schema\":1,\"schema\":1"),
            data("")
        )) assertThrows(Exception::class.java) { read(invalid) }
    }

    @Test fun `malformed coordinates invalid date and trailing content are rejected`() {
        for (invalid in listOf(
            data().replace("[19,49]","[19,49,1]"),
            data().replace("[19,49]","[190,49]"),
            data().replace("[19,49]","[NaN,49]"),
            data().replace("2026-11-30T21:26:17Z","yesterday"),
            data()+" {}"
        )) assertThrows(Exception::class.java) { read(invalid) }
    }

    @Test fun `too many countries are rejected before unlimited accumulation`() {
        val countries = (0..32).joinToString(",") {
            country.replace("\"PL\"","\"A${('A'.code + it % 26).toChar()}\"")
        }
        assertThrows(IllegalArgumentException::class.java) { read(data(countries)) }
    }

    @Test fun `input size limit also applies to skipped unknown metadata`() {
        val prefix = data().dropLast(1) + ",\"padding\":\""
        val input = object : java.io.Reader() {
            var position = 0
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                for (i in 0 until length) {
                    buffer[offset+i] = if (position < prefix.length) prefix[position] else ' '
                    position++
                }
                return length
            }
            override fun close() = Unit
        }
        assertThrows(IllegalArgumentException::class.java) { CountryBoundaryReader.read(input) }
    }
}
