package pl.example.gpxgenerator.gpx

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import pl.example.gpxgenerator.generator.RouteCandidate
import java.io.File
import java.time.Instant

object GpxExporter {

    fun exportToGpxString(candidate: RouteCandidate, name: String = candidate.savedGpx?.name ?: "Trasa Motocyklowa"): String =
        buildString { writeTrack(this, candidate, name, candidate.savedGpx?.savedAt ?: System.currentTimeMillis()) }

    internal fun writeTrack(out: Appendable, candidate: RouteCandidate, name: String, timestamp: Long) {
        val nowStr = Instant.ofEpochMilli(timestamp).toString()
        val escapedName = xmlEscape(name)

        val start = candidate.start
        val end = candidate.end

        val stops = listOf("Start" to start) + candidate.viaPoints.mapIndexed { index, point ->
            "Via ${index + 1}" to point
        } + ("Meta" to end)
        val wptXml = stops.joinToString("\n") { (label, point) ->
            val symbol = when (label) { "Start" -> "Flag, Green"; "Meta" -> "Flag, Red"; else -> "Flag, Blue" }
            """
  <wpt lat="${point.latitude}" lon="${point.longitude}">
    <name>$label</name>
    <sym>$symbol</sym>
  </wpt>
            """.trimIndent()
        }

        out.append("""<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="GPX Generator Android"
     xmlns="http://www.topografix.com/GPX/1/1"
     xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
     xsi:schemaLocation="http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd">
  <metadata>
    <name>$escapedName</name>
    <desc>Trasa motocyklowa wyznaczona po drogach bocznych (bez A/S/DK). Dane: © OpenStreetMap contributors, ODbL 1.0.</desc>
    <link href="https://www.openstreetmap.org/copyright"><text>OpenStreetMap — źródło danych i licencja</text></link>
    <time>$nowStr</time>
  </metadata>

$wptXml

  <trk>
    <name>$escapedName</name>
    <trkseg>
""")
        for (point in candidate.roadPoints) {
            out.append("      <trkpt lat=\"${point.latitude}\" lon=\"${point.longitude}\" />\n")
        }
        out.append("""    </trkseg>
  </trk>
</gpx>""")
    }

    private const val DEFAULT_FILE_NAME = "trasa_motocyklowa.gpx"

    private fun exportFile(context: Context, fileName: String) =
        File(context.cacheDir, "gpx_exports/$fileName")

    /** PackageManager can match the real export URI without creating a file or granting access. */
    internal fun exportUri(context: Context, fileName: String = DEFAULT_FILE_NAME): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", exportFile(context, fileName))

    fun saveGpxFile(context: Context, candidate: RouteCandidate, fileName: String = DEFAULT_FILE_NAME): Pair<File, Uri> {
        val gpxContent = exportToGpxString(candidate)
        val file = exportFile(context, fileName)
        file.parentFile?.mkdirs()
        file.writeText(gpxContent, Charsets.UTF_8)
        return file to exportUri(context, fileName)
    }

    /** URI returned by ACTION_CREATE_DOCUMENT, so the file is accessible outside app storage. */
    fun writeGpxDocument(context: Context, candidate: RouteCandidate, uri: Uri) {
        val output = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw java.io.IOException("Nie można otworzyć wybranego pliku do zapisu")
        output.bufferedWriter(Charsets.UTF_8).use { it.write(exportToGpxString(candidate)) }
    }

    fun shareGpxFile(context: Context, uri: Uri, title: String = "Udostępnij trasę GPX") {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/gpx+xml"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun xmlEscape(v: String) = v
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
