package pl.example.gpxgenerator.borders

import android.content.Context
import java.io.IOException

/** Bundled geometry works with both HTTP road data and offline road packs. No network fallback. */
object CountryBoundaryAssets {
    fun policy(context: Context, start: pl.example.gpxgenerator.model.GeoPoint,
               allowSchengenCrossings: Boolean): SchengenBorderPolicy =
        SchengenBorderPolicy.create(start, allowSchengenCrossings) { code ->
            try {
                context.assets.open("borders/${code.lowercase(java.util.Locale.ROOT)}.boundaries.json")
                    .bufferedReader(Charsets.UTF_8).use { reader ->
                        requireNotNull(CountryBoundaryReader.read(reader).countries.country(code))
                    }
            } catch (e: Exception) {
                throw IOException("Nie udało się odczytać granicy $code. Zaktualizuj aplikację lub spróbuj ponownie.", e)
            }
        }
}
