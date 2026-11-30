package pl.example.gpxgenerator.roadbook

import pl.example.gpxgenerator.model.GeoPoint

enum class RoadbookManeuver { START, FINISH, STRAIGHT, LEFT, RIGHT, U_TURN, VIA, ROUNDABOUT }

/** Bearing relative to direction of arrival: entry is 180°, straight ahead is 0°.
 * One arm may be both entry and exit (a U-turn). No graph objects are retained.
 */
data class JunctionArm(val relativeBearing: Double, val isEntry: Boolean, val isExit: Boolean)

enum class SurfaceNotice { ENTER_UNPAVED, START_UNPAVED, ROUNDABOUT_EXIT_UNPAVED, ROUNDABOUT_UNPAVED }

data class RoadbookInstruction(
    val number: Int,
    val pathIndex: Int,
    val point: GeoPoint,
    val distanceKm: Double,
    val distanceFromPreviousKm: Double,
    val maneuver: RoadbookManeuver,
    val turnDegrees: Double?,
    val arms: List<JunctionArm>,
    val viaNumbers: List<Int> = emptyList(),
    val roundabout: RoundaboutPassage? = null,
    val surfaceNotice: SurfaceNotice? = null
)

data class RoundaboutPassage(
    val exitNumber: Int?,
    val startsInside: Boolean,
    val endsInside: Boolean
)

data class Roadbook(
    val instructions: List<RoadbookInstruction>,
    val totalDistanceKm: Double,
    val warnings: List<String> = listOf(
        "Schematy obejmują tylko drogi dostępne w grafie routingu; inne odnogi mogą być pominięte.",
        "Numeracja zjazdów obejmuje dostępne drogi grafu i może różnić się od oznakowania. MVP nie łączy węzłów złożonych skrzyżowań."
    )
)
