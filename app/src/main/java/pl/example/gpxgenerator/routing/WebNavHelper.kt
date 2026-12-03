package pl.example.gpxgenerator.routing

import android.content.Context
import android.content.Intent
import android.net.Uri

data class WebToolInfo(
    val id: String,
    val displayName: String,
    val url: String,
    val isPrimary: Boolean = false
)

object WebNavHelper {

    val WEB_TOOLS = listOf(
        WebToolInfo("gpx_studio", "gpx.studio", "https://gpx.studio/app", isPrimary = true),
        WebToolInfo("mapy_cz_web", "Mapy.cz Web", "https://en.mapy.cz/gpx"),
        WebToolInfo("kurviger_web", "Kurviger Web", "https://kurviger.de"),
        WebToolInfo("tomtom_mydrive", "TomTom MyDrive", "https://mydrive.tomtom.com"),
        WebToolInfo("calimoto_web", "Calimoto Web", "https://calimoto.com"),
        WebToolInfo("garmin_explore_web", "Garmin Explore", "https://explore.garmin.com")
    )

    /** Opens the service only. The caller saves a user-accessible document first.
     * Local Android content URIs cannot be passed to a website as an automatic import.
     */
    fun openEditor(context: Context, tool: WebToolInfo) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tool.url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}

data class WebExportRequest(val tool: WebToolInfo,
    val candidate: pl.example.gpxgenerator.generator.RouteCandidate)
