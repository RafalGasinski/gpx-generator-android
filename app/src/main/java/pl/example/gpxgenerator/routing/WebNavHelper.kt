package pl.example.gpxgenerator.routing

import android.content.Context
import android.content.Intent
import android.net.Uri

data class WebToolInfo(
    val id: String,
    val displayName: String,
    val url: String
)

object WebNavHelper {

    val WEB_TOOLS = listOf(
        WebToolInfo("gpx_studio", "gpx.studio", GpxStudioTransfer.EDITOR),
        WebToolInfo("mapy_cz_web", "Mapy.com", "https://mapy.com/pl/gpx"),
        WebToolInfo("kurviger_web", "Kurviger Web", "https://kurviger.de"),
        WebToolInfo("tomtom_mydrive", "TomTom MyDrive", "https://mydrive.tomtom.com"),
        WebToolInfo("calimoto_web", "Calimoto Web", "https://calimoto.com"),
        WebToolInfo("garmin_explore_web", "Garmin Explore", "https://explore.garmin.com")
    )

    fun openEditor(context: Context, url: String) {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // Prefer a browser for WWW buttons even if the native app owns the domain.
        val browser = Intent(view).apply {
            selector = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
        }
        try {
            context.startActivity(browser)
        } catch (_: android.content.ActivityNotFoundException) {
            context.startActivity(view)
        }
    }
}

data class WebExportRequest(val tool: WebToolInfo,
    val candidate: pl.example.gpxgenerator.generator.RouteCandidate)
