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

    val MAPY_WEB = WebToolInfo("mapy_cz_web", "Mapy.com", "https://mapy.com/pl/gpx")

    val WEB_TOOLS = listOf(
        WebToolInfo("gpx_studio", "gpx.studio", "${WebGpxTarget.STUDIO.origin}/app"),
        MAPY_WEB,
        WebToolInfo("kurviger_web", "Kurviger Web", "https://kurviger.de"),
        WebToolInfo("tomtom_mydrive", "TomTom MyDrive", "https://mydrive.tomtom.com"),
        WebToolInfo("calimoto_web", "Calimoto Web", "https://calimoto.com"),
        WebToolInfo("garmin_explore_web", "Garmin Explore", "https://explore.garmin.com")
    )

    fun openEditor(context: Context, url: String) {
        // Prefer a browser for WWW buttons even if the native app owns the domain.
        try {
            openBrowser(context, url)
        } catch (_: android.content.ActivityNotFoundException) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun openBrowser(context: Context, url: String) {
        // Use the browser selector even when an installed navigation app owns the domain.
        val browser = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            selector = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(browser)
    }
}

data class WebExportRequest(val tool: WebToolInfo,
    val candidate: pl.example.gpxgenerator.generator.RouteCandidate)
