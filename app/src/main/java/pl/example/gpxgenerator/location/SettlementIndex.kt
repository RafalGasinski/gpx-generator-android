package pl.example.gpxgenerator.location

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.AtomicFile
import pl.example.gpxgenerator.borders.SchengenBorderPolicy
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.network.RoadBounds
import java.io.File
import java.io.IOException
import java.text.Normalizer
import java.util.Locale

internal const val PLACE_LIMIT = 5

internal class PlaceCoverage(private val cells: List<RoadBounds>) {
    val bounds = RoadBounds(cells.minOf { it.minLat }, cells.minOf { it.minLon },
        cells.maxOf { it.maxLat }, cells.maxOf { it.maxLon })
    fun accepts(country: String?, point: GeoPoint): Boolean =
        country?.uppercase(Locale.ROOT) in SchengenBorderPolicy.SUPPORTED_COUNTRIES &&
            cells.any { point.latitude in it.minLat..it.maxLat && point.longitude in it.minLon..it.maxLon }
}

internal fun placeNameKey(name: String): String =
    Normalizer.normalize(name.trim().lowercase(Locale.ROOT).replace("ł", "l").replace("ß", "ss"),
        Normalizer.Form.NFD).filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }

private val postalPrefix = Regex("^\\d[\\d -]*\\s+")

internal fun mergePlaceResults(first: List<SearchResultAddress>, extra: List<SearchResultAddress>): List<SearchResultAddress> {
    fun name(result: SearchResultAddress) =
        placeNameKey(result.displayName.substringBefore(',')).replaceFirst(postalPrefix, "")
    return buildList {
        for (result in first + extra) {
            val duplicate = any { existing: SearchResultAddress ->
                existing.point == result.point || (name(existing) == name(result) &&
                    kotlin.math.abs(existing.point.latitude - result.point.latitude) < 0.01 &&
                    kotlin.math.abs(existing.point.longitude - result.point.longitude) < 0.015)
            }
            if (!duplicate) add(result)
            if (size == PLACE_LIMIT) break
        }
    }
}

internal class SettlementIndex private constructor(private val db: SQLiteDatabase) {
    val coverage = PlaceCoverage(db.rawQuery("SELECT south,west,north,east FROM cells", null).use { rows ->
        buildList {
            while (rows.moveToNext()) add(RoadBounds(rows.getDouble(0), rows.getDouble(1), rows.getDouble(2), rows.getDouble(3)))
        }
    })

    fun townsForMapLabels(): List<SearchResultAddress> =
        db.rawQuery("SELECT name,lat,lon FROM places WHERE kind <= 1 ORDER BY kind,population DESC,term,id", null).use { rows ->
            buildList {
                while (rows.moveToNext()) add(SearchResultAddress(rows.getString(0),
                    GeoPoint(rows.getInt(1) / 100000.0, rows.getInt(2) / 100000.0)))
            }
        }

    fun packDisplayRegions(): Map<String, String> =
        db.rawQuery("SELECT pack,region FROM pack_display_regions", null).use { rows ->
            buildMap {
                while (rows.moveToNext()) put(rows.getString(0), rows.getString(1))
            }
        }

    fun bundledPackRegions(): Map<String, List<String>> =
        db.rawQuery("SELECT pack,region FROM pack_regions", null).use { rows ->
            val regions = mutableMapOf<String, MutableList<String>>()
            while (rows.moveToNext()) regions.getOrPut(rows.getString(0)) { mutableListOf() }.add(rows.getString(1))
            regions
        }

    fun search(query: String): List<SearchResultAddress> {
        val key = placeNameKey(query)
        if (key.isEmpty()) return emptyList()
        val sql = """SELECT name,district,country,lat,lon FROM places
            WHERE term >= ? AND term < ?
            ORDER BY term = ? DESC, country = 'PL' DESC, kind, population DESC, length(term), term, id
            LIMIT $PLACE_LIMIT"""
        val choices = db.rawQuery(sql, arrayOf(key, key + '\uFFFF', key)).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val label = listOf(rows.getString(0), rows.getString(1), rows.getString(2))
                        .filter { it.isNotBlank() }.joinToString(", ")
                    add(SearchResultAddress(label, GeoPoint(rows.getInt(3) / 100000.0, rows.getInt(4) / 100000.0)))
                }
            }
        }
        return choices.map { choice ->
            if (choices.count { it.displayName == choice.displayName } == 1) choice
            else choice.copy(displayName = "%s (%.4f, %.4f)".format(Locale.ROOT, choice.displayName,
                choice.point.latitude, choice.point.longitude))
        }
    }

    companion object {
        @Volatile private var loaded: SettlementIndex? = null
        // Search can still use the geocoder if the phone has no space for the local index.
        val defaultCoverage = PlaceCoverage(listOf(RoadBounds(48.0, 12.0, 56.0, 26.0)))

        fun open(context: Context): SettlementIndex? = loaded ?: synchronized(this) {
            loaded ?: try {
                val file = File(context.noBackupFilesDir, "settlements.db")
                val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
                if (!file.exists() || file.lastModified() != version) {
                    val atomic = AtomicFile(file)
                    val output = atomic.startWrite()
                    try {
                        // Android packages the .gz source as a transparently compressed .db asset.
                        context.assets.open("places/settlements.db").use { it.copyTo(output) }
                        atomic.finishWrite(output)
                    } catch (e: IOException) {
                        atomic.failWrite(output)
                        throw e
                    }
                    file.setLastModified(version)
                }
                val db = SQLiteDatabase.openDatabase(file.path, null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
                try {
                    SettlementIndex(db).also { loaded = it }
                } catch (e: Exception) {
                    db.close()
                    throw e
                }
            } catch (_: IOException) {
                null
            } catch (_: SQLiteException) {
                null
            }
        }
    }
}
