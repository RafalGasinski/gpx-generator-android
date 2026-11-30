package pl.example.gpxgenerator.network

import pl.example.gpxgenerator.model.GeoPoint

/** Directions are relative to the original order of OSM way nodes. */
enum class WayDirection {
    BOTH, FORWARD, REVERSE;

    companion object {
        /** null means a direction we cannot safely route without further information. */
        fun fromTags(oneway: String?, junction: String?): WayDirection? = when (oneway) {
            "yes", "1", "true" -> FORWARD
            "no", "0", "false" -> BOTH
            "-1" -> REVERSE
            null -> if (junction == "roundabout") FORWARD else BOTH
            else -> null
        }
    }
}

/** Effective access for ordinary motorcycle travel, after applying OSM tag specificity. */
enum class MotorcycleAccess {
    ALLOWED, RESTRICTED;

    companion object {
        fun fromTags(
            access: String?,
            vehicle: String?,
            motorVehicle: String?,
            motorcycle: String?
        ): MotorcycleAccess = when (motorcycle ?: motorVehicle ?: vehicle ?: access) {
            null, "yes", "permissive", "designated", "official", "discouraged" -> ALLOWED
            // Do not assume ownership, a permit, customer status or a local destination.
            // Unknown explicit values must not silently grant access either.
            else -> RESTRICTED
        }
    }
}

data class OsmWay(
    val id: Long,
    val nodeIds: List<Long>,
    val highwayType: String,
    val surface: String?,
    val direction: WayDirection,
    val motorcycleAccess: MotorcycleAccess = MotorcycleAccess.ALLOWED,
    val isRoundabout: Boolean = false
)

data class OverpassResponseData(
    val nodes: Map<Long, GeoPoint>,
    val ways: List<OsmWay>,
    val fromCache: Boolean = false,
    val payloadSizeBytes: Long = 0L,
    val diagnostics: OverpassDiagnostics? = null,
    val hasRoundaboutMetadata: Boolean = true
)
