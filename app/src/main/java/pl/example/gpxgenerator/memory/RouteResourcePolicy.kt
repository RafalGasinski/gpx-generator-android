package pl.example.gpxgenerator.memory

import java.io.IOException

enum class RouteResourceLevel { NORMAL, WARNING, REQUIRE_STAGES }

data class RouteResourceAssessment(
    val level: RouteResourceLevel,
    val nodes: Int,
    val ways: Int,
    val heapLimitBytes: Long,
    val warningNodes: Long,
    val warningWays: Long,
    val maximumNodes: Long,
    val maximumWays: Long
)

/** Counts are merged reader results, not sums of overlapping pack manifests. */
object RouteResourcePolicy {
    private const val REFERENCE_HEAP = 512L * 1_048_576
    private const val WARNING_NODES = 1_500_000L
    private const val WARNING_WAYS = 160_000L
    private const val REFERENCE_NODES = 1_924_347L
    private const val REFERENCE_WAYS = 212_770L

    fun assess(nodes: Int, ways: Int, heapLimitBytes: Long): RouteResourceAssessment {
        require(nodes >= 0 && ways >= 0 && heapLimitBytes > 0)
        fun scaled(count: Long) = (count * (heapLimitBytes.toDouble() / REFERENCE_HEAP)).toLong().coerceAtLeast(1)
        val warningNodes = scaled(WARNING_NODES)
        val warningWays = scaled(WARNING_WAYS)
        val maximumNodes = scaled(REFERENCE_NODES)
        val maximumWays = scaled(REFERENCE_WAYS)
        val level = when {
            nodes > maximumNodes || ways > maximumWays -> RouteResourceLevel.REQUIRE_STAGES
            nodes >= warningNodes || ways >= warningWays -> RouteResourceLevel.WARNING
            else -> RouteResourceLevel.NORMAL
        }
        return RouteResourceAssessment(level, nodes, ways, heapLimitBytes, warningNodes, warningWays,
            maximumNodes, maximumWays)
    }

    /** A hard limit cannot be bypassed by confirming a warning or requesting a roadbook. */
    fun checkBeforeGraph(assessment: RouteResourceAssessment,
                   confirmWarning: (RouteResourceAssessment) -> Boolean) {
        when (assessment.level) {
            RouteResourceLevel.REQUIRE_STAGES -> throw RouteResourcesException(assessment)
            RouteResourceLevel.WARNING -> if (!confirmWarning(assessment)) throw RouteResourcesException(assessment)
            RouteResourceLevel.NORMAL -> Unit
        }
    }
}

class RouteResourcesException(val assessment: RouteResourceAssessment, val stageLabel: String? = null) : IOException(
    listOfNotNull(stageLabel, if (assessment.level == RouteResourceLevel.REQUIRE_STAGES)
        "Obszar jest zbyt duży dla wyznaczania w całości. Podziel trasę punktami via na mniejsze etapy."
        else "Wybrano podział trasy na etapy. Ustaw punkty via i wybierz Etapami.").joinToString(" · ")
)
