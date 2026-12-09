package pl.example.gpxgenerator.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import pl.example.gpxgenerator.model.GeoPoint
import kotlin.coroutines.resume

/** Called after a foreground permission grant. Each provider request ends after one fix. */
@SuppressLint("MissingPermission")
internal suspend fun currentLocation(context: Context, precise: Boolean): GeoPoint? {
    val manager = context.getSystemService(LocationManager::class.java)
    check(manager != null && LocationManagerCompat.isLocationEnabled(manager)) {
        "Włącz lokalizację w telefonie lub wybierz start na mapie."
    }
    val providers = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
        if (precise) add(LocationManager.GPS_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
    }.filter { it in manager.allProviders && manager.isProviderEnabled(it) }
    val executor = ContextCompat.getMainExecutor(context)
    for (provider in providers) {
        val point = withTimeoutOrNull(30_000L / providers.size) {
            suspendCancellableCoroutine<GeoPoint?> { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                LocationManagerCompat.getCurrentLocation(manager, provider, signal, executor) { fix ->
                    continuation.resume(fix?.let { GeoPoint(it.latitude, it.longitude) })
                }
            }
        }
        if (point != null) return point
    }
    return null
}
