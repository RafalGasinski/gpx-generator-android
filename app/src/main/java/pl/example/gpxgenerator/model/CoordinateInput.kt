package pl.example.gpxgenerator.model

/** Only a complete coordinate pair is parsed; street numbers must remain a place search. */
object CoordinateInput {
    private val patterns = listOf(
        Regex("^\\s*([-+]?\\d+(?:[.,]\\d+)?)\\s*;\\s*([-+]?\\d+(?:[.,]\\d+)?)\\s*$"),
        Regex("^\\s*([-+]?\\d+(?:\\.\\d+)?)\\s*,\\s*([-+]?\\d+(?:\\.\\d+)?)\\s*$"),
        Regex("^\\s*([-+]?\\d+(?:[.,]\\d+)?)\\s+([-+]?\\d+(?:[.,]\\d+)?)\\s*$")
    )
    fun parseOrNull(text: String): GeoPoint? {
        val match = patterns.firstNotNullOfOrNull { it.matchEntire(text) } ?: return null
        val lat = match.groupValues[1].replace(',', '.').toDouble()
        val lon = match.groupValues[2].replace(',', '.').toDouble()
        require(lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
            "Współrzędne via są poza zakresem: szerokość −90…90, długość −180…180."
        }
        return GeoPoint(lat, lon)
    }
}
