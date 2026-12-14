package pl.example.gpxgenerator.routing

import android.content.Context
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import pl.example.gpxgenerator.gpx.GpxExporter

data class NavAppInfo(
    val packageName: String,
    val displayName: String,
    val isOsmAnd: Boolean = false,
    /** Show the shortcut only when the app registers a receiver for our GPX export URI. */
    val requiresGpxReceiver: Boolean = false
)

object NavAppDetector {

    val BEELINE = NavAppInfo("co.beeline", "Beeline")

    private const val GPX_MIME_TYPE = "application/gpx+xml"

    val SUPPORTED_NAV_APPS = listOf(
        NavAppInfo("net.osmand", "OsmAnd", isOsmAnd = true),
        NavAppInfo("net.osmand.plus", "OsmAnd+", isOsmAnd = true),
        NavAppInfo("net.osmand.dev", "OsmAnd Dev", isOsmAnd = true),
        NavAppInfo("com.thorkracing.dmd2launcher", "DMD²"),
        BEELINE,
        NavAppInfo("cz.seznam.mapy", "Mapy.cz"),
        NavAppInfo("de.kurviger.k3", "Kurviger K3"),
        NavAppInfo("de.kurviger.app", "Kurviger"),
        NavAppInfo("com.calimoto.calimoto", "Calimoto"),
        NavAppInfo("com.royalenfield.reprime", "Royal Enfield", requiresGpxReceiver = true),
        NavAppInfo("com.eu.royalenfield.reprime", "Royal Enfield (UE)", requiresGpxReceiver = true),
        NavAppInfo("com.tomtom.gns.androidapp", "TomTom GO"),
        NavAppInfo("com.garmin.android.apps.explore", "Garmin Explore"),
        NavAppInfo("menion.android.locus", "Locus Map"),
        NavAppInfo("se.detecht.android", "Detecht")
    )

    fun getInstalledNavApps(context: Context): List<NavAppInfo> {
        val pm = context.packageManager
        // FileProvider builds it from declared paths, so PackageManager can match the
        // real export URI without creating a file or granting access.
        val gpxUri = runCatching { GpxExporter.exportUri(context) }.getOrNull()
        val installed = mutableListOf<NavAppInfo>()

        for (app in SUPPORTED_NAV_APPS) {
            runCatching {
                val detected = if (app.requiresGpxReceiver) {
                    gpxUri != null && resolveGpxTarget(context, app.packageName, gpxUri) != null
                } else {
                    pm.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES)
                    true
                }
                if (detected) installed.add(app)
            }
        }

        return installed.sortedWith(
            compareByDescending<NavAppInfo> { it.isOsmAnd }.thenBy { it.displayName }
        )
    }

    internal data class GpxActivity(
        val packageName: String,
        val className: String,
        val exported: Boolean,
        val permission: String?
    )

    internal data class GpxTarget(val action: String, val className: String)

    internal fun selectGpxTarget(
        packageName: String,
        hasPermission: (String) -> Boolean,
        query: (String) -> List<GpxActivity>
    ): GpxTarget? {
        for (action in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND)) {
            val activity = query(action).firstOrNull {
                it.packageName == packageName && it.exported &&
                    (it.permission == null || hasPermission(it.permission))
            }
            if (activity != null) return GpxTarget(action, activity.className)
        }
        return null
    }

    private fun resolveGpxTarget(context: Context, packageName: String, gpxUri: Uri): GpxTarget? =
        selectGpxTarget(packageName, { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) { action ->
            val intent = fileIntent(packageName, gpxUri, action)
            context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .map { result ->
                    val info = result.activityInfo
                    GpxActivity(info.packageName, info.name, info.exported, info.permission)
                }
        }

    private fun fileIntent(packageName: String, gpxUri: Uri, action: String) =
        Intent(action).apply {
            setPackage(packageName)
            if (action == Intent.ACTION_VIEW) {
                setDataAndType(gpxUri, GPX_MIME_TYPE)
            } else {
                type = GPX_MIME_TYPE
                putExtra(Intent.EXTRA_STREAM, gpxUri)
            }
            clipData = ClipData.newRawUri("Trasa GPX", gpxUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun openInApp(context: Context, appInfo: NavAppInfo, gpxUri: Uri): String {
        return runCatching {
            val packageName = appInfo.packageName
            if (appInfo.requiresGpxReceiver) {
                // The app or its permissions may have changed since the shortcuts were listed.
                val target = resolveGpxTarget(context, packageName, gpxUri)
                    ?: return "Aplikacja ${appInfo.displayName} nie może teraz odebrać pliku GPX."
                context.startActivity(fileIntent(packageName, gpxUri, target.action)
                    .setClassName(packageName, target.className))
            } else {
                try {
                    context.startActivity(fileIntent(packageName, gpxUri, Intent.ACTION_VIEW))
                } catch (_: ActivityNotFoundException) {
                    // Some navigation apps expose only an import/share receiver.
                    context.startActivity(fileIntent(packageName, gpxUri, Intent.ACTION_SEND))
                }
            }
            "Otwieranie trasy GPX w aplikacji ${appInfo.displayName}..."
        }.getOrElse { err ->
            "Błąd uruchamiania ${appInfo.displayName}: ${err.message}"
        }
    }
}
