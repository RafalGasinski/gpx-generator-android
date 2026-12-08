package pl.example.gpxgenerator.borders

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.GeoPoint

class CountryBoundaryTest {
    private fun p(x: Double, y: Double) = GeoPoint(y, x)
    private fun ring(vararg xy: Double) = BoundaryRing(xy)
    private fun square(w: Double, s: Double, e: Double, n: Double) = ring(w,s,e,s,e,n,w,n,w,s)
    private fun country(vararg parts: BoundaryPolygon) = CountryBoundary("PL", "Synthetic", parts.toList())
    private val box = country(BoundaryPolygon(square(0.0,0.0,10.0,10.0)))

    @Test fun `coverage gaps respect diagonal borders holes narrow islands and boundary contact`() {
        val mainland = BoundaryPolygon(ring(0.0,0.0,10.0,0.0,0.0,10.0,0.0,0.0),
            listOf(square(1.0,1.0,2.0,2.0)))
        val c = country(mainland, BoundaryPolygon(square(12.1,1.0,12.10001,1.01)))
        assertFalse(c.overlapsArea(6.0,5.0,9.0,8.0))
        assertFalse(c.overlapsArea(5.0,5.0,6.0,6.0))
        assertTrue(c.overlapsArea(4.99,5.0,9.0,8.0))
        assertFalse(c.overlapsArea(1.0,1.0,2.0,2.0))
        assertTrue(c.overlapsArea(11.0,0.0,16.0,4.0))
        assertFalse(c.overlapsArea(0.0,-2.0,8.0,0.0))
    }

    @Test fun `interior exterior and boundary are distinct`() {
        assertEquals(PointCountryRelation.INSIDE, box.locate(p(5.0,5.0)))
        assertEquals(PointCountryRelation.OUTSIDE, box.locate(p(12.0,5.0)))
        assertEquals(PointCountryRelation.BOUNDARY, box.locate(p(0.0,5.0)))
        assertEquals(SegmentCountryRelation.INSIDE, box.segment(p(1.0,1.0),p(9.0,9.0)))
        assertEquals(SegmentCountryRelation.OUTSIDE, box.segment(p(1.0,1.0),p(12.0,5.0)))
    }

    @Test fun `concave country detects exit and return with both endpoints inside`() {
        val c = country(BoundaryPolygon(ring(0.0,0.0,6.0,0.0,6.0,6.0,4.0,6.0,4.0,2.0,2.0,2.0,2.0,6.0,0.0,6.0,0.0,0.0)))
        val from = p(1.0,5.0); val to = p(5.0,5.0)
        assertEquals(PointCountryRelation.INSIDE,c.locate(from))
        assertEquals(PointCountryRelation.INSIDE,c.locate(to))
        assertEquals(SegmentCountryRelation.OUTSIDE,c.segment(from,to))
        assertEquals(SegmentCountryRelation.OUTSIDE,c.segment(to,from))
    }

    @Test fun `enclave cannot be crossed even when narrow`() {
        val c = country(BoundaryPolygon(square(0.0,0.0,10.0,10.0),listOf(square(4.123,2.0,4.12301,8.0))))
        assertEquals(SegmentCountryRelation.OUTSIDE,c.segment(p(1.0,5.0),p(9.0,5.0)))
        assertEquals(SegmentCountryRelation.INSIDE,c.segment(p(1.0,1.0),p(9.0,1.0)))
        assertEquals(PointCountryRelation.OUTSIDE,c.locate(p(4.123005,5.0)))
        assertEquals(PointCountryRelation.BOUNDARY,c.locate(p(4.123,5.0)))
    }

    @Test fun `separate islands do not connect across foreign territory`() {
        val c = country(BoundaryPolygon(square(0.0,0.0,2.0,2.0)),BoundaryPolygon(square(4.0,0.0,6.0,2.0)))
        assertEquals(SegmentCountryRelation.OUTSIDE,c.segment(p(1.0,1.0),p(5.0,1.0)))
        assertEquals(SegmentCountryRelation.INSIDE,c.segment(p(4.5,0.5),p(5.5,1.5)))
    }

    @Test fun `border travel and endpoint contact are reported separately`() {
        assertEquals(SegmentCountryRelation.TOUCHES_BOUNDARY,box.segment(p(0.0,1.0),p(0.0,9.0)))
        assertEquals(SegmentCountryRelation.TOUCHES_BOUNDARY,box.segment(p(1.0,1.0),p(0.0,0.0)))
        assertEquals(SegmentCountryRelation.OUTSIDE,box.segment(p(0.0,1.0),p(-1.0,9.0)))
    }

    @Test fun `tangency to a hole does not imply a border excursion`() {
        val c = country(BoundaryPolygon(square(0.0,0.0,10.0,10.0),listOf(square(4.0,4.0,6.0,6.0))))
        assertEquals(SegmentCountryRelation.TOUCHES_BOUNDARY,c.segment(p(1.0,7.0),p(7.0,1.0)))
        assertEquals(SegmentCountryRelation.TOUCHES_BOUNDARY,c.segment(p(1.0,4.0),p(9.0,4.0)))
    }

    @Test fun `zero length and reversed winding are supported`() {
        assertEquals(SegmentCountryRelation.INSIDE,box.segment(p(2.0,2.0),p(2.0,2.0)))
        assertEquals(SegmentCountryRelation.TOUCHES_BOUNDARY,box.segment(p(0.0,2.0),p(0.0,2.0)))
        val reverse = country(BoundaryPolygon(ring(0.0,0.0,0.0,10.0,10.0,10.0,10.0,0.0,0.0,0.0)))
        assertEquals(box.segment(p(1.0,1.0),p(9.0,9.0)),reverse.segment(p(1.0,1.0),p(9.0,9.0)))
    }

    @Test fun `shared borders and conflicting country interiors are ambiguous`() {
        val other = CountryBoundary("CZ","Other",listOf(BoundaryPolygon(square(10.0,0.0,20.0,10.0))))
        val countries = CountryBoundaries(listOf(box,other))
        assertEquals("PL",countries.locate(p(1.0,1.0)).unambiguousInterior)
        assertEquals(setOf("PL","CZ"),countries.locate(p(10.0,5.0)).boundary)
        assertNull(countries.locate(p(10.0,5.0)).unambiguousInterior)
        val overlap = CountryBoundary("SK","Overlap",box.polygons)
        assertNull(CountryBoundaries(listOf(box,overlap)).locate(p(1.0,1.0)).unambiguousInterior)
        assertEquals(SegmentCountryRelation.UNKNOWN_COUNTRY,countries.segment("DE",p(1.0,1.0),p(2.0,2.0)))
    }

    @Test fun `invalid coordinates open rings and dateline wrap are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { ring(0.0,0.0,1.0,0.0,1.0,1.0,0.0,1.0) }
        assertThrows(IllegalArgumentException::class.java) { ring(0.0,0.0,1.0,0.0,2.0,0.0,0.0,0.0) }
        assertThrows(IllegalArgumentException::class.java) { square(179.0,0.0,-179.0,1.0) }
        assertThrows(IllegalArgumentException::class.java) { box.locate(p(Double.NaN,1.0)) }
        assertThrows(IllegalArgumentException::class.java) { CountryBoundaries(listOf(box,box)) }
    }
    @Test fun `indexed dense geometry agrees with sparse geometry including holes and tangencies`() {
        fun dense(points: DoubleArray): BoundaryRing {
            val values = ArrayList<Double>()
            for (i in 0 until points.size - 2 step 2) {
                for (step in 0 until 200) {
                    val t = step / 200.0
                    values.add(points[i] + (points[i + 2] - points[i]) * t)
                    values.add(points[i + 1] + (points[i + 3] - points[i + 1]) * t)
                }
            }
            values.add(points[0]); values.add(points[1])
            return BoundaryRing(values.toDoubleArray())
        }
        val outer = doubleArrayOf(0.0,0.0,10.0,0.0,10.0,10.0,0.0,10.0,0.0,0.0)
        val hole = doubleArrayOf(4.0,4.0,6.0,4.0,6.0,6.0,4.0,6.0,4.0,4.0)
        val sparse = country(BoundaryPolygon(BoundaryRing(outer),listOf(BoundaryRing(hole))))
        val indexed = country(BoundaryPolygon(dense(outer),listOf(dense(hole))))
        val random = kotlin.random.Random(123)
        val points = (0 until 100).map { p(random.nextDouble(-1.0,11.0),random.nextDouble(-1.0,11.0)) } +
            listOf(p(0.0,0.0),p(10.0,10.0),p(0.0,5.0),p(4.0,4.0),p(6.0,6.0),
                p(1.0,7.0),p(7.0,1.0),p(5.0,5.0),p(5.0,10.0/1024))
        for (point in points) assertEquals(sparse.locate(point),indexed.locate(point))
        for (i in points.indices) for (j in listOf(0,points.lastIndex,(i + 1) % points.size)) {
            assertEquals("segment $i -> $j",sparse.segment(points[i],points[j]),indexed.segment(points[i],points[j]))
        }
    }

}
