package pl.example.gpxgenerator.memory

import org.junit.Assert.*
import org.junit.Test

class RouteResourcePolicyTest {
    private val heap = 512L * 1_048_576

    @Test fun warningStartsWhenEitherCountReachesItsThreshold() {
        assertEquals(RouteResourceLevel.NORMAL, RouteResourcePolicy.assess(1_499_999, 159_999, heap).level)
        assertEquals(RouteResourceLevel.WARNING, RouteResourcePolicy.assess(1_500_000, 159_999, heap).level)
        assertEquals(RouteResourceLevel.WARNING, RouteResourcePolicy.assess(1_499_999, 160_000, heap).level)
    }

    @Test fun referenceWarsawCountsAreAllowedOnlyAfterConfirmation() {
        val reference = RouteResourcePolicy.assess(1_924_347, 212_770, heap)
        assertEquals(RouteResourceLevel.WARNING, reference.level)
        var asked = false
        RouteResourcePolicy.checkBeforeGraph(reference) { asked = true; true }
        assertTrue(asked)
        val rejected = assertThrows(RouteResourcesException::class.java) {
            RouteResourcePolicy.checkBeforeGraph(reference) { false }
        }
        assertSame(reference, rejected.assessment)
    }

    @Test fun exceedingEitherReferenceCountCannotBeOverridden() {
        for ((nodes, ways) in listOf(1_924_348 to 100_000, 1_000_000 to 212_771)) {
            val result = RouteResourcePolicy.assess(nodes, ways, heap)
            assertEquals(RouteResourceLevel.REQUIRE_STAGES, result.level)
            assertThrows(RouteResourcesException::class.java) {
                RouteResourcePolicy.checkBeforeGraph(result) { error("A hard limit must not ask for override") }
            }
        }
    }

    @Test fun smallerGraphsNeedNoResourceConfirmation() {
        val kielce = RouteResourcePolicy.assess(519_000, 54_000, heap)
        RouteResourcePolicy.checkBeforeGraph(kielce) { error("No confirmation for this graph") }
    }

    @Test fun thresholdsScaleWithActualHeapIncludingLargerPhones() {
        val small = RouteResourcePolicy.assess(750_000, 80_000, heap / 2)
        assertEquals(RouteResourceLevel.WARNING, small.level)
        assertEquals(750_000L, small.warningNodes)
        assertEquals(962_173L, small.maximumNodes)
        assertEquals(106_385L, small.maximumWays)
        assertEquals(RouteResourceLevel.REQUIRE_STAGES,
            RouteResourcePolicy.assess(962_174, 80_000, heap / 2).level)
        val large = RouteResourcePolicy.assess(1_924_347, 212_770, heap * 2)
        assertEquals(RouteResourceLevel.NORMAL, large.level)
        assertEquals(3_000_000L, large.warningNodes)
        assertEquals(3_848_694L, large.maximumNodes)
        assertEquals(425_540L, large.maximumWays)
        assertEquals(RouteResourceLevel.REQUIRE_STAGES,
            RouteResourcePolicy.assess(3_848_695, 300_000, heap * 2).level)
    }

    @Test fun invalidInputsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { RouteResourcePolicy.assess(-1, 0, heap) }
        assertThrows(IllegalArgumentException::class.java) { RouteResourcePolicy.assess(0, -1, heap) }
        assertThrows(IllegalArgumentException::class.java) { RouteResourcePolicy.assess(0, 0, 0) }
    }
}
