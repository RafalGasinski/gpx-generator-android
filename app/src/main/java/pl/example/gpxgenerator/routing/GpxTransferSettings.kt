package pl.example.gpxgenerator.routing

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Tester capability only; app-private and excluded from Android backups, never built into APK. */
internal object GpxTransferSettings {
    private fun file(context: Context) = File(context.noBackupFilesDir, "gpx-transfer.json")

    fun read(context: Context): GpxTransferConnection? {
        val file = file(context)
        if (!file.isFile || file.length() > 8192) return null
        return runCatching {
            val json = JsonParser.parseString(file.readText()).asJsonObject
            GpxTransferConnection(json.get("endpoint").asString, json.get("token").asString).also { it.baseUrl() }
        }.getOrNull()
    }

    fun save(context: Context, connection: GpxTransferConnection) {
        connection.baseUrl()
        val data = JsonObject().apply {
            addProperty("endpoint", connection.endpoint.trimEnd('/'))
            addProperty("token", connection.uploadToken)
        }
        val target = file(context)
        val staged = File.createTempFile("gpx-transfer-", ".part", context.noBackupFilesDir)
        try {
            staged.writeText(data.toString())
            Files.move(staged.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally { staged.delete() }
    }

    fun clear(context: Context) {
        val target = file(context)
        if (target.exists() && !target.delete()) throw java.io.IOException("Nie udało się usunąć połączenia GPX.")
    }
}
